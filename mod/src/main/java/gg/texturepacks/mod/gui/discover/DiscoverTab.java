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
import gg.texturepacks.mod.core.state.Recents;
import gg.texturepacks.mod.core.tasks.Cancellable;
import gg.texturepacks.mod.core.ui.DiscoverSections;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.gui.SleekButton;
import gg.texturepacks.mod.gui.Theme;
import gg.texturepacks.mod.gui.compat.PacksTab;
import gg.texturepacks.mod.gui.compat.Widgets;
import gg.texturepacks.mod.social.Badges;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Discover: search as you type (120 ms debounce, Enter searches at once) in a vanilla text field,
 * vanilla Sort and Filters buttons in the screen header, and one virtualized {@link BrowsePanel}
 * with the home sections (Trending, then carousels) or the infinite-scroll results grid.
 */
public final class DiscoverTab extends PacksTab implements BrowsePanel.Host {
    /** What the tab needs from its screen. */
    public interface Owner {
        void openPack(ModCard card);

        void openFilters();

        void openInBrowser(String url);
    }

    private static final long DEBOUNCE_MS = 120;
    private static final int SPACING = 6;
    /** Narrowest the search field gets before the header moves the toolbar to its own row. */
    private static final int MIN_SEARCH_W = 100;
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
    private final SleekButton sort;
    private final SleekButton filters;
    private final BrowsePanel panel;
    private final int sortW;
    private final int filtersW;
    private ScreenRectangle area = new ScreenRectangle(0, 0, 1, 1);

    private Catalog.Home home;
    private ApiException homeError;
    private boolean homeOffline;
    private Cancellable homeLoad;
    private final Map<String, List<ModCard>> categories = new LinkedHashMap<String, List<ModCard>>();
    private final Map<String, Cancellable> categoryLoads = new HashMap<String, Cancellable>();
    private String playerSig = "";
    /** The downloads list the screen shows ({@code core.downloads().revision()}). */
    private int downloadsShown = -1;
    private int ticks;
    private long searchAt;
    private boolean resultsShown;

    public DiscoverTab(Font font, Owner owner) {
        super(Component.translatable("packs.tab.discover"));
        this.owner = owner;
        search = Widgets.search(font, 180, Component.translatable("packs.discover.search_hint"),
                Component.translatable("packs.discover.search"));
        search.setBordered(true);
        search.setValue(DiscoverState.query);
        search.setResponder(this::onSearchChanged);

        // Fixed widths that fit every label, so the header does not shift when they change
        int widest = 0;
        for (String s : DiscoverState.SORTS) {
            widest = Math.max(widest, font.width(Component.translatable("packs.sort." + s)));
        }
        sortW = Math.max(60, widest + 16);
        filtersW = Math.max(56, font.width(Component.translatable("packs.discover.filters.count", 9)) + 16);

        sort = new SleekButton(sortW, 20, sortLabel(), Theme.Style.SECONDARY, this::cycleSort);
        sort.setTooltip(Tooltip.create(Component.translatable("packs.discover.sort")));

        filters = new SleekButton(filtersW, 20, Component.translatable("packs.discover.filters"),
                Theme.Style.SECONDARY, owner::openFilters);
        filters.setTooltip(Tooltip.create(Component.translatable("packs.discover.filters.tooltip")));
        syncFilterBadge();

        panel = new BrowsePanel(font, DiscoverState.resultsMode() ? BrowsePanel.Mode.RESULTS : BrowsePanel.Mode.HOME, this);
        panel.showLoading();
        panel.setOnScroll(this::rememberScroll);
    }

    private Component sortLabel() {
        return Component.translatable("packs.sort." + DiscoverState.sort);
    }

    private void cycleSort() {
        int i = DiscoverState.SORTS.indexOf(DiscoverState.sort);
        String next = DiscoverState.SORTS.get((i + 1) % DiscoverState.SORTS.size());
        onSortChanged(next);
    }

    /** "Filters", or "Filters (N)" while N filters are on. */
    private void syncFilterBadge() {
        int n = DiscoverState.activeFilters();
        filters.setMessage(n > 0 ? Component.translatable("packs.discover.filters.count", n)
                : Component.translatable("packs.discover.filters"));
    }

    /** Width the toolbar needs: the narrowest search field plus Sort and Filters. */
    public int toolbarMinWidth() {
        return MIN_SEARCH_W + SPACING + sortW + SPACING + filtersW;
    }

    /**
     * Places the search field, Sort and Filters (all 20 px tall) in a row from {@code x} to
     * {@code x + totalW}: Filters at the right end, Sort before it, the search field fills the rest.
     */
    public void layoutToolbar(int x, int y, int totalW) {
        int right = x + totalW;
        filters.setWidth(filtersW);
        filters.setPosition(right - filtersW, y);
        sort.setWidth(sortW);
        sort.setPosition(filters.getX() - SPACING - sortW, y);
        int searchW = Math.max(40, sort.getX() - SPACING - x);

        search.setX(x);
        search.setY(y);
        search.setWidth(searchW);
        search.setHeight(20);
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
        core.downloads().refresh(core); // a file may have been deleted by hand since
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
                homeLoad = null;
                if (!resultsShown) {
                    Catalog.Home shown = display(home);
                    if (shown == null && homeError != null && homeError.isOffline()) {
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
        if (DiscoverState.showsDownloads()) {
            if (model != null) model.cancel();
            downloadsShown = core.downloads().revision();
            model = ResultsModel.local(core.downloads().cards());
            DiscoverState.results = model;
        } else if (model == null || model.local || !model.query.equals(query)) {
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
        List<ModCard> recent = core == null ? Collections.<ModCard>emptyList() : core.recents().cards(Recents.MAX);
        List<ModCard> downloads = Collections.emptyList();
        if (core != null) {
            downloadsShown = core.downloads().revision();
            downloads = core.downloads().cards();
        }
        return DiscoverSections.planHome(source, downloads, playerPacks, recent, categories, isEnthusiast(core));
    }

    private static boolean isEnthusiast(PacksCore core) {
        if (core == null) return false;
        AuthService.State st = core.auth().state();
        if (st.phase != AuthService.Phase.SIGNED_IN) return false;
        AuthDtos.Me me = st.me;
        return me != null && me.isMember();
    }

    // ------------------------------------------------------------------ players here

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
        DiscoverState.leaveDownloads();
        DiscoverState.query = text;
        searchAt = System.currentTimeMillis() + DEBOUNCE_MS;
    }

    private void onSortChanged(String value) {
        DiscoverState.leaveDownloads();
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
        if (core != null) {
            if (core.downloads().stale()) core.downloads().refresh(core);
            if (core.downloads().revision() != downloadsShown) onDownloadsChanged(core);
        }
        if (core != null && !resultsShown && home != null && ticks++ % 20 == 0) {
            String next = computePlayerSig(core);
            if (!next.equals(playerSig)) redrawHomeKeepingScroll();
        }
    }

    private void onDownloadsChanged(PacksCore core) {
        downloadsShown = core.downloads().revision();
        if (resultsShown) {
            if (!DiscoverState.showsDownloads()) return;
            double keep = panel.scroll();
            showResults(core);
            panel.setScroll(keep);
        } else if (home != null) {
            redrawHomeKeepingScroll();
        } else if (homeError != null && homeError.isOffline()) {
            panel.showHome(display(new Catalog.Home()), null, true);
        }
    }

    /** Re-reads the Discover state (query, sort, filters) and shows home or results. */
    public void refresh() {
        rememberScroll();
        syncFilterBadge();
        sort.setMessage(sortLabel());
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

    public boolean offlineShown() {
        return homeOffline;
    }

    public Catalog.Home shownHome() {
        return display(home);
    }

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
        panel.setX(area.left());
        panel.setY(area.top());
        panel.setWidth(area.width());
        panel.setHeight(Math.max(20, area.height()));
    }

    public ScreenRectangle area() {
        return area;
    }
}
