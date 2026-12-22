package gg.texturepacks.mod.gui.discover;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.cache.JsonCache;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.gui.Colors;
import gg.texturepacks.mod.gui.Theme;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import gg.texturepacks.mod.gui.tex.CardArt;
import gg.texturepacks.mod.gui.tex.Textures;
import gg.texturepacks.mod.social.Badges;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The virtualized, smooth-scrolling Discover canvas, styled like a vanilla menu list:
 * <ul>
 *   <li>Sections stacked in one centred content column: an UPPERCASE title with a gray "See all"
 *       link on the right, then the cards;</li>
 *   <li>One card size everywhere: 3, 4 or 5 cards across the column, each a full 16:9 picture
 *       over a 26 px info strip;</li>
 *   <li>Downloads is one still row of cards, with "See all" for the rest;</li>
 *   <li>The first eligible section (Trending) is one row of cards with "#1" "#2" "#3" rank tags;
 *       every other section is a one-row carousel whose arrows sit outside the column;</li>
 *   <li>Cards are square and borderless: the picture on top, a dark info strip below (icon, title,
 *       author, downloads), flat corner tags, and a 1 px white frame on hover or focus;</li>
 *   <li>Search and "See all" results show the same cards in a grid with infinite scroll;</li>
 *   <li>Silent 140 ms hover-prefetch of pack details so clicking opens the pack page instantly.</li>
 * </ul>
 */
public final class BrowsePanel extends PacksWidget {
    /** What the panel asks of its screen. */
    public interface Host {
        void openPack(ModCard card);

        void seeAll(Catalog.Section section);

        /** Never called (the quick-filter row is gone; filters live in the Filters screen). Kept as a no-op default. */
        default void quickFilter(String kind, String value) {
        }

        void clearAll();

        void retry();

        void retryMore();

        void openInBrowser();
    }

    public enum Mode { HOME, RESULTS, ROW }

    private static final int GAP = 6;
    private static final int ROW_GAP = 8;
    private static final int SECTION_GAP = 10;
    /** Section title row and the space under it before the cards. */
    private static final int TITLE_H = 14;
    private static final int TITLE_GAP = 4;
    /** Card info strip under the picture: a 16 px icon, the title and the author line, 4 px padding. */
    private static final int STRIP_H = 26;
    private static final int ICON = 16;
    private static final int PAD = 4;
    /** The download arrow ({@link Theme#downloadIcon}) and the gap between it and the count. */
    private static final int DL_ICON_W = Theme.DOWNLOAD_ICON_W;
    private static final int DL_GAP = 2;
    /** Content column: at most this wide, with side margins of at least {@link #MIN_MARGIN}. */
    private static final int MAX_COLUMN_W = 820;
    private static final int MIN_MARGIN = 26;
    /** Carousel arrows, drawn in the margins outside the column. */
    private static final int ARROW_W = 14;
    private static final int ARROW_H = 22;
    private static final int ARROW_LEFT_OFFSET = 20;
    private static final int ARROW_RIGHT_OFFSET = 6;
    /** Corner tags on pictures; the icon tags (Enthusiast, liked) are the tallest at 12 px. */
    private static final int TAG_INSET = 3;
    private static final int ICON_TAG = 12;
    /** Where the icon area of a card without a picture starts: below the tag row. */
    private static final int TAG_ROW_BOTTOM = TAG_INSET + ICON_TAG + 2;
    /** Mode.ROW: as many cards of at least this width as fit, up to the cap. */
    private static final int ROW_MIN_CARD_W = 132;
    private static final int ROW_MAX_COLUMNS = 5;
    private static final int SCROLL_STEP = 44;
    /** The scrollbar sits this far from the right edge and this far inside the panel's top and bottom. */
    private static final int SCROLLBAR_RIGHT = 10;
    private static final int SCROLLBAR_INSET = 4;
    private static final long HOVER_PREFETCH_MS = 140L;
    private static final String[] RANKS = {"#1", "#2", "#3"};
    private static final String ACTIVE_TAG = "ACTIVE";

    private static final int T_TITLE = 0;
    private static final int T_TEXT = 1;
    private static final int T_BUTTON = 2;
    private static final int T_CARD = 3;
    private static final int T_SKELETON = 4;
    private static final int T_CAROUSEL = 5;

    private static final int A_SEE_ALL = 1;
    private static final int A_CLEAR = 2;
    private static final int A_RETRY = 3;
    private static final int A_BROWSER = 4;
    private static final int A_RETRY_MORE = 5;

    /** Pre-formatted card view data (built once per layout, never allocated per frame). */
    private static final class CardSlot {
        ModCard card;
        int w;
        int h;
        int thumbH;
        /** "#1".."#3" on the first Trending cards, else null. */
        String rank;
        String resBadge;
        String author;
        FormattedCharSequence titleSeq;
        FormattedCharSequence authorSeq;
        /** Compact download count ("5.1K"), or null when the pack has none. */
        FormattedCharSequence countSeq;
        int countW;
        /** Title or author was cut: the tooltip shows them whole. */
        boolean trimmed;
        /** Tooltip lines, built on first need and reused. */
        List<FormattedCharSequence> tip;
    }

    /** Horizontal carousel strip holding up to 16 cards with smooth easing scroll. */
    private static final class Carousel {
        String id;
        final List<CardSlot> cards = new ArrayList<CardSlot>();
        int cardW;
        int imgH;
        int gap;
        double scroll;
        double targetScroll;
        double maxScroll;
    }

    /** One laid-out element in content coordinates. */
    private static final class Item {
        int type;
        int x;
        int y;
        int w;
        int h;
        int color;
        boolean centered;
        /** T_BUTTON drawn as a text link (See all, Clear) instead of a vanilla button. */
        boolean link;
        int action;
        Component text;
        /** Pre-formatted text: titles and links draw {@link #label}, text lines and buttons {@link #seq}. */
        String label;
        int labelW;
        FormattedCharSequence seq;
        /** Gray text right after a title (the results count), or null. */
        String caption;
        Catalog.Section section;
        CardSlot slot;
        Carousel carousel;

        boolean focusable() {
            return type == T_CARD || type == T_BUTTON || type == T_CAROUSEL;
        }

        String key() {
            if (type == T_CARD) return "card:" + slot.card.slug;
            if (type == T_CAROUSEL) return "carousel:" + carousel.id;
            if (type == T_BUTTON) return "button:" + action + ":" + (section == null ? "" : section.id);
            return null;
        }
    }

    private final Font font;
    private final Host host;
    private Mode mode;
    private final List<Item> items = new ArrayList<Item>();
    private final Map<String, Double> rememberedCarouselScroll = new HashMap<String, Double>();
    private final Set<String> prefetchedSlugs = new HashSet<String>();

    private Catalog.Home home;
    private ApiException homeError;
    private boolean offline;
    private ResultsModel results;
    private List<ModCard> rowCards = Collections.emptyList();
    private boolean ready;

    private int columns = 4;
    private int cardW = ROW_MIN_CARD_W;
    /** Picture height: exactly 16:9 of the card width. */
    private int imgH;
    private int cardH;
    private int gridX;
    private int gridW;
    private int contentH;
    /** Tallest laid-out item, so the visible-range search never skips one that still shows. */
    private int maxItemH;

    private double scroll;
    private double targetScroll;
    private int focus = -1;
    private int carouselFocusIdx;
    private boolean draggingBar;
    private double grabOffset;
    private Runnable onScroll = () -> {
    };

    private long lastFrameNanos;
    private String hoveredSlug;
    private long hoveredSinceMs;

    public BrowsePanel(Font font, Mode mode, Host host) {
        super(0, 0, 100, 100, Component.translatable("packs.discover.narration.list"));
        this.font = font;
        this.mode = mode;
        this.host = host;
    }

    // ------------------------------------------------------------------ data

    public void showLoading() {
        ready = false;
        rebuild();
    }

    public void showHome(Catalog.Home home, ApiException error, boolean offline) {
        this.home = home;
        this.homeError = error;
        this.offline = offline;
        this.ready = true;
        rebuild();
    }

    public void showResults(ResultsModel results) {
        this.results = results;
        this.ready = true;
        rebuild();
    }

    public void showRow(List<ModCard> cards) {
        this.rowCards = cards == null ? Collections.<ModCard>emptyList() : cards;
        this.ready = true;
        rebuild();
    }

    public void setMode(Mode newMode) {
        if (newMode == mode) return;
        mode = newMode;
        focus = -1;
        carouselFocusIdx = 0;
        scroll = 0;
        targetScroll = 0;
        rebuild();
    }

    // ------------------------------------------------------------------ test hooks

    public int[] firstCardPictureForTest() {
        int s = (int) Math.round(scroll);
        for (Item it : items) {
            if (it.type == T_CARD) return new int[]{getX() + it.x, getY() + it.y - s, it.w, it.slot.thumbH};
            if (it.type == T_CAROUSEL && !it.carousel.cards.isEmpty()) {
                CardSlot cs = it.carousel.cards.get(0);
                int cx = it.x - (int) Math.round(it.carousel.scroll);
                return new int[]{getX() + cx, getY() + it.y - s, cs.w, cs.thumbH};
            }
        }
        return null;
    }

    public int[] firstItemForTest(boolean card) {
        int s = (int) Math.round(scroll);
        for (Item it : items) {
            if (card) {
                if (it.type == T_CARD) return new int[]{getX() + it.x, getY() + it.y - s, it.w, it.h};
                if (it.type == T_CAROUSEL && !it.carousel.cards.isEmpty()) {
                    CardSlot cs = it.carousel.cards.get(0);
                    int cx = it.x - (int) Math.round(it.carousel.scroll);
                    return new int[]{getX() + cx, getY() + it.y - s, cs.w, cs.h};
                }
            } else if (it.type == T_BUTTON && it.section != null) {
                return new int[]{getX() + it.x, getY() + it.y - s, it.w, it.h};
            }
        }
        return null;
    }

    @Override
    public List<TestTarget> clickTargetsForTest() {
        List<TestTarget> out = new ArrayList<TestTarget>();
        int s = (int) Math.round(scroll);
        for (Item it : items) {
            if (it.type == T_CARD) {
                addVisible(out, "card " + it.slot.card.title, getX() + it.x, getY() + it.y - s, it.w, it.h,
                        getY(), getY() + height, "pack:" + it.slot.card.slug);
            } else if (it.type == T_CAROUSEL) {
                Carousel c = it.carousel;
                for (int i = 0; i < c.cards.size(); i++) {
                    CardSlot cs = c.cards.get(i);
                    int cx = it.x + i * (c.cardW + c.gap) - (int) Math.round(c.scroll);
                    if (cx + cs.w <= it.x || cx >= it.x + it.w) continue;
                    addVisible(out, "card " + cs.card.title, getX() + cx, getY() + it.y - s, cs.w, cs.h,
                            getY(), getY() + height, "pack:" + cs.card.slug);
                }
            } else if (it.type == T_BUTTON) {
                addVisible(out, it.text.getString(), getX() + it.x, getY() + it.y - s, it.w, it.h,
                        getY(), getY() + height, expectOf(it));
            }
        }
        if (mode != Mode.ROW && contentH > height) {
            out.add(scrollBarTarget("scroll bar", scrollbarX(), barY(), barH(), Ui.SCROLLBAR_W));
        }
        return out;
    }

    @Override
    public TestTarget focusedTargetForTest() {
        if (focus < 0 || focus >= items.size() || !items.get(focus).focusable()) return null;
        Item it = items.get(focus);
        int s = (int) Math.round(scroll);
        if (it.type == T_CARD) {
            return new TestTarget("card " + it.slot.card.title, getX() + it.x, getY() + it.y - s, it.w, it.h,
                    "pack:" + it.slot.card.slug);
        }
        if (it.type == T_CAROUSEL && !it.carousel.cards.isEmpty()) {
            int idx = Math.max(0, Math.min(it.carousel.cards.size() - 1, carouselFocusIdx));
            CardSlot cs = it.carousel.cards.get(idx);
            int cx = it.x + idx * (it.carousel.cardW + it.carousel.gap) - (int) Math.round(it.carousel.scroll);
            return new TestTarget("card " + cs.card.title, getX() + cx, getY() + it.y - s, cs.w, cs.h,
                    "pack:" + cs.card.slug);
        }
        if (it.type == T_BUTTON) {
            return new TestTarget(it.text.getString(), getX() + it.x, getY() + it.y - s, it.w, it.h, expectOf(it));
        }
        return null;
    }

    private static String expectOf(Item it) {
        if (it.type == T_CARD) return "pack:" + it.slot.card.slug;
        switch (it.action) {
            case A_SEE_ALL:
                return "results";
            case A_CLEAR:
                return "clear";
            case A_RETRY:
            case A_RETRY_MORE:
                return "request";
            case A_BROWSER:
                return "link:texturepacks.gg";
            default:
                return null;
        }
    }

    @Override
    public String stateForTest() {
        return mode + " scroll " + Math.round(scroll) + " items " + items.size();
    }

    public void setOnScroll(Runnable onScroll) {
        this.onScroll = onScroll;
    }

    public double scroll() {
        return targetScroll;
    }

    public void setScroll(double value) {
        double clamped = Math.max(0, Math.min(maxScroll(), value));
        scroll = clamped;
        targetScroll = clamped;
    }

    public void scrollToEnd() {
        setScroll(maxScroll());
        onScroll.run();
    }

    public int gridLeft() {
        return getX() + gridX;
    }

    public int gridWidth() {
        return gridW;
    }

    public int columns() {
        return columns;
    }

    public int rowHeight() {
        return cardH;
    }

    public boolean nearEnd() {
        return contentH - (targetScroll + height) < Math.max(height, 220);
    }

    private int maxScroll() {
        return Math.max(0, contentH - height);
    }

    // ------------------------------------------------------------------ layout

    @Override
    public void setWidth(int width) {
        if (width != this.width) {
            super.setWidth(width);
            rebuild();
        }
    }

    @Override
    public void setHeight(int height) {
        super.setHeight(height);
        setScroll(targetScroll);
    }

    public void rebuild() {
        for (Item it : items) {
            if (it.type == T_CAROUSEL && it.carousel != null) {
                rememberedCarouselScroll.put(it.carousel.id, it.carousel.targetScroll);
            }
        }
        String focusedKey = focus >= 0 && focus < items.size() ? items.get(focus).key() : null;
        items.clear();
        computeGrid();
        int y = mode == Mode.ROW ? 0 : 8;
        if (mode == Mode.ROW) {
            y = layoutRow(y);
        } else if (!ready) {
            y = layoutSkeleton(y, 2);
        } else if (mode == Mode.HOME) {
            y = layoutHome(y);
        } else {
            y = layoutResults(y);
        }
        contentH = y + (mode == Mode.ROW ? 0 : 8);
        maxItemH = 0;
        for (Item it : items) maxItemH = Math.max(maxItemH, it.h);
        setScroll(targetScroll);
        focus = -1;
        if (focusedKey != null) {
            for (int i = 0; i < items.size(); i++) {
                if (focusedKey.equals(items.get(i).key())) {
                    focus = i;
                    break;
                }
            }
        }
    }

    /**
     * The content column: {@code min(820, width - 2 * max(26, width / 14))} wide and centred, with
     * 3 cards per row below 620 px, 4 below 820 px, else 5. The column is snapped to a whole number
     * of cards so every row ends flush with the "See all" links.
     */
    private void computeGrid() {
        if (mode == Mode.ROW) {
            columns = Math.max(1, Math.min(ROW_MAX_COLUMNS, (width + GAP) / (ROW_MIN_CARD_W + GAP)));
            cardW = Math.max(1, (width - GAP * (columns - 1)) / columns);
            gridX = 0;
            gridW = width;
        } else {
            int margin = Math.max(MIN_MARGIN, width / 14);
            int column = Math.max(120, Math.min(MAX_COLUMN_W, width - 2 * margin));
            columns = column < 620 ? 3 : column < 820 ? 4 : 5;
            cardW = Math.max(1, (column - GAP * (columns - 1)) / columns);
            gridW = columns * cardW + (columns - 1) * GAP;
            gridX = (width - gridW) / 2;
        }
        imgH = cardW * 9 / 16;
        cardH = imgH + STRIP_H;
    }

    private int layoutHome(int y) {
        if (offline) y = addText(Component.translatable("packs.error.offline_saved"), Theme.TEXT_SECONDARY, y, false);
        if (home == null) {
            if (homeError != null) return layoutError(homeError, y);
            return layoutSkeleton(y, 2);
        }
        if (home.sections.isEmpty()) {
            return addText(Component.translatable("packs.discover.empty"), Theme.TEXT_SECONDARY, y + 20, true);
        }

        // Trending (the ranked row) sits at the top, after Downloads and (in multiplayer) Players
        // Here; Recently viewed goes right below it instead of pushing it down.
        List<Catalog.Section> ordered = new ArrayList<Catalog.Section>(home.sections.size());
        Catalog.Section recentSec = null;
        for (Catalog.Section s : home.sections) {
            if (Sections.RECENT.equals(s.id)) recentSec = s;
            else ordered.add(s);
        }
        if (recentSec != null) {
            int local = 0;
            while (local < ordered.size() && Sections.isLocal(ordered.get(local).id)) local++;
            ordered.add(Math.min(ordered.size(), local + 1), recentSec);
        }

        boolean rankedUsed = false;
        for (Catalog.Section section : ordered) {
            if (section.items == null || section.items.isEmpty()) continue;
            boolean ranked = !rankedUsed && section.items.size() >= 3 && !Sections.isLocal(section.id);
            if (ranked) rankedUsed = true;

            y = addSectionHeader(section, y);
            if (ranked || Sections.DOWNLOADS.equals(section.id)) y = layoutStillRow(section.items, y, ranked);
            else y = layoutCarouselRow(section, y);
            y += SECTION_GAP;
        }
        return y;
    }

    /**
     * UPPERCASE section title on the left, "See all" link on the right: server sections, and the
     * downloads when there are more than the row shows.
     */
    private int addSectionHeader(Catalog.Section section, int y) {
        boolean more = Sections.DOWNLOADS.equals(section.id) ? section.items.size() > columns : !Sections.isLocal(section.id);
        Item link = !more ? null
                : linkButton(Component.translatable("packs.discover.see_all"), A_SEE_ALL, y);
        int room = gridW - (link == null ? 0 : link.w + 8);
        Item title = new Item();
        title.type = T_TITLE;
        title.label = Ui.trim(font, upper(Sections.name(section).getString()), Math.max(20, room));
        title.labelW = font.width(title.label);
        title.color = Sections.color(section);
        title.x = gridX;
        title.y = y;
        title.w = room;
        title.h = TITLE_H;
        items.add(title);
        if (link != null) {
            link.section = section;
            items.add(link);
        }
        return y + TITLE_H + TITLE_GAP;
    }

    /** The first cards of a section in one row that does not scroll; Trending gets rank tags on the first three. */
    private int layoutStillRow(List<ModCard> list, int y, boolean ranked) {
        int n = Math.min(columns, list.size());
        for (int i = 0; i < n; i++) {
            Item c = new Item();
            c.type = T_CARD;
            c.x = gridX + i * (cardW + GAP);
            c.y = y;
            c.w = cardW;
            c.h = cardH;
            c.slot = buildCardSlot(list.get(i), cardW, imgH, ranked && i < RANKS.length ? RANKS[i] : null);
            items.add(c);
        }
        return y + cardH;
    }

    private int layoutCarouselRow(Catalog.Section section, int y) {
        Carousel car = new Carousel();
        car.id = section.id != null ? section.id : "row";
        car.cardW = cardW;
        car.imgH = imgH;
        car.gap = GAP;
        int count = Math.min(16, section.items.size());
        for (int i = 0; i < count; i++) {
            car.cards.add(buildCardSlot(section.items.get(i), cardW, imgH, null));
        }
        int totalW = count * cardW + Math.max(0, count - 1) * GAP;
        car.maxScroll = Math.max(0, totalW - gridW);
        Double saved = rememberedCarouselScroll.get(car.id);
        if (saved != null) {
            double clamped = Math.max(0, Math.min(car.maxScroll, saved));
            car.scroll = clamped;
            car.targetScroll = clamped;
        }
        Item it = new Item();
        it.type = T_CAROUSEL;
        it.carousel = car;
        it.section = section;
        it.x = gridX;
        it.y = y;
        it.w = gridW;
        it.h = cardH;
        items.add(it);
        return y + cardH;
    }

    private int layoutResults(int y) {
        ResultsModel r = results;
        if (r == null) return layoutSkeleton(y, 2);
        String title;
        Item head = new Item();
        head.type = T_TITLE;
        if (DiscoverState.fromSection != null) {
            title = Sections.name(DiscoverState.fromSection, DiscoverState.fromTitle).getString();
            head.color = Sections.color(DiscoverState.fromSection);
        } else {
            String q = DiscoverState.query.trim();
            title = q.isEmpty() ? "Filtered packs" : "Search \"" + q + "\"";
            head.color = Theme.TEXT_PRIMARY;
        }
        head.caption = r.firstPage
                ? Component.translatable(r.total == 1 ? "packs.discover.count.one" : "packs.discover.count", Ui.number(r.total)).getString()
                : null;
        Item clear = linkButton(Component.translatable("packs.discover.clear"), A_CLEAR, y);
        int captionRoom = head.caption == null ? 0 : font.width(head.caption) + 6;
        int room = gridW - clear.w - 8;
        head.label = Ui.trim(font, upper(title), Math.max(20, room - captionRoom));
        head.labelW = font.width(head.label);
        if (head.caption != null && head.labelW + captionRoom > room) head.caption = null;
        head.x = gridX;
        head.y = y;
        head.w = room;
        head.h = TITLE_H;
        items.add(head);
        items.add(clear);
        y += TITLE_H + TITLE_GAP;
        if (r.offline) y = addText(Component.translatable("packs.error.offline_saved"), Theme.TEXT_SECONDARY, y, false);
        if (!r.firstPage) {
            if (r.error != null) return layoutError(r.error, y);
            return skeletonRows(y, 2);
        }
        if (r.items.isEmpty()) {
            y = addText(Component.translatable("packs.discover.no_results"), Theme.TEXT_SECONDARY, y + 20, true) + 8;
            items.add(button(Component.translatable("packs.filters.reset"), A_CLEAR, y));
            return y + 36;
        }
        int row = 0;
        for (int i = 0; i < r.items.size(); i++) {
            int col = i % columns;
            row = i / columns;
            Item c = new Item();
            c.type = T_CARD;
            c.x = gridX + col * (cardW + GAP);
            c.y = y + row * (cardH + ROW_GAP);
            c.w = cardW;
            c.h = cardH;
            c.slot = buildCardSlot(r.items.get(i), cardW, imgH, null);
            items.add(c);
        }
        y += (row + 1) * (cardH + ROW_GAP) - ROW_GAP;
        if (r.loadingMore) {
            y = skeletonRow(y + ROW_GAP);
        } else if (r.moreError != null && r.hasMore()) {
            y = layoutError(r.moreError, y, A_RETRY_MORE);
        }
        return y + 4;
    }

    private int layoutRow(int y) {
        int n = Math.min(columns, rowCards.size());
        int span = width + GAP;
        for (int i = 0; i < n; i++) {
            int cx = i * span / columns;
            int cw = (i + 1) * span / columns - GAP - cx;
            Item c = new Item();
            c.type = T_CARD;
            c.x = cx;
            c.y = y;
            c.w = cw;
            c.h = cardH;
            c.slot = buildCardSlot(rowCards.get(i), cw, imgH, null);
            items.add(c);
        }
        return y + cardH;
    }

    /** Loading home: rows of flat placeholder cards, each under an empty title row. */
    private int layoutSkeleton(int y, int rows) {
        for (int r = 0; r < rows; r++) {
            y += TITLE_H + TITLE_GAP;
            y = skeletonRow(y) + SECTION_GAP;
        }
        return y;
    }

    /** Loading results: rows of flat placeholder cards in the grid. */
    private int skeletonRows(int y, int rows) {
        for (int r = 0; r < rows; r++) {
            y = skeletonRow(y) + ROW_GAP;
        }
        return y;
    }

    private int skeletonRow(int y) {
        for (int i = 0; i < columns; i++) {
            Item s = new Item();
            s.type = T_SKELETON;
            s.x = gridX + i * (cardW + GAP);
            s.y = y;
            s.w = cardW;
            s.h = cardH;
            items.add(s);
        }
        return y + cardH;
    }

    private int layoutError(ApiException error, int y) {
        return layoutError(error, y, A_RETRY);
    }

    private int layoutError(ApiException error, int y, int retryAction) {
        y += 18;
        Component message;
        int action;
        if (error.isCloudflare()) {
            message = Component.translatable("packs.error.cloudflare");
            action = A_BROWSER;
        } else if (error.isOffline()) {
            message = Component.translatable("packs.error.offline");
            action = retryAction;
        } else if (error.isRateLimited()) {
            message = Component.translatable("packs.error.rate_limited");
            action = retryAction;
        } else {
            message = Component.translatable("packs.error.generic");
            action = retryAction;
        }
        y = addText(message, Theme.RED, y, true) + 8;
        items.add(button(Component.translatable(action == A_BROWSER ? "packs.action.open_browser" : "packs.action.retry"), action, y));
        return y + 20 + 18;
    }

    private int addText(Component text, int color, int y, boolean centered) {
        Item t = new Item();
        t.type = T_TEXT;
        t.text = text;
        t.seq = text.getVisualOrderText();
        t.color = color;
        t.centered = centered;
        t.x = centered ? width / 2 : gridX;
        t.y = y;
        t.w = gridW;
        t.h = 10;
        items.add(t);
        return y + 14;
    }

    /** A centred vanilla button (Retry, Open in browser, Reset). */
    private Item button(Component label, int action, int y) {
        Item b = new Item();
        b.type = T_BUTTON;
        b.action = action;
        b.text = label;
        b.seq = label.getVisualOrderText();
        b.w = Math.max(96, font.width(label) + 24);
        b.h = 20;
        b.x = (width - b.w) / 2;
        b.y = y;
        return b;
    }

    /** A gray text link on a title row, its text ending flush with the right of the column. */
    private Item linkButton(Component label, int action, int y) {
        Item b = new Item();
        b.type = T_BUTTON;
        b.link = true;
        b.action = action;
        b.text = label;
        b.label = label.getString();
        b.labelW = font.width(b.label);
        b.w = b.labelW + 8;
        b.h = TITLE_H;
        b.x = gridX + gridW - b.labelW - 4;
        b.y = y;
        return b;
    }

    /**
     * Pre-formats one card: title and author trimmed to the strip, and the download count (arrow
     * plus compact number) right-aligned on the author line, the author cut so they never touch.
     */
    private CardSlot buildCardSlot(ModCard card, int w, int thumbH, String rank) {
        CardSlot s = new CardSlot();
        s.card = card;
        s.w = w;
        s.h = thumbH + STRIP_H;
        s.thumbH = thumbH;
        s.rank = rank;
        s.resBadge = card.res > 0 ? card.res + "x" : "";
        String count = card.downloads > 0 ? Theme.compactNumber(card.downloads) : "";
        s.countW = count.isEmpty() ? 0 : font.width(count);
        s.countSeq = count.isEmpty() ? null : visual(count);
        int textX = PAD + ICON + PAD;
        int titleRoom = Math.max(20, w - textX - PAD);
        int downloadsW = s.countSeq == null ? 0 : DL_ICON_W + DL_GAP + s.countW + 6;
        int authorRoom = Math.max(0, titleRoom - downloadsW);
        String title = Ui.trim(font, card.title, titleRoom);
        String authorName = card.authorName();
        s.author = authorRoom < font.width(Ui.ELLIPSIS) ? "" : Ui.trim(font, authorName, authorRoom);
        s.trimmed = !title.equals(card.title) || !s.author.equals(authorName);
        s.titleSeq = visual(title);
        s.authorSeq = visual(s.author);
        return s;
    }

    private static String upper(String text) {
        return text == null ? "" : text.toUpperCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        long nowNanos = System.nanoTime();
        float dt = lastFrameNanos == 0 ? 0.016f : Math.min(0.1f, (nowNanos - lastFrameNanos) / 1e9f);
        lastFrameNanos = nowNanos;

        // Smooth exponential vertical scroll damping
        if (Math.abs(targetScroll - scroll) > 0.25) {
            scroll += (targetScroll - scroll) * Theme.damp(18f, dt);
        } else {
            scroll = targetScroll;
        }

        int x0 = getX();
        int y0 = getY();
        int top = (int) Math.round(scroll);
        long now = System.currentTimeMillis();
        boolean inBounds = isMouseOver(mouseX, mouseY) && !overScrollbar(mouseX, mouseY);
        // Mouse in content coordinates (far away when it is not over the panel)
        double cmx = inBounds ? mouseX - x0 : -1e9;
        double cmy = inBounds ? mouseY - y0 + top : -1e9;
        int hover = inBounds ? itemAt(cmx, cmy) : -1;

        CardSlot hoveredSlot = null;
        int hoveredSlotX = 0;
        int hoveredSlotY = 0;

        g.scissor(x0, y0, x0 + width, y0 + height);
        int first = firstVisible(top);
        for (int i = first; i < items.size(); i++) {
            Item it = items.get(i);
            if (it.y >= top + height) break;
            int sx = x0 + it.x;
            int sy = y0 + it.y - top;
            boolean focused = isFocused() && i == focus;
            boolean hot = i == hover || focused;
            switch (it.type) {
                case T_TITLE:
                    g.text(it.label, sx, sy + 3, it.color, true);
                    if (it.caption != null) g.text(it.caption, sx + it.labelW + 6, sy + 3, Theme.TEXT_SECONDARY, true);
                    break;
                case T_TEXT:
                    if (it.centered) g.centeredText(it.seq, sx, sy, it.color);
                    else g.text(it.seq, sx, sy, it.color, true);
                    break;
                case T_BUTTON:
                    if (it.link) drawLink(g, it, sx, sy, hot);
                    else drawButton(g, it, sx, sy, hot);
                    break;
                case T_SKELETON:
                    g.fill(sx, sy, sx + it.w, sy + it.h, Theme.PLACEHOLDER);
                    break;
                case T_CARD:
                    drawCard(g, it.slot, sx, sy, hot, now);
                    if (i == hover) {
                        hoveredSlot = it.slot;
                        hoveredSlotX = sx;
                        hoveredSlotY = sy;
                    }
                    break;
                case T_CAROUSEL: {
                    int hit = drawCarousel(g, it, sx, sy, cmx, cmy, focused, now, dt);
                    if (hit >= 0) {
                        hoveredSlot = it.carousel.cards.get(hit);
                        hoveredSlotX = sx + hit * (it.carousel.cardW + it.carousel.gap) - (int) Math.round(it.carousel.scroll);
                        hoveredSlotY = sy;
                    }
                    break;
                }
                default:
                    break;
            }
        }
        g.endScissor();

        // Prefetch images for the next screenful below viewport
        for (int i = first; i < items.size(); i++) {
            Item it = items.get(i);
            if (it.y >= top + 2 * height) break;
            if (it.y < top + height) continue;
            if (it.type == T_CARD) {
                Textures.get().prefetch(it.slot.card.thumb, true);
                Textures.get().prefetch(it.slot.card.icon, false);
            } else if (it.type == T_CAROUSEL) {
                int lim = Math.min(columns + 1, it.carousel.cards.size());
                for (int c = 0; c < lim; c++) {
                    ModCard mc = it.carousel.cards.get(c).card;
                    Textures.get().prefetch(mc.thumb, true);
                    Textures.get().prefetch(mc.icon, false);
                }
            }
        }

        // Silent hover-prefetch of pack detail JSON after 140 ms dwell so click feels instant
        updateHoverPrefetch(hoveredSlot == null ? null : hoveredSlot.card, now);

        // Vanilla scrollbar at the right edge of the screen
        if (mode != Mode.ROW) {
            Ui.scrollbar(g, scrollbarX(), barY(), barH(), scroll, barContentH());
        }

        // Tooltip for trimmed titles or the Enthusiast tag
        if (hoveredSlot != null) {
            ModCard card = hoveredSlot.card;
            int badgeRight = hoveredSlotX + hoveredSlot.w - TAG_INSET;
            int badgeTop = hoveredSlotY + TAG_INSET;
            boolean overBadge = card.enthusiast && mouseX >= badgeRight - ICON_TAG && mouseX < badgeRight
                    && mouseY >= badgeTop && mouseY < badgeTop + ICON_TAG;
            if (hoveredSlot.trimmed || overBadge) {
                g.tooltip(tooltipOf(hoveredSlot), mouseX, mouseY);
            }
        }
    }

    /** The card's tooltip lines, built once per layout on first hover. */
    private static List<FormattedCharSequence> tooltipOf(CardSlot s) {
        if (s.tip == null) {
            ModCard card = s.card;
            List<FormattedCharSequence> lines = new ArrayList<FormattedCharSequence>(3);
            if (s.trimmed) {
                lines.add(Component.literal(card.title).getVisualOrderText());
                if (!card.authorName().isEmpty()) {
                    lines.add(Component.literal(card.authorName()).withColor(Colors.SECONDARY).getVisualOrderText());
                }
            }
            if (card.enthusiast) {
                lines.add(Component.translatable("packs.players.enthusiast").withColor(Colors.GOLD).getVisualOrderText());
            }
            s.tip = lines;
        }
        return s.tip;
    }

    /** Gray text link; hover or focus turns it white with a 1 px underline. */
    private static void drawLink(Gfx g, Item it, int sx, int sy, boolean hot) {
        int tx = sx + 4;
        int ty = sy + (it.h - 8) / 2;
        g.text(it.label, tx, ty, hot ? Theme.TEXT_PRIMARY : Theme.TEXT_SECONDARY, true);
        if (hot) g.fill(tx, ty + 9, tx + it.labelW, ty + 10, Theme.TEXT_PRIMARY);
    }

    /** Vanilla stone button with its pre-formatted label. */
    private static void drawButton(Gfx g, Item it, int sx, int sy, boolean hot) {
        g.sprite(hot ? Ui.BUTTON_HOT : Ui.BUTTON, sx, sy, it.w, it.h);
        g.centeredText(it.seq, sx + it.w / 2, sy + (it.h - 8) / 2, Theme.TEXT_PRIMARY);
    }

    /** Draws a carousel row and its outside arrows; returns the index of the hovered card or -1. */
    private int drawCarousel(Gfx g, Item it, int sx, int sy, double cmx, double cmy, boolean focusedRow, long now, float dt) {
        Carousel car = it.carousel;
        if (Math.abs(car.targetScroll - car.scroll) > 0.25) {
            car.scroll += (car.targetScroll - car.scroll) * Theme.damp(16f, dt);
        } else {
            car.scroll = car.targetScroll;
        }
        int scrollPx = (int) Math.round(car.scroll);
        int stride = car.cardW + car.gap;
        int arrow = arrowAt(it, cmx, cmy, (int) Math.round(scroll));

        int hovered = -1;
        // One extra pixel all round so the hover frame (drawn outside the card) is not clipped
        g.scissor(sx - 1, sy - 1, sx + it.w + 1, sy + it.h + 1);
        for (int i = 0; i < car.cards.size(); i++) {
            CardSlot cs = car.cards.get(i);
            int offset = i * stride - scrollPx;
            int cx = sx + offset;
            if (cx + cs.w <= sx) continue;
            if (cx >= sx + it.w) {
                // Prefetch the next 2 cards just beyond the right edge for instant carousel glide
                if (cx < sx + it.w + stride * 2) {
                    Textures.get().prefetch(cs.card.thumb, true);
                    Textures.get().prefetch(cs.card.icon, false);
                }
                break;
            }
            int contentX = it.x + offset;
            boolean cardMouse = cmx >= Math.max(it.x, contentX) && cmx < Math.min(it.x + it.w, contentX + cs.w)
                    && cmy >= it.y && cmy < it.y + cs.h;
            boolean cardFocused = focusedRow && i == carouselFocusIdx;
            drawCard(g, cs, cx, sy, cardMouse || cardFocused, now);
            if (cardMouse) hovered = i;
        }
        g.endScissor();

        // Arrows only when the whole arrow is inside the panel (never a clipped stub at an edge)
        if (arrowsShown(it, (int) Math.round(scroll))) {
            int ay = sy + arrowTop(it);
            if (canScrollLeft(car)) {
                Theme.arrowButton(g, sx - ARROW_LEFT_OFFSET, ay, ARROW_W, ARROW_H, -1, arrow < 0);
            }
            if (canScrollRight(car)) {
                Theme.arrowButton(g, sx + it.w + ARROW_RIGHT_OFFSET, ay, ARROW_W, ARROW_H, 1, arrow > 0);
            }
        }
        return hovered;
    }

    private static boolean canScrollLeft(Carousel car) {
        return car.scroll > 2;
    }

    private static boolean canScrollRight(Carousel car) {
        return car.scroll < car.maxScroll - 2;
    }

    /** The arrows' top, relative to the row: centred on the card pictures. */
    private static int arrowTop(Item it) {
        return Math.max(0, (it.carousel.imgH - ARROW_H) / 2);
    }

    /** True when this row's arrows lie wholly inside the panel at scroll {@code top}. */
    private boolean arrowsShown(Item it, int top) {
        int ay = it.y + arrowTop(it);
        return ay >= top && ay + ARROW_H <= top + height;
    }

    /** -1 or 1 when content point (cx, cy) is on a drawn arrow of this carousel row, else 0. */
    private int arrowAt(Item it, double cx, double cy, int top) {
        Carousel car = it.carousel;
        if (!arrowsShown(it, top)) return 0;
        int ay = it.y + arrowTop(it);
        if (cy < ay || cy >= ay + ARROW_H) return 0;
        int leftX = it.x - ARROW_LEFT_OFFSET;
        if (canScrollLeft(car) && cx >= leftX && cx < leftX + ARROW_W) return -1;
        int rightX = it.x + it.w + ARROW_RIGHT_OFFSET;
        if (canScrollRight(car) && cx >= rightX && cx < rightX + ARROW_W) return 1;
        return 0;
    }

    /**
     * One card: the picture on top, the dark info strip below (icon, title, author, downloads),
     * flat corner tags, and a 1 px white frame outside it when hovered or focused.
     */
    private void drawCard(Gfx g, CardSlot s, int sx, int sy, boolean hot, long now) {
        ModCard card = s.card;
        drawPicture(g, s, sx, sy, now);

        int fy = sy + s.thumbH;
        g.fill(sx, fy, sx + s.w, sy + s.h, hot ? Theme.STRIP_HOT : Theme.STRIP);
        int iconX = sx + PAD;
        int iconY = fy + (STRIP_H - ICON) / 2;
        Ui.packIcon(g, card.icon, PacksExecutors.PRIORITY_VISIBLE, iconX, iconY, ICON, now);

        // Title on the first line; author and the download count share the second
        int tx = iconX + ICON + PAD;
        int lineY = fy + 15;
        g.text(s.titleSeq, tx, fy + 4, Theme.TEXT_PRIMARY, true);
        if (!s.author.isEmpty()) g.text(s.authorSeq, tx, lineY, Theme.TEXT_SECONDARY, true);
        if (s.countSeq != null) {
            int countX = sx + s.w - PAD - s.countW;
            Theme.downloadIcon(g, countX - DL_GAP - DL_ICON_W, lineY, Theme.TEXT_MUTED);
            g.text(s.countSeq, countX, lineY, Theme.TEXT_MUTED, true);
        }

        drawCornerTags(g, s, sx, sy);
        if (hot) Theme.hoverFrame(g, sx, sy, s.w, s.h);
    }

    /**
     * The card picture through {@link CardArt} (sharp screenshot once known, the thumb until then).
     * A pack without a picture gets its icon on a dark tile, centred below the tag row so the
     * corner tags never cover it.
     */
    private static void drawPicture(Gfx g, CardSlot s, int sx, int sy, long now) {
        ModCard card = s.card;
        if (!hasPicture(card, s.w)) {
            g.fill(sx, sy, sx + s.w, sy + s.thumbH, Ui.NO_PICTURE);
            int areaY = sy + TAG_ROW_BOTTOM;
            int areaH = s.thumbH - TAG_ROW_BOTTOM - TAG_INSET;
            // Steps of 16 px so the pixel-art icon stays sharp
            int size = Math.min(128, Math.min(s.w - 2 * PAD, areaH) / 16 * 16);
            if (size >= 16) {
                Ui.packIcon(g, card.icon, PacksExecutors.PRIORITY_VISIBLE,
                        sx + (s.w - size) / 2, areaY + (areaH - size) / 2, size, now);
            }
            return;
        }
        CardArt.draw(g, card, sx, sy, s.w, s.thumbH, now);
    }

    /** False when the pack has no picture at all: no thumb, or the thumb failed and no sharp copy is known. */
    private static boolean hasPicture(ModCard card, int w) {
        if (card.thumb == null || card.thumb.isEmpty()) return false;
        Textures.Tex thumb = Textures.get().get(card.thumb, PacksExecutors.PRIORITY_VISIBLE, true);
        return thumb == null || !thumb.failed() || CardArt.sharpUrl(card, w) != null;
    }

    /** Top left: rank, resolution and ACTIVE tags. Top right: Enthusiast and liked squares. */
    private static void drawCornerTags(Gfx g, CardSlot s, int sx, int sy) {
        ModCard card = s.card;
        int tagX = sx + TAG_INSET;
        int tagY = sy + TAG_INSET;
        if (s.rank != null) tagX += Theme.tag(g, tagX, tagY, s.rank, Theme.YELLOW) + 2;
        if (!s.resBadge.isEmpty()) tagX += Theme.tag(g, tagX, tagY, s.resBadge, Theme.TEXT_PRIMARY) + 2;
        if (isCardApplied(card.slug)) Theme.tag(g, tagX, tagY, ACTIVE_TAG, Theme.GREEN);

        int right = sx + s.w - TAG_INSET;
        if (card.enthusiast) {
            right -= ICON_TAG;
            g.fill(right, tagY, right + ICON_TAG, tagY + ICON_TAG, Theme.TAG);
            g.text(Badges.ENTHUSIAST_ICON, right + 2, tagY + 2, Theme.GOLD, false);
            right -= 2;
        }
        PacksCore core = PacksClient.coreOrNull();
        if (core != null && core.likes().contains(card.slug)) {
            right -= ICON_TAG;
            g.fill(right, tagY, right + ICON_TAG, tagY + ICON_TAG, Theme.TAG);
            g.sprite(Ui.HEART, right + 2, tagY + 2, 9, 9);
        }
    }

    private static boolean isCardApplied(String slug) {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null || slug == null) return false;
        PackApplier applier = PackApplier.get();
        for (Library.Entry e : core.library().allOf(slug)) {
            if (applier.isSelected(e.file)) return true;
        }
        return false;
    }

    private void updateHoverPrefetch(ModCard card, long now) {
        String slug = card == null ? null : card.slug;
        if (slug == null) {
            hoveredSlug = null;
            hoveredSinceMs = 0;
            return;
        }
        if (!slug.equals(hoveredSlug)) {
            hoveredSlug = slug;
            hoveredSinceMs = now;
            return;
        }
        if (hoveredSinceMs > 0 && now - hoveredSinceMs >= HOVER_PREFETCH_MS && prefetchedSlugs.add(slug)) {
            PacksCore core = PacksClient.coreOrNull();
            if (core != null && ModCard.isValidSlug(slug)) {
                String path = ApiClient.packPath(slug, core.game().packFormat());
                if (core.json().peek(path, Catalog.Detail.class) == null) {
                    core.json().load(path, Catalog.Detail.class, PacksCore.LIST_MAX_AGE_MS, new JsonCache.Listener<Catalog.Detail>() {
                        @Override
                        public void onData(Catalog.Detail data, boolean fresh) {
                            if (data != null && !data.screenshots.isEmpty()) {
                                Textures.get().prefetch(data.screenshots.get(0).small(), true);
                            }
                        }

                        @Override
                        public void onError(ApiException error, boolean hasData) {
                        }
                    });
                }
            }
        }
    }

    private static FormattedCharSequence visual(String text) {
        return Language.getInstance().getVisualOrder(FormattedText.of(text));
    }

    private int firstVisible(int top) {
        int lo = 0;
        int hi = items.size();
        int reach = Math.max(maxItemH, 240) + TITLE_H + 12;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (items.get(mid).y + reach < top) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    private int itemAt(double cx, double cy) {
        int first = firstVisible((int) cy - height);
        for (int i = first; i < items.size(); i++) {
            Item it = items.get(i);
            if (it.y > cy) break;
            if (it.focusable() && cx >= it.x && cx < it.x + it.w && cy >= it.y && cy < it.y + it.h) return i;
        }
        return -1;
    }

    /** Index of the carousel row whose drawn arrow is at content point (cx, cy), or -1. */
    private int arrowRowAt(double cx, double cy) {
        int first = firstVisible((int) cy - height);
        for (int i = first; i < items.size(); i++) {
            Item it = items.get(i);
            if (it.y > cy) break;
            if (it.type == T_CAROUSEL && arrowAt(it, cx, cy, (int) Math.round(scroll)) != 0) return i;
        }
        return -1;
    }

    // ------------------------------------------------------------------ scrollbar

    private int scrollbarX() {
        return getX() + width - SCROLLBAR_RIGHT;
    }

    private int barY() {
        return getY() + SCROLLBAR_INSET;
    }

    private int barH() {
        return Math.max(8, height - 2 * SCROLLBAR_INSET);
    }

    /** Content height as the bar sees it, so a full bar travel is exactly {@link #maxScroll}. */
    private int barContentH() {
        return maxScroll() + barH();
    }

    /** Scroller length, as {@link Ui#scrollbar} draws it. */
    private int scrollerH() {
        int h = barH();
        return Math.max(32, Math.min(h - 8, (int) ((long) h * h / Math.max(1, barContentH()))));
    }

    private boolean overScrollbar(double mx, double my) {
        if (mode == Mode.ROW || contentH <= height) return false;
        int x = scrollbarX();
        return mx >= x - 2 && mx < x + Ui.SCROLLBAR_W + 2 && my >= getY() && my < getY() + height;
    }

    // ------------------------------------------------------------------ input

    @Override
    protected boolean mouseDown(double x, double y, int button) {
        if (button != 0) return false;
        if (overScrollbar(x, y)) {
            double top = Ui.scrollerTop(barY(), barH(), scroll, barContentH());
            int scrollerH = scrollerH();
            grabOffset = (y >= top && y < top + scrollerH) ? y - top : scrollerH / 2.0;
            draggingBar = true;
            setScroll(Ui.scrollForDrag(y, barY(), barH(), barContentH(), grabOffset));
            onScroll.run();
            return true;
        }
        double cx = x - getX();
        double cy = y - getY() + scroll;
        int row = arrowRowAt(cx, cy);
        if (row >= 0) {
            Item it = items.get(row);
            focus = row;
            click();
            scrollCarousel(it.carousel, arrowAt(it, cx, cy, (int) Math.round(scroll)));
            return true;
        }
        int hit = itemAt(cx, cy);
        if (hit < 0) return false;
        Item it = items.get(hit);
        focus = hit;
        if (it.type == T_CAROUSEL) {
            return clickCarousel(it, cx);
        }
        click();
        activate(it);
        return true;
    }

    /** Glides a carousel by two cards (one on narrow rows) in {@code dir} (-1 left, 1 right). */
    private void scrollCarousel(Carousel car, int dir) {
        double step = (car.cardW + car.gap) * Math.max(1, Math.min(2, columns - 1));
        car.targetScroll = Math.max(0, Math.min(car.maxScroll, car.targetScroll + dir * step));
    }

    private boolean clickCarousel(Item it, double cx) {
        Carousel car = it.carousel;
        double contentX = cx - it.x + car.scroll;
        int stride = car.cardW + car.gap;
        int idx = (int) (contentX / stride);
        if (idx >= 0 && idx < car.cards.size() && (contentX - idx * stride) < car.cardW) {
            carouselFocusIdx = idx;
            click();
            host.openPack(car.cards.get(idx).card);
            return true;
        }
        return false;
    }

    @Override
    protected boolean mouseDrag(double x, double y, int button, double dx, double dy) {
        if (!draggingBar) return false;
        setScroll(Ui.scrollForDrag(y, barY(), barH(), barContentH(), grabOffset));
        onScroll.run();
        return true;
    }

    @Override
    protected boolean mouseUp(double x, double y, int button) {
        boolean was = draggingBar;
        draggingBar = false;
        return was;
    }

    @Override
    protected boolean wheel(double x, double y, double scrollX, double scrollY) {
        if (mode == Mode.ROW) return false;
        // Trackpad horizontal swipe OR Shift+Wheel scrolls the hovered carousel horizontally
        double horiz = Math.abs(scrollX) > 0.01 ? scrollX : (gg.texturepacks.mod.gui.compat.Mc.shiftDown() ? scrollY : 0);
        if (Math.abs(horiz) > 0.01) {
            int hit = itemAt(x - getX(), y - getY() + scroll);
            if (hit >= 0 && items.get(hit).type == T_CAROUSEL) {
                Carousel car = items.get(hit).carousel;
                if (car.maxScroll > 0) {
                    car.targetScroll = Math.max(0, Math.min(car.maxScroll, car.targetScroll - horiz * (car.cardW + car.gap) * 0.75));
                    return true;
                }
            }
        }
        if (Math.abs(scrollY) < 0.01 || contentH <= height) return false;
        targetScroll = Math.max(0, Math.min(maxScroll(), targetScroll - scrollY * SCROLL_STEP));
        onScroll.run();
        return true;
    }

    @Override
    protected boolean key(int key, int modifiers) {
        if (Keys.isActivate(key)) {
            if (focus >= 0 && focus < items.size()) {
                click();
                activate(items.get(focus));
                return true;
            }
            return false;
        }
        if (key == Keys.PAGE_DOWN || key == Keys.PAGE_UP) {
            targetScroll = Math.max(0, Math.min(maxScroll(), targetScroll + (key == Keys.PAGE_DOWN ? height - 24 : -(height - 24))));
            focusFirstVisible();
            onScroll.run();
            return true;
        }
        if (key == Keys.HOME || key == Keys.END) {
            targetScroll = key == Keys.HOME ? 0 : maxScroll();
            focusFirstVisible();
            onScroll.run();
            return true;
        }
        int dir = key == Keys.LEFT ? 0 : key == Keys.RIGHT ? 1 : key == Keys.UP ? 2 : key == Keys.DOWN ? 3 : -1;
        if (dir < 0) return false;

        // Horizontal movement inside a focused carousel row
        if ((dir == 0 || dir == 1) && focus >= 0 && focus < items.size() && items.get(focus).type == T_CAROUSEL) {
            Item row = items.get(focus);
            Carousel car = row.carousel;
            int nextIdx = carouselFocusIdx + (dir == 0 ? -1 : 1);
            if (nextIdx >= 0 && nextIdx < car.cards.size()) {
                carouselFocusIdx = nextIdx;
                revealCarouselCard(row, nextIdx);
                return true;
            }
            return false;
        }

        int next = neighbour(dir);
        if (next < 0) return false;
        focus = next;
        if (items.get(next).type == T_CAROUSEL) {
            carouselFocusIdx = Math.max(0, Math.min(items.get(next).carousel.cards.size() - 1, carouselFocusIdx));
            revealCarouselCard(items.get(next), carouselFocusIdx);
        }
        reveal(items.get(next));
        return true;
    }

    private void revealCarouselCard(Item row, int idx) {
        Carousel car = row.carousel;
        int left = idx * (car.cardW + car.gap);
        int right = left + car.cardW;
        if (left < car.targetScroll) car.targetScroll = left;
        else if (right > car.targetScroll + row.w) car.targetScroll = right - row.w;
        car.targetScroll = Math.max(0, Math.min(car.maxScroll, car.targetScroll));
    }

    private int neighbour(int dir) {
        if (focus < 0 || focus >= items.size()) return firstFocusable();
        Item from = items.get(focus);
        if (dir == 0 || dir == 1) {
            int step = dir == 0 ? -1 : 1;
            for (int i = focus + step; i >= 0 && i < items.size(); i += step) {
                Item it = items.get(i);
                if (it.y != from.y) break;
                if (it.focusable()) return i;
            }
            return -1;
        }
        int best = -1;
        int bestRowY = dir == 3 ? Integer.MAX_VALUE : Integer.MIN_VALUE;
        double bestDx = Double.MAX_VALUE;
        double cx = from.x + from.w / 2.0;
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            if (!it.focusable()) continue;
            boolean candidate = dir == 3 ? it.y > from.y : it.y < from.y;
            if (!candidate) continue;
            boolean closerRow = dir == 3 ? it.y < bestRowY : it.y > bestRowY;
            double dx = Math.abs(it.x + it.w / 2.0 - cx);
            if (closerRow || (it.y == bestRowY && dx < bestDx)) {
                best = i;
                bestRowY = it.y;
                bestDx = dx;
            }
        }
        return best;
    }

    private int firstFocusable() {
        int top = (int) scroll;
        int fallback = -1;
        for (int i = firstVisible(top); i < items.size(); i++) {
            Item it = items.get(i);
            if (it.y >= top + height) break;
            if (it.focusable() && it.y + it.h > top) {
                if (it.type == T_CARD || it.type == T_CAROUSEL) return i;
                if (fallback < 0) fallback = i;
            }
        }
        return fallback;
    }

    private void focusFirstVisible() {
        focus = firstFocusable();
        carouselFocusIdx = 0;
    }

    private void reveal(Item it) {
        if (it.y < targetScroll + 6) targetScroll = Math.max(0, it.y - 6);
        else if (it.y + it.h > targetScroll + height - 6) targetScroll = Math.min(maxScroll(), it.y + it.h - height + 6);
        onScroll.run();
    }

    private void activate(Item it) {
        if (it.type == T_CARD) {
            host.openPack(it.slot.card);
            return;
        }
        if (it.type == T_CAROUSEL && !it.carousel.cards.isEmpty()) {
            int idx = Math.max(0, Math.min(it.carousel.cards.size() - 1, carouselFocusIdx));
            host.openPack(it.carousel.cards.get(idx).card);
            return;
        }
        switch (it.action) {
            case A_SEE_ALL:
                host.seeAll(it.section);
                break;
            case A_CLEAR:
                host.clearAll();
                break;
            case A_RETRY:
                host.retry();
                break;
            case A_RETRY_MORE:
                host.retryMore();
                break;
            case A_BROWSER:
                host.openInBrowser();
                break;
            default:
                break;
        }
    }

    @Override
    public void setFocused(boolean focused) {
        super.setFocused(focused);
        if (focused && (focus < 0 || focus >= items.size() || !items.get(focus).focusable())) {
            focusFirstVisible();
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        if (focus >= 0 && focus < items.size()) {
            Item it = items.get(focus);
            if (it.type == T_CARD) {
                ModCard c = it.slot.card;
                output.add(NarratedElementType.TITLE, Component.translatable("packs.narration.card", c.title, c.authorName(), Ui.cardMeta(c)));
                output.add(NarratedElementType.USAGE, Component.translatable("packs.narration.open"));
                return;
            }
            if (it.type == T_CAROUSEL && !it.carousel.cards.isEmpty()) {
                ModCard c = it.carousel.cards.get(Math.max(0, Math.min(it.carousel.cards.size() - 1, carouselFocusIdx))).card;
                output.add(NarratedElementType.TITLE, Component.translatable("packs.narration.card", c.title, c.authorName(), Ui.cardMeta(c)));
                output.add(NarratedElementType.USAGE, Component.translatable("packs.narration.open"));
                return;
            }
            if (it.type == T_BUTTON) {
                Component title = it.section != null
                        ? Component.translatable("packs.narration.see_all", Sections.name(it.section))
                        : it.text;
                output.add(NarratedElementType.TITLE, title);
                output.add(NarratedElementType.USAGE, Component.translatable("packs.narration.press"));
                return;
            }
        }
        output.add(NarratedElementType.TITLE, getMessage());
    }
}
