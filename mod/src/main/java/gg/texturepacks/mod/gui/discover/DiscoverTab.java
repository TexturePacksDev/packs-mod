package gg.texturepacks.mod.gui.discover;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.PackQuery;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.cache.JsonCache;
import gg.texturepacks.mod.core.tasks.Cancellable;
import gg.texturepacks.mod.core.ui.DiscoverSections;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.gui.compat.PacksTab;
import gg.texturepacks.mod.gui.compat.Widgets;
import gg.texturepacks.mod.social.Badges;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Discover: search as you type (200 ms debounce, Enter searches at once), a sort CycleButton, the
 * Filters popup, and below them one {@link BrowsePanel}: the home sections with "See all", or the
 * virtualized results grid with infinite scroll. The home view shows packs used by other players
 * in the current world at the top (hidden when none), followed by non-redundant catalog sections.
 */
public final class DiscoverTab extends PacksTab implements BrowsePanel.Host {
    /** What the tab needs from its screen. */
    public interface Owner {
        void openPack(ModCard card);

        void openFilters();

        void openInBrowser(String url);
    }

    private static final long DEBOUNCE_MS = 200;
    private static final int ROW_H = 20;
    private static final int SPACING = 8;
    private static final int SORT_W = 128;
    private static final int FILTERS_W = 84;
    private static final int CATEGORY_LIMIT = 16;
    private static final long PLAYER_BATCH_RETRY_MS = 60_000L;

    /** Full cards resolved for packs other players share this session (slug to card). */
    private static final Map<String, ModCard> PLAYER_CARDS = new LinkedHashMap<String, ModCard>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, ModCard> eldest) {
            return size() > 256;
        }
    };
    /** Last anonymous batch request per shared pack slug (retries at most once a minute). */
    private static final Map<String, Long> PLAYER_ASKED = new LinkedHashMap<String, Long>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > 256;
        }
    };

    private final Owner owner;
    private final EditBox search;
    private final CycleButton<String> sort;
    private final Button filters;
    private final BrowsePanel panel;
    private ScreenRectangle area = new ScreenRectangle(0, 0, 1, 1);

    private Catalog.Home home;
    private ApiException homeError;
    private boolean homeOffline;
    private Cancellable homeLoad;
    private final Map<String, List<ModCard>> categories = new LinkedHashMap<String, List<ModCard>>();
    private final Map<String, Cancellable> categoryLoads = new HashMap<String, Cancellable>();
    private String playerSig = "";
    private int ticks;
    private long searchAt;
    private boolean resultsShown;

    public DiscoverTab(Font font, Owner owner) {
        super(Component.translatable("packs.tab.discover"));
        this.owner = owner;
        search = Widgets.search(font, 200, Component.translatable("packs.discover.search_hint"),
                Component.translatable("packs.discover.search"));
        search.setValue(DiscoverState.query);
        search.setResponder(this::onSearchChanged);
        sort = Widgets.cycle(Component.translatable("packs.discover.sort"), DiscoverState.SORTS, DiscoverState.sort,
                id -> Component.translatable("packs.sort." + id), SORT_W, (button, value) -> onSortChanged(value));
        filters = Button.builder(filtersLabel(), b -> owner.openFilters()).width(FILTERS_W).build();
        filters.setTooltip(Tooltip.create(Component.translatable("packs.discover.filters.tooltip")));
        panel = new BrowsePanel(font, DiscoverState.resultsMode() ? BrowsePanel.Mode.RESULTS : BrowsePanel.Mode.HOME, this);
        panel.showLoading();
        panel.setOnScroll(this::rememberScroll);
    }

    /** The core is ready: paint what memory has at once, then load (cache first, then network). */
    public void start(PacksCore core) {
        if (DiscoverState.resultsMode()) {
            showResults(core);
        } else {
            showHome(core);
        }
    }

    /** Auth changed (e.g. Pack Enthusiast status): refresh home sections in place. */
    public void onAuthState() {
        if (!resultsShown && home != null) redrawHomeKeepingScroll();
    }

    private void showHome(PacksCore core) {
        resultsShown = false;
        replacePanel(BrowsePanel.Mode.HOME);
        String path = ApiClient.homePath(core.game().packFormat());
        if (home == null) home = core.json().peek(path, Catalog.Home.class);
        loadCategories(core);
        if (home != null) panel.showHome(display(home), null, homeOffline);
        panel.setScroll(DiscoverState.homeScroll);
        if (homeLoad != null) return;
        homeLoad = core.json().load(path, Catalog.Home.class, PacksCore.LIST_MAX_AGE_MS, new JsonCache.Listener<Catalog.Home>() {
            @Override
            public void onData(Catalog.Home data, boolean fresh) {
                home = data;
                homeError = null;
                if (!resultsShown) redrawHomeKeepingScroll();
            }

            @Override
            public void onError(ApiException error, boolean hasData) {
                if (hasData) {
                    homeOffline = error.isOffline();
                } else {
                    homeError = error;
                }
                homeLoad = null; // a retry may start a new load
                if (!resultsShown) {
                    Catalog.Home shown = display(home);
                    if (shown == null && homeError != null && homeError.isOffline()) {
                        // Offline with nothing saved yet: local rows (players here / recent) still work.
                        shown = display(new Catalog.Home());
                        if (shown != null && !shown.sections.isEmpty()) {
                            panel.showHome(shown, null, true);
                            return;
                        }
                    }
                    panel.showHome(shown, homeError, homeOffline);
                }
            }
        });
    }

    private void loadCategories(PacksCore core) {
        for (final String tag : DiscoverSections.CATEGORY_TAGS) {
            PackQuery q = PackQuery.popular().withTags(Collections.singletonList(tag)).withLimit(CATEGORY_LIMIT);
            String path = ApiClient.packsPath(q);
            if (!categories.containsKey(tag)) {
                Catalog.Page cached = core.json().peek(path, Catalog.Page.class);
                if (cached != null && cached.items != null && !cached.items.isEmpty()) {
                    categories.put(tag, new ArrayList<ModCard>(cached.items));
                }
            }
            if (categoryLoads.containsKey(tag)) continue;
            Cancellable c = core.json().load(path, Catalog.Page.class, PacksCore.LIST_MAX_AGE_MS, new JsonCache.Listener<Catalog.Page>() {
                @Override
                public void onData(Catalog.Page data, boolean fresh) {
                    if (data != null && data.items != null && !data.items.isEmpty()) {
                        categories.put(tag, new ArrayList<ModCard>(data.items));
                        if (!resultsShown && home != null) redrawHomeKeepingScroll();
                    }
                }

                @Override
                public void onError(ApiException error, boolean hasData) {
                    categoryLoads.remove(tag);
                }
            });
            categoryLoads.put(tag, c);
        }
    }

    private void redrawHomeKeepingScroll() {
        double keep = panel.scroll();
        panel.showHome(display(home), null, homeOffline);
        panel.setScroll(keep);
    }

    private void showResults(PacksCore core) {
        resultsShown = true;
        replacePanel(BrowsePanel.Mode.RESULTS);
        PackQuery query = DiscoverState.query(core.game().packFormat());
        ResultsModel model = DiscoverState.results;
        if (model == null || !model.query.equals(query)) {
            if (model != null) model.cancel();
            model = new ResultsModel(query);
            DiscoverState.results = model;
            DiscoverState.resultsScroll = 0;
            model.setOnChange(this::onResultsChanged);
            model.start(core);
        } else {
            model.setOnChange(this::onResultsChanged);
        }
        panel.showResults(model);
        panel.setScroll(DiscoverState.resultsScroll);
    }

    private void onResultsChanged() {
        if (!resultsShown) return;
        double keep = panel.scroll();
        panel.showResults(DiscoverState.results);
        panel.setScroll(keep);
    }

    /** Builds the displayed home sections via the shared {@link DiscoverSections#planHome} planner. */
    private Catalog.Home display(Catalog.Home source) {
        if (source == null) return null;
        PacksCore core = PacksClient.coreOrNull();
        List<ModCard> playerPacks = collectPlayerPacks(core);
        List<ModCard> recent = core == null ? Collections.<ModCard>emptyList() : core.recents().cards(12);
        return DiscoverSections.planHome(source, playerPacks, recent, categories, isEnthusiast(core));
    }

    private static boolean isEnthusiast(PacksCore core) {
        if (core == null) return false;
        AuthService.State st = core.auth().state();
        if (st.phase != AuthService.Phase.SIGNED_IN) return false;
        AuthDtos.Me me = st.me;
        return me != null && me.isMember();
    }

    // ------------------------------------------------------------------ players here

    /** Packs shared by other Packs players in the current world, ordered by player count. */
    private List<ModCard> collectPlayerPacks(PacksCore core) {
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener connection = mc.getConnection();
        if (core == null || mc.level == null || connection == null || !core.settings().showIconsOnOthers) {
            playerSig = "";
            return Collections.emptyList();
        }
        UUID self = mc.player == null ? null : mc.player.getUUID();
        Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        Map<String, PresenceDtos.Pack> refs = new HashMap<String, PresenceDtos.Pack>();
        for (PlayerInfo info : connection.getOnlinePlayers()) {
            UUID id = Badges.profileId(info);
            if (id == null || id.equals(self)) continue;
            PresenceDtos.User u = core.presence().get(id);
            if (u == null || u.pack == null || !ModCard.isValidSlug(u.pack.slug)) continue;
            counts.put(u.pack.slug, counts.getOrDefault(u.pack.slug, 0) + 1);
            refs.putIfAbsent(u.pack.slug, u.pack);
        }
        if (counts.isEmpty()) {
            playerSig = "";
            return Collections.emptyList();
        }
        List<String> slugs = new ArrayList<String>(counts.keySet());
        slugs.sort((a, b) -> {
            int cmp = Integer.compare(counts.get(b), counts.get(a));
            if (cmp != 0) return cmp;
            String ta = refs.get(a).title == null ? a : refs.get(a).title;
            String tb = refs.get(b).title == null ? b : refs.get(b).title;
            return ta.compareToIgnoreCase(tb);
        });
        List<ModCard> cards = new ArrayList<ModCard>(slugs.size());
        List<String> missing = new ArrayList<String>();
        long now = System.currentTimeMillis();
        StringBuilder sig = new StringBuilder();
        for (String slug : slugs) {
            ModCard full = PLAYER_CARDS.get(slug);
            if (full == null) {
                Catalog.Detail cached = core.json().peek(ApiClient.packPath(slug, core.game().packFormat()), Catalog.Detail.class);
                if (cached != null && cached.card != null && slug.equals(cached.card.slug)) {
                    full = cached.card;
                    PLAYER_CARDS.put(slug, full);
                }
            }
            if (full != null) {
                cards.add(full);
                sig.append(slug).append(":F;");
            } else {
                cards.add(stubCard(refs.get(slug)));
                sig.append(slug).append(":S;");
                Long asked = PLAYER_ASKED.get(slug);
                if (asked == null || now - asked >= PLAYER_BATCH_RETRY_MS) {
                    PLAYER_ASKED.put(slug, now);
                    missing.add(slug);
                }
            }
        }
        playerSig = sig.toString();
        if (!missing.isEmpty()) fetchPlayerCards(core, missing);
        return cards;
    }

    private String computePlayerSig(PacksCore core) {
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener connection = mc.getConnection();
        if (core == null || mc.level == null || connection == null || !core.settings().showIconsOnOthers) return "";
        UUID self = mc.player == null ? null : mc.player.getUUID();
        Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        for (PlayerInfo info : connection.getOnlinePlayers()) {
            UUID id = Badges.profileId(info);
            if (id == null || id.equals(self)) continue;
            PresenceDtos.User u = core.presence().get(id);
            if (u == null || u.pack == null || !ModCard.isValidSlug(u.pack.slug)) continue;
            counts.put(u.pack.slug, counts.getOrDefault(u.pack.slug, 0) + 1);
        }
        if (counts.isEmpty()) return "";
        List<String> slugs = new ArrayList<String>(counts.keySet());
        slugs.sort((a, b) -> {
            int cmp = Integer.compare(counts.get(b), counts.get(a));
            return cmp != 0 ? cmp : a.compareToIgnoreCase(b);
        });
        StringBuilder sig = new StringBuilder();
        for (String slug : slugs) sig.append(slug).append(PLAYER_CARDS.containsKey(slug) ? ":F;" : ":S;");
        return sig.toString();
    }

    private void fetchPlayerCards(final PacksCore core, final List<String> slugs) {
        core.executors().api(() -> {
            try {
                // Anonymous batch lookup (no token, no install id), matching Players privacy rules.
                Catalog.Cards batch = core.api().batch(slugs, false);
                Minecraft.getInstance().execute(() -> {
                    boolean changed = false;
                    if (batch != null && batch.items != null) {
                        for (ModCard c : batch.items) {
                            if (c != null && c.slug != null) {
                                PLAYER_CARDS.put(c.slug, c);
                                changed = true;
                            }
                        }
                    }
                    if (changed && !resultsShown && home != null) redrawHomeKeepingScroll();
                });
            } catch (ApiException e) {
                Log.debug("player packs batch failed: " + e.code);
            }
            return null;
        });
    }

    private static ModCard stubCard(PresenceDtos.Pack ref) {
        ModCard c = new ModCard();
        c.slug = ref.slug;
        c.title = ref.title == null || ref.title.isEmpty() ? ref.slug : ref.title;
        c.icon = ref.icon;
        c.normalize();
        return c;
    }

    /** Swaps the panel mode in place (same widget, so the screen's widget list never changes). */
    private void replacePanel(BrowsePanel.Mode mode) {
        panel.setMode(mode);
    }

    private void rememberScroll() {
        if (resultsShown) DiscoverState.resultsScroll = panel.scroll();
        else DiscoverState.homeScroll = panel.scroll();
    }

    // ------------------------------------------------------------------ input

    private void onSearchChanged(String text) {
        if (text.equals(DiscoverState.query)) return;
        DiscoverState.query = text;
        searchAt = System.currentTimeMillis() + DEBOUNCE_MS;
    }

    private void onSortChanged(String value) {
        DiscoverState.sort = value;
        DiscoverState.browsing = true;
        DiscoverState.fromSection = null;
        refresh();
    }

    /** Enter in the search box: search now. */
    public void searchNow() {
        searchAt = 0;
        refresh();
    }

    private boolean startErrorShown;

    /** Called every client tick (20 Hz) by the screen: debounce, player packs refresh, infinite scroll. */
    public void tick() {
        if (PacksClient.coreOrNull() == null && PacksClient.startError() != null && !startErrorShown) {
            startErrorShown = true;
            panel.showHome(null, new ApiException(0, "start-failed", "Packs could not start", 0, null, null), false);
        }
        if (searchAt != 0 && System.currentTimeMillis() >= searchAt) {
            searchAt = 0;
            refresh();
        }
        PacksCore core = PacksClient.coreOrNull();
        if (core != null && resultsShown && DiscoverState.results != null && panel.nearEnd()) {
            DiscoverState.results.loadMore(core);
        }
        if (core != null && !resultsShown && home != null && ticks++ % 20 == 0) {
            String next = computePlayerSig(core);
            if (!next.equals(playerSig)) redrawHomeKeepingScroll();
        }
    }

    /** Re-reads the Discover state (query, sort, filters) and shows home or results. */
    public void refresh() {
        rememberScroll();
        filters.setMessage(filtersLabel());
        if (!sort.getValue().equals(DiscoverState.sort)) sort.setValue(DiscoverState.sort);
        if (!search.getValue().equals(DiscoverState.query)) search.setValue(DiscoverState.query);
        PacksCore core = PacksClient.coreOrNull();
        if (core != null) start(core);
    }

    /** Esc: results go back to home before the screen closes. Returns true when it did something. */
    public boolean back() {
        if (!DiscoverState.resultsMode()) return false;
        DiscoverState.reset();
        refresh();
        return true;
    }

    /** True once the visible list has data or a final error (tests wait for this). */
    public boolean isSettled() {
        if (PacksClient.coreOrNull() == null) return false;
        if (resultsShown) {
            ResultsModel r = DiscoverState.results;
            return r != null && (r.firstPage || r.error != null);
        }
        return home != null || homeError != null;
    }

    public BrowsePanel panel() {
        return panel;
    }

    /** True while the home row shows saved lists because the server could not be reached (tests). */
    public boolean offlineShown() {
        return homeOffline;
    }

    /** The home rows as shown, with local and category rows (tests). */
    public Catalog.Home shownHome() {
        return display(home);
    }

    /** The home lists shown (tests). */
    public Catalog.Home home() {
        return home;
    }

    public EditBox searchBox() {
        return search;
    }

    public void cancel() {
        if (homeLoad != null) homeLoad.cancel();
        homeLoad = null;
        for (Cancellable c : categoryLoads.values()) c.cancel();
        categoryLoads.clear();
    }

    private static Component filtersLabel() {
        int n = DiscoverState.activeFilters();
        return n == 0 ? Component.translatable("packs.discover.filters")
                : Component.translatable("packs.discover.filters.count", n);
    }

    // ------------------------------------------------------------------ BrowsePanel.Host

    @Override
    public void openPack(ModCard card) {
        owner.openPack(card);
    }

    @Override
    public void seeAll(Catalog.Section section) {
        Sections.applySeeAll(section);
        refresh();
        panel.setScroll(0);
    }

    @Override
    public void clearAll() {
        DiscoverState.reset();
        refresh();
    }

    @Override
    public void retry() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) {
            startErrorShown = false;
            panel.showLoading();
            PacksClient.start();
            return;
        }
        if (resultsShown) {
            if (DiscoverState.results != null) DiscoverState.results.cancel();
            DiscoverState.results = null;
            showResults(core);
        } else {
            homeError = null;
            if (homeLoad != null) homeLoad.cancel();
            homeLoad = null;
            for (Cancellable c : categoryLoads.values()) c.cancel();
            categoryLoads.clear();
            panel.showLoading();
            showHome(core);
        }
    }

    @Override
    public void retryMore() {
        PacksCore core = PacksClient.coreOrNull();
        if (core != null && DiscoverState.results != null) DiscoverState.results.retryMore(core);
    }

    @Override
    public void openInBrowser() {
        owner.openInBrowser(gg.texturepacks.mod.gui.Links.site());
    }

    // ------------------------------------------------------------------ Tab

    @Override
    public void visitChildren(Consumer<AbstractWidget> visitor) {
        visitor.accept(search);
        visitor.accept(sort);
        visitor.accept(filters);
        visitor.accept(panel);
    }

    @Override
    public void doLayout(ScreenRectangle area) {
        this.area = area;
        int top = area.top() + 8;
        panel.setX(area.left());
        panel.setY(top + ROW_H + 8);
        panel.setWidth(area.width());
        panel.setHeight(Math.max(20, area.bottom() - panel.getY()));
        int left = panel.gridLeft();
        int rowW = panel.gridWidth();
        int searchW = Math.max(80, rowW - SORT_W - FILTERS_W - 2 * SPACING);
        search.setX(left);
        search.setY(top);
        search.setWidth(searchW);
        sort.setX(left + searchW + SPACING);
        sort.setY(top);
        filters.setX(sort.getX() + SORT_W + SPACING);
        filters.setY(top);
    }

    public ScreenRectangle area() {
        return area;
    }
}
