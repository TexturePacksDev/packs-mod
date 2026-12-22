package gg.texturepacks.mod.legacy.gui.discover;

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
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.gui.Cards;
import gg.texturepacks.mod.legacy.gui.FiltersScreen;
import gg.texturepacks.mod.legacy.gui.LinkButton;
import gg.texturepacks.mod.legacy.gui.PackScreen;
import gg.texturepacks.mod.legacy.gui.PacksScreen;
import gg.texturepacks.mod.legacy.gui.Panel;
import gg.texturepacks.mod.legacy.gui.Scroll;
import gg.texturepacks.mod.legacy.gui.Tex;
import gg.texturepacks.mod.legacy.gui.Ui;
import gg.texturepacks.mod.legacy.platform.LegacyMainThread;
import gg.texturepacks.mod.legacy.social.Presence;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiPlayerInfo;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.player.EntityPlayer;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;

/**
 * Discover on 1.7.10: a vanilla search box (search as you type, 200 ms pause, Enter searches now,
 * Esc clears), Sort (Popular, Trending, New, Most liked) and Filters in the header, on the tabs'
 * row when they fit; the home rows planned by {@link DiscoverSections#planHome} (Used by players
 * here when in a world with other Packs players, Recently viewed, Trending, New, PvP, Bedwars,
 * Overlays, and Pack Enthusiasts for enthusiasts or scattered for non-enthusiasts) under upper-case
 * titles with a See all link, one row of cards each (the first ranked row with "#1" to "#3"
 * tags); or the results grid with infinite scroll. One card size everywhere: 3, 4 or 5 columns
 * by the column's width.
 */
public final class DiscoverPanel extends Panel {
    private static final int ID_SORT = 100;
    private static final int ID_FILTERS = 101;
    private static final int ID_CLEAR = 102;
    private static final int ID_SEE_ALL = 200;
    private static final int MAX_SEE_ALL = 12;
    private static final int ID_RETRY = 103;
    /** Between cards in a row. */
    private static final int GAP = 6;
    /** Between rows of the results grid. */
    private static final int ROW_GAP = 8;
    /** A section's title row, the gap under it, and the gap to the next section. */
    private static final int TITLE_ROW = 14;
    private static final int TITLE_GAP = 4;
    private static final int SECTION_GAP = 12;
    /** Rank tags on the featured row ("#1" to "#3"); the row needs this many packs. */
    private static final int RANKED = 3;
    private static final int MIN_SEARCH_W = 100;
    private static final long DEBOUNCE_MS = 200;
    private static final int CATEGORY_LIMIT = 12;
    private static final long PLAYER_BATCH_RETRY_MS = 60_000L;

    /** Enriched cards for packs seen on nearby players (shared across openings in this session). */
    private static final Map<String, ModCard> PLAYER_CARDS = new HashMap<String, ModCard>();
    private static final Map<String, Long> PLAYER_ASKED = new HashMap<String, Long>();

    private GuiTextField search;
    private GuiButton sort;
    private GuiButton filters;
    private LinkButton clear;
    private GuiButton retry;
    private final List<LinkButton> seeAll = new ArrayList<LinkButton>();
    private final int[] seeAllSection = new int[MAX_SEE_ALL];
    private final Scroll scroll = new Scroll();

    private Catalog.Home home;
    private Catalog.Home planned;
    /** The planned sections' names (made when the plan changes, not every frame). */
    private final List<String> sectionNames = new ArrayList<String>();
    /** The planned section drawn with rank tags, or -1. */
    private int featured = -1;
    private ApiException homeError;
    private boolean homeOffline;
    private Cancellable homeLoad;
    private final Map<String, List<ModCard>> categories = new LinkedHashMap<String, List<ModCard>>();
    private final Map<String, Cancellable> categoryLoads = new LinkedHashMap<String, Cancellable>();
    private long searchChangedAt;
    private boolean searchPending;
    private String playerSig = "";
    private boolean lastEnthusiast;
    private int playerTick;

    // layout
    private int left;
    private int contentW;
    private int cols;
    private int cardW;
    private int cardH;
    private int headerH = PacksScreen.HEADER_H + 28;

    /** The results heading, made again only when what it says changes. */
    private String headTitle = "";
    private String headCount = "";
    private int headCountX;
    private ResultsModel headResults;
    private boolean headFirstPage;
    private int headTotal = -1;
    private String headQuery;
    private String headSection;
    private String headSort;
    private boolean headReady;

    private static final class Hit {
        ModCard card;
        int x;
        int y;
        int w;
        int h;
        /** Home: the row index into planned.sections; results: -1. */
        int row;
        /** The card's place in its row (home) or in the list (results). */
        int index;
    }

    /** Recently viewed (newest first, from this computer only: packs/recents.json). */
    private List<ModCard> recent = Collections.emptyList();
    /** The downloads list the screen shows ({@code core.downloads().revision()}). */
    private int downloadsShown = -1;
    /** Keyboard focus: the home row (or -1 in results) and the card in it; index -1 is no focus. */
    private int focusRow = -1;
    private int focus = -1;
    /** Scroll the focused card into view at the next frame. */
    private boolean reveal;
    private int focusTop;
    private int focusBottom;
    private boolean focusPlaced;

    private final List<Hit> hits = new ArrayList<Hit>();
    private int hitCount;

    @Override
    public int headerHeight() {
        return headerH;
    }

    @Override
    public float scroll() {
        return scroll.value;
    }

    @Override
    public void init(int width, int height) {
        left = screen.contentLeft();
        contentW = screen.contentWidth();
        int right = left + contentW;
        // Sort and Filters are as wide as their longest label, so they never change size.
        int sortW = 0;
        for (String s : DiscoverState.SORTS) sortW = Math.max(sortW, Ui.width(Ui.tr("packs.sort." + s)));
        sortW = Math.max(60, sortW + 16);
        int filW = Math.max(Ui.width(Ui.tr("packs.discover.filters")), Ui.width(Ui.tr("packs.discover.filters.count", 9))) + 16;
        // On the tabs' row when the search box still gets a useful width, else on a row of its own.
        int rowX = screen.tabsRight();
        int y;
        int searchX;
        if (right - rowX >= MIN_SEARCH_W + 4 + sortW + 4 + filW) {
            y = PacksScreen.HEADER_ROW_Y;
            searchX = rowX;
            headerH = PacksScreen.HEADER_H;
        } else {
            y = PacksScreen.HEADER_H + 2;
            searchX = left;
            headerH = PacksScreen.HEADER_H + 28;
        }
        int searchW = Math.max(40, right - searchX - sortW - filW - 8);
        String text = search == null ? DiscoverState.query : search.getText();
        search = new GuiTextField(Ui.font(), searchX + 1, y + 1, searchW - 2, 18);
        search.setMaxStringLength(64);
        search.setText(text);
        search.setFocused(false);
        sort = add(new GuiButton(ID_SORT, right - filW - 4 - sortW, y, sortW, 20, sortLabel()));
        screen.setTooltip(sort, Ui.tr("packs.discover.sort"));
        filters = add(new GuiButton(ID_FILTERS, right - filW, y, filW, 20, filtersLabel()));
        screen.setTooltip(filters, Ui.tr("packs.discover.filters.tooltip"));
        clear = (LinkButton) addList(new LinkButton(ID_CLEAR, Ui.tr("packs.discover.clear")));
        retry = addList(new GuiButton(ID_RETRY, 0, 0, 80, 20, Ui.tr("packs.action.retry")));
        seeAll.clear();
        for (int i = 0; i < MAX_SEE_ALL; i++) {
            LinkButton b = (LinkButton) addList(new LinkButton(ID_SEE_ALL + i, Ui.tr("packs.discover.see_all")));
            b.visible = false;
            seeAll.add(b);
        }
        cols = contentW < 620 ? 3 : contentW < 820 ? 4 : 5;
        cardW = Math.max(1, (contentW - (cols - 1) * GAP) / cols);
        cardH = Cards.height(cardW);
        headReady = false;
        LegacyClient.whenReady(new Runnable() {
            @Override
            public void run() {
                start();
            }
        });
        scroll.value = (float) (DiscoverState.resultsMode() ? DiscoverState.resultsScroll : DiscoverState.homeScroll);
    }

    /** The sort's name alone ("Popular"); the button's tooltip says it is the sort. */
    private String sortLabel() {
        return Ui.tr("packs.sort." + DiscoverState.sort);
    }

    private String filtersLabel() {
        int n = DiscoverState.activeFilters();
        return n > 0 ? Ui.tr("packs.discover.filters.count", n) : Ui.tr("packs.discover.filters");
    }

    private void start() {
        PacksCore core = LegacyClient.coreOrNull();
        if (core == null) return;
        recent = core.recents().cards(Recents.MAX);
        core.downloads().refresh(core); // a file may have been deleted by hand since
        if (DiscoverState.resultsMode()) {
            ensureResults(core);
        } else {
            loadHome(core);
            loadCategories(core);
        }
    }

    private void loadHome(final PacksCore core) {
        String path = ApiClient.homePath(core.game().packFormat());
        Catalog.Home cached = core.json().peek(path, Catalog.Home.class);
        if (cached != null) {
            home = cached;
            rebuildHome(core);
        }
        if (homeLoad != null) homeLoad.cancel();
        homeLoad = core.json().load(path, Catalog.Home.class, PacksCore.LIST_MAX_AGE_MS, new JsonCache.Listener<Catalog.Home>() {
            @Override
            public void onData(Catalog.Home data, boolean fresh) {
                home = data;
                homeError = null;
                homeOffline = false;
                rebuildHome(core);
            }

            @Override
            public void onError(ApiException error, boolean hasData) {
                if (hasData) homeOffline = error.isOffline();
                else homeError = error;
                rebuildHome(core);
            }
        });
    }

    private void loadCategories(final PacksCore core) {
        for (int i = 0; i < DiscoverSections.CATEGORY_TAGS.size(); i++) {
            final String tag = DiscoverSections.CATEGORY_TAGS.get(i);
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
                        if (!DiscoverState.resultsMode() && home != null) rebuildHome(core);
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

    private void rebuildHome(PacksCore core) {
        if (core == null) {
            setPlan(null);
            return;
        }
        Catalog.Home source = home;
        if (source == null) {
            if (homeError != null && homeError.isOffline()) {
                Catalog.Home local = DiscoverSections.planHome(new Catalog.Home(), downloads(core), collectPlayerPacks(core), recent, categories, isEnthusiast(core));
                if (!local.sections.isEmpty()) {
                    setPlan(local);
                    homeOffline = true;
                    return;
                }
            }
            setPlan(null);
            return;
        }
        lastEnthusiast = isEnthusiast(core);
        setPlan(DiscoverSections.planHome(source, downloads(core), collectPlayerPacks(core), recent, categories, lastEnthusiast));
    }

    /**
     * The home plan, its section names, and the row shown with rank tags: the first ranked section
     * (not a local one: Downloads, Used by players here, Recently viewed) with at least three packs.
     */
    private void setPlan(Catalog.Home plan) {
        planned = plan;
        sectionNames.clear();
        featured = -1;
        if (plan == null) return;
        for (int i = 0; i < plan.sections.size(); i++) {
            Catalog.Section s = plan.sections.get(i);
            sectionNames.add(Sections.name(s.id, s.title));
            if (featured < 0 && !Sections.isLocal(s.id) && s.items.size() >= RANKED) featured = i;
        }
    }

    private List<ModCard> downloads(PacksCore core) {
        downloadsShown = core.downloads().revision();
        return core.downloads().cards();
    }

    private static boolean isEnthusiast(PacksCore core) {
        if (core == null) return false;
        AuthService.State st = core.auth().state();
        if (st.phase != AuthService.Phase.SIGNED_IN) return false;
        AuthDtos.Me me = st.me;
        return me != null && me.isMember();
    }

    // ------------------------------------------------------------------ players here

    /** Collects unique UUIDs for other players in the tab list and loaded world. */
    private static Set<UUID> collectNearbyPlayerIds(Minecraft mc, NetHandlerPlayClient net, UUID self) {
        Set<UUID> ids = new LinkedHashSet<UUID>();
        if (net != null && net.playerInfoList != null) {
            for (Object obj : net.playerInfoList) {
                if (!(obj instanceof GuiPlayerInfo)) continue;
                GuiPlayerInfo info = (GuiPlayerInfo) obj;
                UUID id = Presence.uuidForName(info.name);
                if (id != null && !id.equals(self)) ids.add(id);
            }
        }
        if (mc.theWorld != null && mc.theWorld.playerEntities != null) {
            for (Object obj : mc.theWorld.playerEntities) {
                if (!(obj instanceof EntityPlayer)) continue;
                EntityPlayer player = (EntityPlayer) obj;
                UUID id = player.getUniqueID();
                if (id != null && !id.equals(self)) ids.add(id);
            }
        }
        return ids;
    }

    /** Packs shared by other Packs players in the current world, ordered by player count. */
    private List<ModCard> collectPlayerPacks(PacksCore core) {
        Minecraft mc = Minecraft.getMinecraft();
        NetHandlerPlayClient net = mc.getNetHandler();
        if (core == null || mc.theWorld == null || !core.settings().showIconsOnOthers) {
            playerSig = "";
            return Collections.emptyList();
        }
        UUID self = mc.thePlayer == null ? null : mc.thePlayer.getUniqueID();
        final Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        final Map<String, PresenceDtos.Pack> refs = new HashMap<String, PresenceDtos.Pack>();
        for (UUID id : collectNearbyPlayerIds(mc, net, self)) {
            PresenceDtos.User u = core.presence().get(id);
            if (u == null || u.pack == null || !ModCard.isValidSlug(u.pack.slug)) continue;
            Integer prev = counts.get(u.pack.slug);
            counts.put(u.pack.slug, prev == null ? 1 : prev + 1);
            if (!refs.containsKey(u.pack.slug)) refs.put(u.pack.slug, u.pack);
        }
        if (counts.isEmpty()) {
            playerSig = "";
            return Collections.emptyList();
        }
        List<String> slugs = new ArrayList<String>(counts.keySet());
        Collections.sort(slugs, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                int cmp = Integer.compare(counts.get(b), counts.get(a));
                if (cmp != 0) return cmp;
                String ta = refs.get(a).title == null ? a : refs.get(a).title;
                String tb = refs.get(b).title == null ? b : refs.get(b).title;
                return ta.compareToIgnoreCase(tb);
            }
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
        Minecraft mc = Minecraft.getMinecraft();
        NetHandlerPlayClient net = mc.getNetHandler();
        if (core == null || mc.theWorld == null || !core.settings().showIconsOnOthers) return "";
        UUID self = mc.thePlayer == null ? null : mc.thePlayer.getUniqueID();
        final Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        for (UUID id : collectNearbyPlayerIds(mc, net, self)) {
            PresenceDtos.User u = core.presence().get(id);
            if (u == null || u.pack == null || !ModCard.isValidSlug(u.pack.slug)) continue;
            Integer prev = counts.get(u.pack.slug);
            counts.put(u.pack.slug, prev == null ? 1 : prev + 1);
        }
        if (counts.isEmpty()) return "";
        List<String> slugs = new ArrayList<String>(counts.keySet());
        Collections.sort(slugs, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                int cmp = Integer.compare(counts.get(b), counts.get(a));
                return cmp != 0 ? cmp : a.compareToIgnoreCase(b);
            }
        });
        StringBuilder sig = new StringBuilder();
        for (String slug : slugs) sig.append(slug).append(PLAYER_CARDS.containsKey(slug) ? ":F;" : ":S;");
        return sig.toString();
    }

    private void fetchPlayerCards(final PacksCore core, final List<String> slugs) {
        core.executors().api(new Callable<Void>() {
            @Override
            public Void call() {
                try {
                    final Catalog.Cards batch = core.api().batch(slugs, false);
                    LegacyMainThread.enqueue(new Runnable() {
                        @Override
                        public void run() {
                            boolean changed = false;
                            if (batch != null && batch.items != null) {
                                for (ModCard c : batch.items) {
                                    if (c != null && c.slug != null) {
                                        PLAYER_CARDS.put(c.slug, c);
                                        changed = true;
                                    }
                                }
                            }
                            if (changed && !DiscoverState.resultsMode() && home != null) rebuildHome(core);
                        }
                    });
                } catch (ApiException e) {
                    Log.debug("player packs batch failed: " + e.code);
                }
                return null;
            }
        });
    }

    private static ModCard stubCard(PresenceDtos.Pack ref) {
        ModCard c = new ModCard();
        c.slug = ref.slug;
        c.title = ref.title != null && !ref.title.isEmpty() ? ref.title : ref.slug;
        c.icon = ref.icon;
        c.normalize();
        return c;
    }

    private void ensureResults(PacksCore core) {
        PackQuery q = DiscoverState.query(core.game().packFormat());
        ResultsModel r = DiscoverState.results;
        if (DiscoverState.showsDownloads()) {
            if (r != null && r.local && downloadsShown == core.downloads().revision()) return;
            if (r != null) r.cancel();
            downloadsShown = core.downloads().revision();
            DiscoverState.results = ResultsModel.local(core.downloads().cards());
            return;
        }
        if (r != null && !r.local && r.query.equals(q)) return;
        if (r != null) r.cancel();
        r = new ResultsModel(q);
        DiscoverState.results = r;
        r.start(core);
    }

    /** The query, sort or filters changed: the results list starts over at the top. */
    private void queryChanged() {
        PacksCore core = LegacyClient.coreOrNull();
        DiscoverState.resultsScroll = 0;
        scroll.value = 0;
        sort.displayString = sortLabel();
        filters.displayString = filtersLabel();
        clearFocus();
        if (core == null) return;
        if (DiscoverState.resultsMode()) {
            ensureResults(core);
        } else {
            if (DiscoverState.results != null) DiscoverState.results.cancel();
            DiscoverState.results = null;
            scroll.value = (float) DiscoverState.homeScroll;
            loadHome(core);
            loadCategories(core);
        }
    }

    @Override
    public void tick() {
        if (search != null) search.updateCursorCounter();
        if (searchPending && System.currentTimeMillis() - searchChangedAt >= DEBOUNCE_MS) {
            searchPending = false;
            commitSearch();
        }
        PacksCore core = LegacyClient.coreOrNull();
        if (core != null) {
            if (core.downloads().stale()) core.downloads().refresh(core);
            if (core.downloads().revision() != downloadsShown) onDownloadsChanged(core);
        }
        if (core != null && !DiscoverState.resultsMode() && home != null && ++playerTick % 20 == 0) {
            boolean ent = isEnthusiast(core);
            String sig = computePlayerSig(core);
            if (ent != lastEnthusiast || !sig.equals(playerSig)) rebuildHome(core);
        }
    }

    private void onDownloadsChanged(PacksCore core) {
        if (!DiscoverState.resultsMode()) {
            rebuildHome(core);
        } else if (DiscoverState.showsDownloads()) {
            ensureResults(core);
            clearFocus();
        }
        downloadsShown = core.downloads().revision();
    }

    private void commitSearch() {
        String text = search.getText().trim();
        if (text.equals(DiscoverState.query.trim())) return;
        DiscoverState.leaveDownloads();
        DiscoverState.query = text;
        if (text.isEmpty()) {
            DiscoverState.browsing = false;
            DiscoverState.fromSection = null;
        }
        queryChanged();
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void drawList(int mouseX, int mouseY, float partialTicks) {
        hitCount = 0;
        for (GuiButton b : seeAll) b.visible = false;
        clear.visible = false;
        retry.visible = false;
        int top = screen.top();
        int bottom = screen.bottom();
        int y = top + 6 - (int) scroll.value;
        boolean inList = mouseY >= top && mouseY < bottom;
        PacksCore core = LegacyClient.coreOrNull();
        int contentH;
        if (core == null && LegacyClient.startError() != null) {
            Ui.centered(Ui.tr("packs.error.generic"), width / 2, top + 20, Ui.RED);
            retry.xPosition = width / 2 - 40;
            retry.yPosition = top + 36;
            retry.visible = true;
            contentH = 64;
        } else {
            focusPlaced = false;
            if (DiscoverState.resultsMode()) contentH = drawResults(y, top, bottom, mouseX, inList ? mouseY : -1);
            else contentH = drawHome(y, top, bottom, mouseX, inList ? mouseY : -1);
            if (reveal && focusPlaced) {
                // Keep the card the arrow keys moved to inside the list (applied at the next frame).
                if (focusTop < top + 4) scroll.value -= top + 4 - focusTop;
                else if (focusBottom > bottom - 4) scroll.value += focusBottom - (bottom - 4);
                reveal = false;
            }
        }
        scroll.set(contentH + 12, bottom - top);
        if (DiscoverState.resultsMode()) DiscoverState.resultsScroll = scroll.value;
        else DiscoverState.homeScroll = scroll.value;
    }

    private int drawHome(int y0, int top, int bottom, int mouseX, int mouseY) {
        int y = y0;
        Catalog.Home shown = planned;
        if (shown == null) {
            if (homeError != null) {
                Ui.centered(problem(homeError), width / 2, y + 10, Ui.RED);
                retry.xPosition = width / 2 - 40;
                retry.yPosition = y + 24;
                retry.visible = true;
                return 50;
            }
            // The skeleton: three rows in the final geometry.
            for (int s = 0; s < 3; s++) {
                Gui.drawRect(left, y + 3, left + 70, y + 10, Cards.PLACEHOLDER);
                y += TITLE_ROW + TITLE_GAP;
                for (int c = 0; c < cols; c++) Cards.draw(null, colX(c, cols, cardW), y, cardW, false);
                y += cardH + SECTION_GAP;
            }
            return y - y0;
        }
        if (homeOffline) {
            Ui.text(Ui.tr("packs.error.offline_saved"), left, y + 2, Ui.GREY);
            y += 14;
        }
        int btn = 0;
        for (int si = 0; si < shown.sections.size(); si++) {
            Catalog.Section section = shown.sections.get(si);
            if (y + TITLE_ROW > top && y < bottom && si < sectionNames.size()) {
                Ui.sectionTitle(sectionNames.get(si), left, y + 3, Sections.color(section.id));
            }
            boolean more = Sections.DOWNLOADS.equals(section.id) ? section.items.size() > cols : !Sections.isLocal(section.id);
            if (more && btn < seeAll.size()) {
                LinkButton b = seeAll.get(btn);
                seeAllSection[btn] = si;
                b.xPosition = left + contentW - b.width;
                b.yPosition = y + 1;
                b.visible = y + TITLE_ROW > top && y < bottom;
                btn++;
            }
            y += TITLE_ROW + TITLE_GAP;
            y = drawRow(section.items, si, y, top, bottom, mouseX, mouseY);
            y += SECTION_GAP;
        }
        return y - y0;
    }

    /** Left edge of card {@code i} of {@code n} spread edge to edge across the column. */
    private int colX(int i, int n, int w) {
        return n <= 1 ? left : left + i * (contentW - w) / (n - 1);
    }

    /** One home row of cards (as many as fit, ranked in the featured row); returns the y under it. */
    private int drawRow(List<ModCard> items, int row, int y, int top, int bottom, int mouseX, int mouseY) {
        int n = Math.min(cols, items.size());
        boolean ranked = row == featured;
        for (int c = 0; c < n; c++) {
            ModCard card = items.get(c);
            int x = colX(c, cols, cardW);
            boolean focused = focusRow == row && focus == c;
            if (focused) placeFocus(y, cardH);
            if (y + cardH > top && y < bottom) {
                boolean hover = mouseX >= x && mouseX < x + cardW && mouseY >= y && mouseY < y + cardH;
                Cards.draw(card, x, y, cardW, ranked && c < RANKED ? c : -1, hover || focused);
                if (hover && Cards.titleCut(card, cardW)) screen.tip(card.title, mouseX, mouseY);
                addHit(card, x, y, cardW, cardH, row, c);
            } else if (y >= bottom && y < bottom + cardH * 2) {
                Tex.get().prefetch(card.thumb);
            }
        }
        return y + cardH;
    }

    private void placeFocus(int y, int h) {
        focusPlaced = true;
        focusTop = y;
        focusBottom = y + h;
    }

    /** The results heading (title and count), made again only when what it says changes. */
    private void updateHead(ResultsModel r) {
        boolean first = r != null && r.firstPage;
        int total = r == null ? -1 : r.total;
        if (headReady && r == headResults && first == headFirstPage && total == headTotal && DiscoverState.query == headQuery
                && DiscoverState.fromSection == headSection && DiscoverState.sort == headSort) {
            return;
        }
        headReady = true;
        headResults = r;
        headFirstPage = first;
        headTotal = total;
        headQuery = DiscoverState.query;
        headSection = DiscoverState.fromSection;
        headSort = DiscoverState.sort;
        String q = DiscoverState.query.trim();
        String title;
        if (!q.isEmpty()) title = "\"" + q + "\"";
        else if (DiscoverState.fromSection != null) title = Sections.name(DiscoverState.fromSection, DiscoverState.fromTitle);
        else title = Ui.tr("packs.sort." + DiscoverState.sort);
        if (!first) headCount = Ui.tr("packs.discover.loading");
        else if (total == 1) headCount = Ui.tr("packs.discover.count.one");
        else headCount = Ui.tr("packs.discover.count", Ui.count(total));
        int room = contentW - clear.width - 8 - Ui.width(headCount) - 6;
        headTitle = Ui.upper(Ui.trim(title, Math.max(24, room)));
        headCountX = left + Ui.width(headTitle) + 6;
    }

    private int drawResults(int y0, int top, int bottom, int mouseX, int mouseY) {
        int y = y0;
        ResultsModel r = DiscoverState.results;
        updateHead(r);
        Ui.text(headTitle, left, y + 3, Ui.WHITE);
        Ui.text(headCount, headCountX, y + 3, Ui.GREY);
        clear.xPosition = left + contentW - clear.width;
        clear.yPosition = y + 1;
        clear.visible = y + TITLE_ROW > top;
        y += TITLE_ROW + TITLE_GAP;
        if (r == null || (!r.firstPage && r.error == null)) {
            for (int i = 0; i < cols * 2; i++) {
                Cards.draw(null, colX(i % cols, cols, cardW), y + (i / cols) * (cardH + ROW_GAP), cardW, false);
            }
            return y - y0 + 2 * (cardH + ROW_GAP);
        }
        if (r.error != null && r.items.isEmpty()) {
            Ui.centered(problem(r.error), width / 2, y + 10, Ui.RED);
            retry.xPosition = width / 2 - 40;
            retry.yPosition = y + 24;
            retry.visible = true;
            return y - y0 + 50;
        }
        if (r.offline) {
            Ui.text(Ui.tr("packs.error.offline_saved"), left, y, Ui.GREY);
            y += 14;
        }
        if (r.items.isEmpty()) {
            Ui.centered(Ui.tr("packs.discover.no_results"), width / 2, y + 10, Ui.GREY);
            return y - y0 + 30;
        }
        int rows = (r.items.size() + cols - 1) / cols;
        for (int i = 0; i < r.items.size(); i++) {
            int x = colX(i % cols, cols, cardW);
            int cy = y + (i / cols) * (cardH + ROW_GAP);
            ModCard card = r.items.get(i);
            boolean focused = focusRow < 0 && focus == i;
            if (focused) placeFocus(cy, cardH);
            if (cy + cardH > top && cy < bottom) {
                boolean hover = mouseX >= x && mouseX < x + cardW && mouseY >= cy && mouseY < cy + cardH;
                Cards.draw(card, x, cy, cardW, hover || focused);
                if (hover && Cards.titleCut(card, cardW)) screen.tip(card.title, mouseX, mouseY);
                addHit(card, x, cy, cardW, cardH, -1, i);
            } else if (cy >= bottom && cy < bottom + (cardH + ROW_GAP) * 2) {
                Tex.get().prefetch(card.thumb);
            }
        }
        y += rows * (cardH + ROW_GAP);
        // Infinite scroll: the next page when the end of the list comes near.
        PacksCore core = LegacyClient.coreOrNull();
        if (core != null && r.hasMore() && y - bottom < cardH * 2) r.loadMore(core);
        if (r.loadingMore) {
            Ui.centered(Ui.tr("packs.discover.loading"), width / 2, y + 4, Ui.GREY);
            y += 20;
        } else if (r.moreError != null) {
            retry.xPosition = width / 2 - 40;
            retry.yPosition = y;
            retry.visible = true;
            y += 24;
        }
        return y - y0;
    }

    private void addHit(ModCard card, int x, int y, int w, int height, int row, int index) {
        Hit h;
        if (hitCount < hits.size()) {
            h = hits.get(hitCount);
        } else {
            h = new Hit();
            hits.add(h);
        }
        h.card = card;
        h.x = x;
        h.y = y;
        h.w = w;
        h.h = height;
        h.row = row;
        h.index = index;
        hitCount++;
    }

    private static String problem(ApiException e) {
        if (e.isOffline()) return Ui.tr("packs.error.offline");
        if (e.isCloudflare()) return Ui.tr("packs.error.cloudflare");
        if (e.isRateLimited()) return Ui.tr("packs.error.rate_limited");
        return Ui.tr("packs.error.generic");
    }

    /** The vanilla scrollbar at the screen's right edge, inset 4 px from the header and footer. */
    private int scrollX() {
        return width - 10;
    }

    private int scrollTop() {
        return screen.top() + 4;
    }

    private int scrollBottom() {
        return screen.bottom() - 4;
    }

    @Override
    public void drawListOverlay(int mouseX, int mouseY) {
        scroll.draw(scrollX(), scrollTop(), scrollBottom());
    }

    @Override
    public void drawHeader(int mouseX, int mouseY) {
        search.drawTextBox();
        if (search.getText().isEmpty() && !search.isFocused()) {
            Ui.font().drawStringWithShadow(Ui.tr("packs.discover.search_hint"), search.xPosition + 4, search.yPosition + 5, Ui.DARK_GREY);
        }
    }

    // ------------------------------------------------------------------ input

    @Override
    public void action(GuiButton b) {
        PacksCore core = LegacyClient.coreOrNull();
        if (b.id == ID_SORT) {
            int i = DiscoverState.SORTS.indexOf(DiscoverState.sort);
            DiscoverState.leaveDownloads();
            DiscoverState.sort = DiscoverState.SORTS.get((i + 1) % DiscoverState.SORTS.size());
            // Changing the sort shows the full sorted list.
            DiscoverState.browsing = true;
            queryChanged();
        } else if (b.id == ID_FILTERS) {
            Minecraft.getMinecraft().displayGuiScreen(new FiltersScreen(screen, new Runnable() {
                @Override
                public void run() {
                    queryChanged();
                }
            }));
        } else if (b.id == ID_CLEAR) {
            DiscoverState.reset();
            search.setText("");
            queryChanged();
        } else if (b.id == ID_RETRY) {
            if (core == null) {
                LegacyClient.startNow();
                return;
            }
            if (DiscoverState.resultsMode()) {
                ResultsModel r = DiscoverState.results;
                if (r != null && r.moreError != null) r.retryMore(core);
                else {
                    DiscoverState.results = null;
                    ensureResults(core);
                }
            } else {
                homeError = null;
                loadHome(core);
                loadCategories(core);
            }
        } else if (b.id >= ID_SEE_ALL && b.id < ID_SEE_ALL + MAX_SEE_ALL) {
            int btn = b.id - ID_SEE_ALL;
            int si = seeAllSection[btn];
            if (planned != null && si >= 0 && si < planned.sections.size()) {
                Catalog.Section s = planned.sections.get(si);
                if (!Sections.isLocal(s.id) || Sections.DOWNLOADS.equals(s.id)) {
                    Sections.applySeeAll(s);
                    search.setText("");
                    queryChanged();
                }
            }
        }
    }

    @Override
    public void mouseClickedAnywhere(int mouseX, int mouseY, int button) {
        search.mouseClicked(mouseX, mouseY, button);
        if (button == 0 && scroll.press(mouseX, mouseY, scrollX(), scrollTop(), scrollBottom())) return;
    }

    @Override
    public void listClicked(int mouseX, int mouseY, int button) {
        if (button != 0 || scroll.dragging()) return;
        clearFocus();
        for (int i = 0; i < hitCount; i++) {
            Hit h = hits.get(i);
            if (mouseX >= h.x && mouseX < h.x + h.w && mouseY >= h.y && mouseY < h.y + h.h) {
                Ui.click();
                open(h.card);
                return;
            }
        }
    }

    private void open(ModCard card) {
        Minecraft.getMinecraft().displayGuiScreen(new PackScreen(screen, card));
    }

    @Override
    public void mouseDragged(int mouseX, int mouseY) {
        scroll.drag(mouseY, scrollTop(), scrollBottom());
    }

    @Override
    public void mouseReleased() {
        scroll.release();
    }

    @Override
    public void wheel(int direction, int mouseX, int mouseY) {
        scroll.wheel(direction);
    }

    @Override
    public boolean key(char c, int code) {
        if (code == Keyboard.KEY_F && net.minecraft.client.gui.GuiScreen.isCtrlKeyDown()) {
            search.setFocused(true);
            return true;
        }
        if (search.isFocused()) {
            if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) {
                searchPending = false;
                commitSearch();
                return true;
            }
            if (code == Keyboard.KEY_DOWN) {
                // Down from the search box goes into the cards.
                search.setFocused(false);
                focusFirstVisible();
                return true;
            }
            if (search.textboxKeyTyped(c, code)) {
                searchPending = true;
                searchChangedAt = System.currentTimeMillis();
                return true;
            }
        }
        if (code == Keyboard.KEY_TAB) {
            search.setFocused(!search.isFocused());
            if (search.isFocused()) clearFocus();
            return true;
        }
        if (search.isFocused()) return false;
        if (code == Keyboard.KEY_LEFT || code == Keyboard.KEY_RIGHT || code == Keyboard.KEY_UP || code == Keyboard.KEY_DOWN) {
            move(code);
            return true;
        }
        if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) {
            ModCard card = focusedCard();
            if (card != null) {
                Ui.click();
                open(card);
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ keyboard focus

    private void clearFocus() {
        focus = -1;
        focusRow = -1;
        reveal = false;
    }

    private List<ModCard> homeRow(int row) {
        return planned == null || row < 0 || row >= planned.sections.size()
                ? Collections.<ModCard>emptyList() : planned.sections.get(row).items;
    }

    private int homeRows() {
        return planned == null ? 0 : planned.sections.size();
    }

    private int homeRowSize(int row) {
        return Math.min(cols, homeRow(row).size());
    }

    private List<ModCard> resultItems() {
        ResultsModel r = DiscoverState.results;
        return r == null ? Collections.<ModCard>emptyList() : r.items;
    }

    /** The card with the keyboard focus, or null. */
    private ModCard focusedCard() {
        if (focus < 0) return null;
        if (DiscoverState.resultsMode()) {
            List<ModCard> items = resultItems();
            return focusRow < 0 && focus < items.size() ? items.get(focus) : null;
        }
        if (focusRow < 0 || focusRow >= homeRows()) return null;
        List<ModCard> row = homeRow(focusRow);
        return focus < Math.min(cols, row.size()) ? row.get(focus) : null;
    }

    /** Focus on the first card on screen (or the first card at all). */
    private void focusFirstVisible() {
        boolean results = DiscoverState.resultsMode();
        if (hitCount > 0) {
            Hit h = hits.get(0);
            focusRow = results ? -1 : h.row;
            focus = h.index;
        } else if (results) {
            focusRow = -1;
            focus = resultItems().isEmpty() ? -1 : 0;
        } else {
            focusRow = -1;
            focus = -1;
            for (int r = 0; r < homeRows(); r++) {
                if (homeRowSize(r) > 0) {
                    focusRow = r;
                    focus = 0;
                    break;
                }
            }
        }
        reveal = focus >= 0;
    }

    private void move(int code) {
        if (focusedCard() == null) {
            focusFirstVisible();
            return;
        }
        if (DiscoverState.resultsMode()) {
            int n = resultItems().size();
            int i = focus;
            if (code == Keyboard.KEY_LEFT) i = Math.max(0, i - 1);
            else if (code == Keyboard.KEY_RIGHT) i = Math.min(n - 1, i + 1);
            else if (code == Keyboard.KEY_UP) i -= cols;
            else if (code == Keyboard.KEY_DOWN) i = i + cols < n ? i + cols : (i / cols < (n - 1) / cols ? n - 1 : i);
            if (i < 0) {
                // Up from the top row: back to the search box.
                clearFocus();
                search.setFocused(true);
                return;
            }
            focus = i;
        } else {
            int row = focusRow;
            int i = focus;
            if (code == Keyboard.KEY_LEFT) {
                i = Math.max(0, i - 1);
            } else if (code == Keyboard.KEY_RIGHT) {
                i = Math.min(homeRowSize(row) - 1, i + 1);
            } else {
                int step = code == Keyboard.KEY_UP ? -1 : 1;
                int r = row + step;
                while (r >= 0 && r < homeRows() && homeRowSize(r) == 0) r += step;
                if (r < 0) {
                    clearFocus();
                    search.setFocused(true);
                    return;
                }
                if (r >= homeRows()) return;
                row = r;
                i = Math.min(i, homeRowSize(r) - 1);
            }
            focusRow = row;
            focus = i;
        }
        reveal = true;
    }

    /** Smoke walk: a key press as the player would make it. */
    public boolean keyForSmoke(int code) {
        return key((char) 0, code);
    }

    /** Smoke checks: the focused card's slug, or null. */
    public String focusedSlug() {
        ModCard c = focusedCard();
        return c == null ? null : c.slug;
    }

    /** Smoke checks: the title of the first home row. */
    public String firstRowTitle() {
        return planned == null || planned.sections.isEmpty() ? null
                : Sections.name(planned.sections.get(0).id, planned.sections.get(0).title);
    }

    @Override
    public boolean back() {
        if (!search.getText().isEmpty()) {
            search.setText("");
            searchPending = false;
            commitSearch();
            return true;
        }
        if (DiscoverState.resultsMode()) {
            DiscoverState.reset();
            queryChanged();
            return true;
        }
        return false;
    }

    @Override
    public void removed() {
        if (homeLoad != null) homeLoad.cancel();
        homeLoad = null;
        for (Cancellable c : categoryLoads.values()) c.cancel();
        categoryLoads.clear();
    }

    /** Smoke clicks: the first card's box (x, y, w, h), or null. */
    public int[] firstCardBox() {
        if (hitCount == 0) return null;
        Hit h = hits.get(0);
        return new int[]{h.x, h.y, h.w, h.h};
    }

    /** Smoke clicks: the search field's box (x, y, w, h) and focus. */
    public int[] searchBox() {
        return new int[]{search.xPosition, search.yPosition, search.width, search.height};
    }

    public boolean searchFocused() {
        return search.isFocused();
    }

    /** Smoke clicks: the home as after a failed load (the Retry button shows). */
    public void failHomeForSmoke() {
        if (homeLoad != null) homeLoad.cancel();
        homeLoad = null;
        home = null;
        setPlan(null);
        homeError = new ApiException(0, "network", "smoke: home failed", 0, null, null);
    }

    public boolean homeLoaded() {
        return home != null;
    }

    /** Smoke walk: the first card shown (or null). */
    public ModCard firstCard() {
        return hitCount > 0 ? hits.get(0).card : null;
    }
}
