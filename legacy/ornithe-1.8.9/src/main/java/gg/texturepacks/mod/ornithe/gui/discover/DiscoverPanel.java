package gg.texturepacks.mod.ornithe.gui.discover;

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
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.gui.Cards;
import gg.texturepacks.mod.ornithe.gui.FiltersScreen;
import gg.texturepacks.mod.ornithe.gui.PackScreen;
import gg.texturepacks.mod.ornithe.gui.Panel;
import gg.texturepacks.mod.ornithe.gui.Scroll;
import gg.texturepacks.mod.ornithe.gui.Tex;
import gg.texturepacks.mod.ornithe.gui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;

/** Discover tab on Ornithe 1.8.9, backed by {@link DiscoverSections#planHome}. */
public final class DiscoverPanel extends Panel {
    private static final int ID_SORT = 100;
    private static final int ID_FILTERS = 101;
    private static final int ID_CLEAR = 102;
    private static final int ID_SEE_ALL = 200;
    private static final int MAX_SEE_ALL = 12;
    private static final int ID_RETRY = 103;
    private static final int GAP = 8;
    private static final int MIN_CARD = 112;
    private static final long DEBOUNCE_MS = 200;
    private static final int CATEGORY_LIMIT = 12;
    private static final long PLAYER_BATCH_RETRY_MS = 60_000L;

    private static final Map<String, ModCard> PLAYER_CARDS = new HashMap<String, ModCard>();
    private static final Map<String, Long> PLAYER_ASKED = new HashMap<String, Long>();

    private TextFieldWidget search;
    private ButtonWidget sort;
    private ButtonWidget filters;
    private ButtonWidget clear;
    private ButtonWidget retry;
    private final List<ButtonWidget> seeAll = new ArrayList<ButtonWidget>();
    private final int[] seeAllSection = new int[MAX_SEE_ALL];
    private final Scroll scroll = new Scroll();

    private Catalog.Home home;
    private Catalog.Home planned;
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

    private int left;
    private int contentW;
    private int cols;
    private int cardW;
    private int cardH;

    private static final class Hit {
        ModCard card;
        int x;
        int y;
        int row;
        int index;
    }

    private List<ModCard> recent = Collections.emptyList();
    private int focusRow = -1;
    private int focus = -1;
    private boolean reveal;
    private int focusTop;
    private int focusBottom;
    private boolean focusPlaced;

    private final List<Hit> hits = new ArrayList<Hit>();
    private int hitCount;

    @Override
    public int headerHeight() {
        return 58;
    }

    @Override
    public float scroll() {
        return scroll.value;
    }

    @Override
    public void init(int width, int height) {
        int row = Math.min(width - 16, 440);
        int x0 = (width - row) / 2;
        int sortW = 100;
        int filW = 70;
        int searchW = row - sortW - filW - 8;
        String text = search == null ? DiscoverState.query : search.getText();
        search = new TextFieldWidget(0, Ui.font(), x0 + 1, 33, searchW - 2, 18);
        search.setMaxLength(64);
        search.setText(text);
        search.setFocused(false);
        sort = add(new ButtonWidget(ID_SORT, x0 + searchW + 4, 32, sortW, 20, sortLabel()));
        filters = add(new ButtonWidget(ID_FILTERS, x0 + searchW + 8 + sortW, 32, filW, 20, filtersLabel()));
        screen.setTooltip(filters, Ui.tr("packs.discover.filters.tooltip"));
        clear = addList(new ButtonWidget(ID_CLEAR, 0, 0, 50, 20, Ui.tr("packs.discover.clear")));
        retry = addList(new ButtonWidget(ID_RETRY, 0, 0, 80, 20, Ui.tr("packs.action.retry")));
        seeAll.clear();
        for (int i = 0; i < MAX_SEE_ALL; i++) {
            ButtonWidget b = addList(new ButtonWidget(ID_SEE_ALL + i, 0, 0, 56, 20, Ui.tr("packs.discover.see_all")));
            b.visible = false;
            seeAll.add(b);
        }
        contentW = Math.min(width - 32, 640);
        left = (width - contentW) / 2 - 4;
        cols = Math.max(2, (contentW + GAP) / (MIN_CARD + GAP));
        cardW = Math.min(170, (contentW - (cols - 1) * GAP) / cols);
        contentW = cols * cardW + (cols - 1) * GAP;
        left = (width - contentW) / 2 - 4;
        cardH = Cards.height(cardW);
        OrnitheClient.whenReady(new Runnable() {
            @Override
            public void run() {
                start();
            }
        });
        scroll.value = (float) (DiscoverState.resultsMode() ? DiscoverState.resultsScroll : DiscoverState.homeScroll);
    }

    private String sortLabel() {
        return Ui.tr("packs.discover.sort") + ": " + Ui.tr("packs.sort." + DiscoverState.sort);
    }

    private String filtersLabel() {
        int n = DiscoverState.activeFilters();
        return n > 0 ? Ui.tr("packs.discover.filters.count", n) : Ui.tr("packs.discover.filters");
    }

    private void start() {
        PacksCore core = OrnitheClient.coreOrNull();
        if (core == null) return;
        recent = core.recents().cards(12);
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
            planned = null;
            return;
        }
        Catalog.Home source = home;
        if (source == null) {
            if (homeError != null && homeError.isOffline()) {
                Catalog.Home local = DiscoverSections.planHome(new Catalog.Home(), collectPlayerPacks(core), recent, categories, isEnthusiast(core));
                if (!local.sections.isEmpty()) {
                    planned = local;
                    homeOffline = true;
                    return;
                }
            }
            planned = null;
            return;
        }
        lastEnthusiast = isEnthusiast(core);
        planned = DiscoverSections.planHome(source, collectPlayerPacks(core), recent, categories, lastEnthusiast);
    }

    private static boolean isEnthusiast(PacksCore core) {
        if (core == null) return false;
        AuthService.State st = core.auth().state();
        if (st.phase != AuthService.Phase.SIGNED_IN) return false;
        AuthDtos.Me me = st.me;
        return me != null && me.isMember();
    }

    private List<ModCard> collectPlayerPacks(PacksCore core) {
        Minecraft mc = Minecraft.getInstance();
        ClientPlayNetworkHandler net = mc.getNetworkHandler();
        if (core == null || mc.world == null || net == null || !core.settings().showIconsOnOthers) {
            playerSig = "";
            return Collections.emptyList();
        }
        UUID self = mc.player == null ? null : mc.player.getUuid();
        final Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        final Map<String, PresenceDtos.Pack> refs = new HashMap<String, PresenceDtos.Pack>();
        for (PlayerInfo info : net.getOnlinePlayers()) {
            UUID id = info.getProfile() == null ? null : info.getProfile().getId();
            if (id == null || id.equals(self)) continue;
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
        Minecraft mc = Minecraft.getInstance();
        ClientPlayNetworkHandler net = mc.getNetworkHandler();
        if (core == null || mc.world == null || net == null || !core.settings().showIconsOnOthers) return "";
        UUID self = mc.player == null ? null : mc.player.getUuid();
        final Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        for (PlayerInfo info : net.getOnlinePlayers()) {
            UUID id = info.getProfile() == null ? null : info.getProfile().getId();
            if (id == null || id.equals(self)) continue;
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
                    Minecraft.getInstance().executeTask(new Runnable() {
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
        if (r != null && r.query.equals(q)) return;
        if (r != null) r.cancel();
        r = new ResultsModel(q);
        DiscoverState.results = r;
        r.start(core);
    }

    private void queryChanged() {
        PacksCore core = OrnitheClient.coreOrNull();
        DiscoverState.resultsScroll = 0;
        scroll.value = 0;
        sort.message = sortLabel();
        filters.message = filtersLabel();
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
        if (search != null) search.tick();
        if (searchPending && System.currentTimeMillis() - searchChangedAt >= DEBOUNCE_MS) {
            searchPending = false;
            commitSearch();
        }
        PacksCore core = OrnitheClient.coreOrNull();
        if (core != null && !DiscoverState.resultsMode() && home != null && ++playerTick % 20 == 0) {
            boolean ent = isEnthusiast(core);
            String sig = computePlayerSig(core);
            if (ent != lastEnthusiast || !sig.equals(playerSig)) rebuildHome(core);
        }
    }

    private void commitSearch() {
        String text = search.getText().trim();
        if (text.equals(DiscoverState.query.trim())) return;
        DiscoverState.query = text;
        if (text.isEmpty()) {
            DiscoverState.browsing = false;
            DiscoverState.fromSection = null;
        }
        queryChanged();
    }

    @Override
    public void drawList(int mouseX, int mouseY, float partialTicks) {
        hitCount = 0;
        for (ButtonWidget b : seeAll) b.visible = false;
        clear.visible = false;
        retry.visible = false;
        int top = screen.top();
        int bottom = screen.bottom();
        int y = top + 6 - (int) scroll.value;
        boolean inList = mouseY >= top && mouseY < bottom;
        PacksCore core = OrnitheClient.coreOrNull();
        int contentH;
        if (core == null && OrnitheClient.startError() != null) {
            Ui.centered(Ui.tr("packs.error.generic"), width / 2, top + 20, Ui.RED);
            retry.x = width / 2 - 40;
            retry.y = top + 36;
            retry.visible = true;
            contentH = 64;
        } else {
            focusPlaced = false;
            if (DiscoverState.resultsMode()) contentH = drawResults(y, top, bottom, mouseX, inList ? mouseY : -1);
            else contentH = drawHome(y, top, bottom, mouseX, inList ? mouseY : -1);
            if (reveal && focusPlaced) {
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
                retry.x = width / 2 - 40;
                retry.y = y + 24;
                retry.visible = true;
                return 50;
            }
            for (int s = 0; s < 3; s++) {
                GuiElement.fill(left, y + 6, left + 70, y + 13, Cards.PLACEHOLDER);
                y += 24;
                for (int c = 0; c < cols; c++) Cards.draw(null, left + c * (cardW + GAP), y, cardW, false);
                y += cardH + 12;
            }
            return y - y0;
        }
        if (homeOffline) {
            Ui.text(Ui.tr("packs.error.offline_saved"), left, y + 2, Ui.GREY);
            y += 14;
        }
        int row = 0;
        int btn = 0;
        for (int si = 0; si < shown.sections.size(); si++) {
            Catalog.Section section = shown.sections.get(si);
            Ui.text(Sections.name(section.id, section.title), left, y + 6, Sections.color(section.id));
            if (!Sections.isLocal(section.id) && btn < seeAll.size()) {
                ButtonWidget b = seeAll.get(btn);
                seeAllSection[btn] = si;
                b.x = left + contentW - b.getWidth();
                b.y = y;
                b.visible = y + 20 > top && y < bottom;
                btn++;
            }
            y += 24;
            y = drawRow(section.items, row++, y, top, bottom, mouseX, mouseY);
        }
        return y - y0;
    }

    private int drawRow(List<ModCard> items, int row, int y, int top, int bottom, int mouseX, int mouseY) {
        int n = Math.min(cols, items.size());
        for (int c = 0; c < n; c++) {
            ModCard card = items.get(c);
            int x = left + c * (cardW + GAP);
            boolean focused = focusRow == row && focus == c;
            if (focused) placeFocus(y);
            if (y + cardH > top && y < bottom) {
                boolean hover = mouseX >= x && mouseX < x + cardW && mouseY >= y && mouseY < y + cardH;
                Cards.draw(card, x, y, cardW, hover || focused);
                if (hover && Cards.titleCut(card, cardW)) screen.tip(card.title, mouseX, mouseY);
                addHit(card, x, y, row, c);
            } else if (y >= bottom && y < bottom + cardH * 2) {
                Tex.get().prefetch(card.thumb);
            }
        }
        return y + cardH + 12;
    }

    private void placeFocus(int y) {
        focusPlaced = true;
        focusTop = y;
        focusBottom = y + cardH;
    }

    private int drawResults(int y0, int top, int bottom, int mouseX, int mouseY) {
        int y = y0;
        ResultsModel r = DiscoverState.results;
        String head;
        if (r == null || !r.firstPage) {
            head = Ui.tr("packs.discover.loading");
        } else if (r.total == 1) {
            head = Ui.tr("packs.discover.count.one");
        } else {
            head = Ui.tr("packs.discover.count", Ui.count(r.total));
        }
        if (DiscoverState.fromSection != null && DiscoverState.query.isEmpty()) {
            head = Sections.name(DiscoverState.fromSection, DiscoverState.fromTitle) + Ui.tr("packs.separator") + head;
        }
        Ui.text(Ui.trim(head, contentW - 60), left, y + 6, Ui.WHITE);
        clear.x = left + contentW - clear.getWidth();
        clear.y = y;
        clear.visible = y + 20 > top;
        y += 26;
        if (r == null || (!r.firstPage && r.error == null)) {
            for (int i = 0; i < cols * 2; i++) {
                Cards.draw(null, left + (i % cols) * (cardW + GAP), y + (i / cols) * (cardH + GAP), cardW, false);
            }
            return y - y0 + 2 * (cardH + GAP);
        }
        if (r.error != null && r.items.isEmpty()) {
            Ui.centered(problem(r.error), width / 2, y + 10, Ui.RED);
            retry.x = width / 2 - 40;
            retry.y = y + 24;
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
            int x = left + (i % cols) * (cardW + GAP);
            int cy = y + (i / cols) * (cardH + GAP);
            ModCard card = r.items.get(i);
            boolean focused = focusRow < 0 && focus == i;
            if (focused) placeFocus(cy);
            if (cy + cardH > top && cy < bottom) {
                boolean hover = mouseX >= x && mouseX < x + cardW && mouseY >= cy && mouseY < cy + cardH;
                Cards.draw(card, x, cy, cardW, hover || focused);
                if (hover && Cards.titleCut(card, cardW)) screen.tip(card.title, mouseX, mouseY);
                addHit(card, x, cy, -1, i);
            } else if (cy >= bottom && cy < bottom + (cardH + GAP) * 2) {
                Tex.get().prefetch(card.thumb);
            }
        }
        y += rows * (cardH + GAP);
        PacksCore core = OrnitheClient.coreOrNull();
        if (core != null && r.hasMore() && y - bottom < cardH * 2) r.loadMore(core);
        if (r.loadingMore) {
            Ui.centered(Ui.tr("packs.discover.loading"), width / 2, y + 4, Ui.GREY);
            y += 20;
        } else if (r.moreError != null) {
            retry.x = width / 2 - 40;
            retry.y = y;
            retry.visible = true;
            y += 24;
        }
        return y - y0;
    }

    private void addHit(ModCard card, int x, int y, int row, int index) {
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

    @Override
    public void drawListOverlay(int mouseX, int mouseY) {
        scroll.draw(left + contentW + 8, screen.top(), screen.bottom());
    }

    @Override
    public void drawHeader(int mouseX, int mouseY) {
        search.render();
        if (search.getText().isEmpty() && !search.isFocused()) {
            Ui.font().drawWithShadow(Ui.tr("packs.discover.search_hint"), search.x + 4, search.y + 5, 0x808080);
        }
    }

    @Override
    public void action(ButtonWidget b) {
        PacksCore core = OrnitheClient.coreOrNull();
        if (b.id == ID_SORT) {
            int i = DiscoverState.SORTS.indexOf(DiscoverState.sort);
            DiscoverState.sort = DiscoverState.SORTS.get((i + 1) % DiscoverState.SORTS.size());
            DiscoverState.browsing = true;
            queryChanged();
        } else if (b.id == ID_FILTERS) {
            Minecraft.getInstance().openScreen(new FiltersScreen(screen, new Runnable() {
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
                OrnitheClient.startNow();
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
                if (!Sections.isLocal(s.id)) {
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
        if (button == 0 && scroll.press(mouseX, mouseY, left + contentW + 8, screen.top(), screen.bottom())) return;
    }

    @Override
    public void listClicked(int mouseX, int mouseY, int button) {
        if (button != 0 || scroll.dragging()) return;
        clearFocus();
        for (int i = 0; i < hitCount; i++) {
            Hit h = hits.get(i);
            if (mouseX >= h.x && mouseX < h.x + cardW && mouseY >= h.y && mouseY < h.y + cardH) {
                Ui.click();
                open(h.card);
                return;
            }
        }
    }

    private void open(ModCard card) {
        Minecraft.getInstance().openScreen(new PackScreen(screen, card));
    }

    @Override
    public void mouseDragged(int mouseX, int mouseY) {
        scroll.drag(mouseY, screen.top(), screen.bottom());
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
        if (code == Keyboard.KEY_F && Screen.isControlDown()) {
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
                search.setFocused(false);
                focusFirstVisible();
                return true;
            }
            if (search.keyPressed(c, code)) {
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

    public boolean homeLoaded() {
        return planned != null && !planned.sections.isEmpty();
    }

    public ModCard firstCard() {
        if (hitCount > 0) return hits.get(0).card;
        if (planned != null) {
            for (Catalog.Section s : planned.sections) {
                if (s.items != null && !s.items.isEmpty()) return s.items.get(0);
            }
        }
        return null;
    }

    public int sectionCount() {
        return planned == null ? 0 : planned.sections.size();
    }

    @Override
    public void removed() {
        if (homeLoad != null) homeLoad.cancel();
        homeLoad = null;
        for (Cancellable c : categoryLoads.values()) c.cancel();
        categoryLoads.clear();
    }
}
