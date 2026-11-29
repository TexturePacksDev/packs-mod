package gg.texturepacks.mod.gui.discover;

import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.gui.Colors;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import gg.texturepacks.mod.gui.tex.Textures;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The scrolling, virtualized card area of Discover (and the one-row related strip of a pack
 * page). Everything is laid out once per data or size change into a flat list of items with
 * fixed positions; a frame draws only the items inside the viewport, so a list of thousands of
 * packs costs the same per frame as a list of ten. Keyboard focus moves between cards and
 * buttons inside the panel (arrows, Enter, Page Up/Down, Home/End); at an edge the arrow keys
 * hand focus back to the screen.
 */
public final class BrowsePanel extends PacksWidget {
    /** What the panel asks of its screen. */
    public interface Host {
        void openPack(ModCard card);

        void seeAll(Catalog.Section section);

        void clearAll();

        void retry();

        /** The bottom Retry after a later page failed. */
        void retryMore();

        void openInBrowser();
    }

    public enum Mode { HOME, RESULTS, ROW }

    private static final int GAP = 8;
    private static final int ROW_GAP = 10;
    private static final int SECTION_GAP = 14;
    private static final int HEADER_H = 20;
    private static final int MIN_CARD_W = 128;
    private static final int MAX_CARD_W = 200;
    private static final int MAX_COLUMNS = 6;
    private static final int INFO_H = 36;
    private static final int SCROLL_STEP = 40;

    private static final int T_TITLE = 0;
    private static final int T_TEXT = 1;
    private static final int T_BUTTON = 2;
    private static final int T_CARD = 3;
    private static final int T_SKELETON = 4;

    private static final int A_SEE_ALL = 1;
    private static final int A_CLEAR = 2;
    private static final int A_RETRY = 3;
    private static final int A_BROWSER = 4;
    private static final int A_RETRY_MORE = 5;

    /** One laid-out thing, in content coordinates (x from the panel's left, y from the content top). */
    private static final class Item {
        int type;
        int x;
        int y;
        int w;
        int h;
        int thumbH;
        int color;
        boolean centered;
        int action;
        Component text;
        ModCard card;
        Catalog.Section section;
        String title;
        String author;
        String meta;
        /** The same texts in the order the font draws them, made once per layout, not per frame. */
        FormattedCharSequence titleSeq;
        FormattedCharSequence authorSeq;
        FormattedCharSequence metaSeq;
        boolean trimmed;

        boolean focusable() {
            return type == T_CARD || type == T_BUTTON;
        }

        String key() {
            if (type == T_CARD) return "card:" + card.slug;
            if (type == T_BUTTON) return "button:" + action + ":" + (section == null ? "" : section.id);
            return null;
        }
    }

    private final Font font;
    private final Host host;
    private Mode mode;
    private final List<Item> items = new ArrayList<Item>();
    private final List<FormattedCharSequence> tooltip = new ArrayList<FormattedCharSequence>(2);

    private Catalog.Home home;
    private ApiException homeError;
    private boolean offline;
    private ResultsModel results;
    private List<ModCard> rowCards = Collections.emptyList();
    private boolean ready;

    private int columns = 1;
    private int cardW = MIN_CARD_W;
    private int cardH;
    private int gridX;
    private int gridW;
    private int contentH;
    private double scroll;
    private int focus = -1;
    private boolean draggingBar;
    private double grabOffset;
    private Runnable onScroll = () -> {
    };

    public BrowsePanel(Font font, Mode mode, Host host) {
        super(0, 0, 100, 100, Component.translatable("packs.discover.narration.list"));
        this.font = font;
        this.mode = mode;
        this.host = host;
    }

    // ------------------------------------------------------------------ data

    /** The core is not ready or nothing arrived yet: skeleton cards. */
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

    /** Switches between home and results in place (the same widget stays in the screen). */
    public void setMode(Mode newMode) {
        if (newMode == mode) return;
        mode = newMode;
        focus = -1;
        scroll = 0;
        rebuild();
    }

    /** The first card's picture on screen as {x, y, w, h} in GUI pixels, or null (tests). */
    public int[] firstCardPictureForTest() {
        for (Item it : items) {
            if (it.type == T_CARD) return new int[]{getX() + it.x, getY() + it.y - (int) Math.round(scroll), it.w, it.thumbH};
        }
        return null;
    }

    /** The first card (type 1) or See all button (type 2) on screen as {x, y, w, h} in GUI pixels, or null (tests). */
    public int[] firstItemForTest(boolean card) {
        for (Item it : items) {
            if (card ? it.type == T_CARD : (it.type == T_BUTTON && it.section != null)) {
                return new int[]{getX() + it.x, getY() + it.y - (int) Math.round(scroll), it.w, it.h};
            }
        }
        return null;
    }

    @Override
    public List<TestTarget> clickTargetsForTest() {
        List<TestTarget> out = new ArrayList<TestTarget>();
        for (Item it : items) {
            if (it.type != T_CARD && it.type != T_BUTTON) continue;
            String label = it.type == T_CARD ? "card " + it.card.title : it.text.getString();
            addVisible(out, label, getX() + it.x, getY() + it.y - (int) Math.round(scroll), it.w, it.h, getY(), getY() + height, expectOf(it));
        }
        if (mode != Mode.ROW && contentH > height) {
            out.add(scrollBarTarget("scroll bar", scrollbarX(), getY(), height, Ui.SCROLLBAR_W));
        }
        return out;
    }

    @Override
    public TestTarget focusedTargetForTest() {
        if (focus < 0 || focus >= items.size() || !items.get(focus).focusable()) return null;
        Item it = items.get(focus);
        String label = it.type == T_CARD ? "card " + it.card.title : it.text.getString();
        return new TestTarget(label, getX() + it.x, getY() + it.y - (int) Math.round(scroll), it.w, it.h, expectOf(it));
    }

    /** What activating an item must do (tests). */
    private static String expectOf(Item it) {
        if (it.type == T_CARD) return "pack:" + it.card.slug;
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
        return scroll;
    }

    public void setScroll(double value) {
        scroll = Math.max(0, Math.min(maxScroll(), value));
    }

    /** Scrolls to the end (tests, End key). */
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

    /** Cards across at this width (pack page related row: it shows only when it can fill them). */
    public int columns() {
        return columns;
    }

    /** Height a one-row strip needs at this width (pack page related row). */
    public int rowHeight() {
        return cardH;
    }

    /** True when the viewport is within one screen of the end (time to load the next page). */
    public boolean nearEnd() {
        return contentH - (scroll + height) < Math.max(height, 200);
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
        setScroll(scroll);
    }

    /** Recomputes columns and every item position. Called on data and width changes, never per frame. */
    public void rebuild() {
        String focusedKey = focus >= 0 && focus < items.size() ? items.get(focus).key() : null;
        items.clear();
        computeGrid();
        int y = mode == Mode.ROW ? 0 : 4;
        if (mode == Mode.ROW) {
            y = layoutRow(y);
        } else if (!ready) {
            y = layoutSkeleton(y, 2);
        } else if (mode == Mode.HOME) {
            y = layoutHome(y);
        } else {
            y = layoutResults(y);
        }
        contentH = y;
        setScroll(scroll);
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

    private void computeGrid() {
        int minW = MIN_CARD_W;
        int maxW = MAX_CARD_W;
        int side = mode == Mode.ROW ? 0 : (Ui.SCROLLBAR_W + 6);
        int avail = Math.max(minW, width - 2 * side);
        columns = Math.max(1, Math.min(MAX_COLUMNS, (avail + GAP) / (minW + GAP)));
        cardW = Math.min(maxW, (avail - GAP * (columns - 1)) / columns);
        if (mode == Mode.ROW) {
            // Related packs (P2): Discover's own cards, as many as fit, spread over the whole width
            // so the row's edges line up with the page above it.
            cardW = Math.max(minW, (avail - GAP * (columns - 1)) / columns);
        }
        gridW = columns * cardW + (columns - 1) * GAP;
        gridX = mode == Mode.ROW ? 0 : (width - gridW) / 2;
        int thumbH = cardW * 9 / 16;
        cardH = thumbH + INFO_H;
    }

    private int layoutHome(int y) {
        if (offline) y = addText(Component.translatable("packs.error.offline_saved"), Colors.SECONDARY, y, false);
        if (home == null) {
            if (homeError != null) return layoutError(homeError, y);
            return layoutSkeleton(y, 2);
        }
        if (home.sections.isEmpty()) {
            return addText(Component.translatable("packs.discover.empty"), Colors.SECONDARY, y + 20, true);
        }
        for (Catalog.Section section : home.sections) {
            Item title = new Item();
            title.type = T_TITLE;
            title.text = Sections.name(section);
            title.color = Sections.color(section);
            title.x = gridX;
            title.y = y;
            title.w = gridW / 2;
            title.h = HEADER_H;
            items.add(title);
            if (!Sections.isLocal(section.id)) {
                // Local rows (players here, recently viewed) have no list behind them on the server.
                Component seeAll = Component.translatable("packs.discover.see_all");
                Item button = button(seeAll, A_SEE_ALL, y);
                button.section = section;
                items.add(button);
            }
            y += HEADER_H + 6;
            int n = Math.min(columns, section.items.size());
            for (int i = 0; i < n; i++) items.add(card(section.items.get(i), i, y));
            y += cardH + SECTION_GAP;
        }
        return y;
    }

    private int layoutResults(int y) {
        ResultsModel r = results;
        if (r == null) return layoutSkeleton(y, 2);
        Component count = r.firstPage
                ? Component.translatable(r.total == 1 ? "packs.discover.count.one" : "packs.discover.count", Ui.number(r.total))
                : Component.empty();
        Item head = new Item();
        head.type = T_TITLE;
        if (DiscoverState.fromSection != null) {
            head.text = Sections.name(DiscoverState.fromSection, DiscoverState.fromTitle).copy()
                    .append(Component.literal("  ")).append(count.copy().withColor(Colors.SECONDARY));
            head.color = Sections.color(DiscoverState.fromSection);
        } else {
            head.text = count;
            head.color = Colors.SECONDARY;
        }
        head.x = gridX;
        head.y = y;
        head.w = gridW - 60;
        head.h = HEADER_H;
        items.add(head);
        items.add(button(Component.translatable("packs.discover.clear"), A_CLEAR, y));
        y += HEADER_H + 6;
        if (r.offline) y = addText(Component.translatable("packs.error.offline_saved"), Colors.SECONDARY, y, false);
        if (!r.firstPage) {
            if (r.error != null) return layoutError(r.error, y);
            return layoutSkeleton(y, 2);
        }
        if (r.items.isEmpty()) {
            return addText(Component.translatable("packs.discover.no_results"), Colors.SECONDARY, y + 20, true) + 20;
        }
        int row = 0;
        for (int i = 0; i < r.items.size(); i++) {
            int col = i % columns;
            row = i / columns;
            items.add(card(r.items.get(i), col, y + row * (cardH + ROW_GAP)));
        }
        // No gap after the last row: a single row must not make the list scroll.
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
        for (int i = 0; i < n; i++) items.add(card(rowCards.get(i), i, y));
        return y + cardH;
    }

    private int layoutSkeleton(int y, int rows) {
        for (int r = 0; r < rows; r++) {
            y += HEADER_H + 6;
            y = skeletonRow(y) + SECTION_GAP;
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
            s.thumbH = cardW * 9 / 16;
            items.add(s);
        }
        return y + cardH;
    }

    private int layoutError(ApiException error, int y) {
        return layoutError(error, y, A_RETRY);
    }

    private int layoutError(ApiException error, int y, int retryAction) {
        y += 16;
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
        y = addText(message, Colors.ERROR, y, true) + 6;
        Component label = Component.translatable(action == A_BROWSER ? "packs.action.open_browser" : "packs.action.retry");
        Item b = new Item();
        b.type = T_BUTTON;
        b.action = action;
        b.text = label;
        b.w = Math.max(100, font.width(label) + 24);
        b.h = 20;
        b.x = (width - b.w) / 2;
        b.y = y;
        items.add(b);
        return y + 20 + 16;
    }

    private int addText(Component text, int color, int y, boolean centered) {
        Item t = new Item();
        t.type = T_TEXT;
        t.text = text;
        t.color = color;
        t.centered = centered;
        t.x = centered ? width / 2 : gridX;
        t.y = y;
        t.w = gridW;
        t.h = 10;
        items.add(t);
        return y + 14;
    }

    private Item button(Component label, int action, int y) {
        Item b = new Item();
        b.type = T_BUTTON;
        b.action = action;
        b.text = label;
        b.w = Math.max(50, font.width(label) + 20);
        b.h = 20;
        b.x = gridX + gridW - b.w;
        b.y = y;
        return b;
    }

    private Item card(ModCard card, int col, int y) {
        Item c = new Item();
        c.type = T_CARD;
        c.card = card;
        c.x = gridX + col * (cardW + GAP);
        c.y = y;
        c.w = cardW;
        if (mode == Mode.ROW) {
            // Spread to the exact width: the last card ends on the row's right edge.
            int span = width + GAP;
            c.x = col * span / columns;
            c.w = (col + 1) * span / columns - GAP - c.x;
        }
        c.h = cardH;
        c.thumbH = cardW * 9 / 16;
        int textW = cardW - 36;
        c.title = Ui.trim(font, card.title, textW);
        c.trimmed = !c.title.equals(card.title);
        c.titleSeq = visual(c.title);
        c.author = Ui.trim(font, card.authorName(), textW);
        c.meta = Ui.trim(font, Ui.cardMeta(card), textW);
        c.authorSeq = visual(c.author);
        c.metaSeq = visual(c.meta);
        return c;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        int x0 = getX();
        int y0 = getY();
        int top = (int) scroll;
        long now = System.currentTimeMillis();
        int hover = isMouseOver(mouseX, mouseY) && !overScrollbar(mouseX, mouseY) ? itemAt(mouseX - x0, mouseY - y0 + top) : -1;

        g.scissor(x0, y0, x0 + width, y0 + height);
        int first = firstVisible(top);
        for (int i = first; i < items.size(); i++) {
            Item it = items.get(i);
            if (it.y >= top + height) break;
            boolean hot = i == hover || (isFocused() && i == focus);
            drawItem(g, it, x0 + it.x, y0 + it.y - top, hot, isFocused() && i == focus, now);
        }
        g.endScissor();

        // Images of the next screenful start loading before they scroll into view.
        for (int i = first; i < items.size(); i++) {
            Item it = items.get(i);
            if (it.y >= top + 2 * height) break;
            if (it.type == T_CARD && it.y >= top + height) {
                Textures.get().prefetch(it.card.thumb, true);
                Textures.get().prefetch(it.card.icon, false);
            }
        }

        if (mode != Mode.ROW) Ui.scrollbar(g, scrollbarX(), y0, height, scroll, contentH);

        if (hover >= 0) {
            Item it = items.get(hover);
            if (it.type == T_CARD) {
                int sx = x0 + it.x;
                int sy = y0 + it.y - top;
                boolean overBadge = it.card.enthusiast && mouseX >= sx + it.w - 16 && mouseX <= sx + it.w - 2
                        && mouseY >= sy + 2 && mouseY <= sy + 16;
                if (it.trimmed || overBadge) {
                    tooltip.clear();
                    if (it.trimmed) {
                        tooltip.add(Component.literal(it.card.title).getVisualOrderText());
                        if (!it.card.authorName().isEmpty()) {
                            tooltip.add(Component.literal(it.card.authorName()).withColor(Colors.SECONDARY).getVisualOrderText());
                        }
                    }
                    if (it.card.enthusiast) {
                        tooltip.add(Component.translatable("packs.players.enthusiast").withColor(Colors.GOLD).getVisualOrderText());
                    }
                    g.tooltip(tooltip, mouseX, mouseY);
                }
            }
        }
    }

    private void drawItem(Gfx g, Item it, int sx, int sy, boolean hot, boolean focused, long now) {
        switch (it.type) {
            case T_TITLE:
                g.text(it.text, sx, sy + 6, it.color, true);
                break;
            case T_TEXT:
                if (it.centered) g.centeredText(it.text, sx, sy, it.color);
                else g.text(it.text, sx, sy, it.color, true);
                break;
            case T_BUTTON:
                Ui.buttonFace(g, sx, sy, it.w, it.h, it.text, hot, true);
                break;
            case T_SKELETON:
                g.fill(sx, sy, sx + it.w, sy + it.thumbH, Ui.FRAME);
                g.fill(sx + 1, sy + 1, sx + it.w - 1, sy + it.thumbH - 1, Ui.PLACEHOLDER);
                g.fill(sx, sy + it.thumbH + 4, sx + 32, sy + it.thumbH + 36, Ui.PLACEHOLDER);
                break;
            case T_CARD:
                drawCard(g, it, sx, sy, hot, focused, now);
                break;
            default:
                break;
        }
    }

    private void drawCard(Gfx g, Item it, int sx, int sy, boolean hot, boolean focused, long now) {
        ModCard card = it.card;
        int frame = hot ? Ui.FRAME_HOT : Ui.FRAME;
        // The frame is a 1 px outline over a black inside: a hot (white) frame never shows through
        // a loading or missing picture as a light grey block.
        g.outline(sx, sy, it.w, it.thumbH, frame);
        g.fill(sx + 1, sy + 1, sx + it.w - 1, sy + it.thumbH - 1, Ui.FRAME);
        Ui.picture(g, card.thumb, card.icon, PacksExecutors.PRIORITY_VISIBLE, sx + 1, sy + 1, it.w - 2, it.thumbH - 2, now);
        if (card.enthusiast) Ui.enthusiastBadge(g, sx + it.w, sy);
        int infoY = sy + it.thumbH + 4;
        Ui.packIcon(g, card.icon, PacksExecutors.PRIORITY_VISIBLE, sx, infoY, 32, now);
        int tx = sx + 36;
        g.text(it.titleSeq, tx, infoY + 1, Colors.TEXT, true);
        // No creator on record: the resolution moves up instead of leaving a blank line.
        if (it.author.isEmpty()) {
            g.text(it.metaSeq, tx, infoY + 12, Colors.SECONDARY, true);
        } else {
            g.text(it.authorSeq, tx, infoY + 12, Colors.SECONDARY, true);
            g.text(it.metaSeq, tx, infoY + 22, Colors.SECONDARY, true);
        }
        if (focused) g.outline(sx - 2, sy - 2, it.w + 4, it.h + 4, Ui.FRAME_HOT);
    }

    /** A plain string as the font draws it (bidi order), made at layout time. */
    private static FormattedCharSequence visual(String text) {
        return net.minecraft.locale.Language.getInstance().getVisualOrder(net.minecraft.network.chat.FormattedText.of(text));
    }

    private int firstVisible(int top) {
        int lo = 0;
        int hi = items.size();
        int reach = cardH + HEADER_H + 8;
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

    private int scrollbarX() {
        return getX() + Math.min(width - Ui.SCROLLBAR_W, gridX + gridW + 6);
    }

    private boolean overScrollbar(double mx, double my) {
        if (mode == Mode.ROW || contentH <= height) return false;
        int x = scrollbarX();
        return mx >= x && mx < x + Ui.SCROLLBAR_W && my >= getY() && my < getY() + height;
    }

    // ------------------------------------------------------------------ input

    @Override
    protected boolean mouseDown(double x, double y, int button) {
        if (button != 0) return false;
        if (overScrollbar(x, y)) {
            double top = Ui.scrollerTop(getY(), height, scroll, contentH);
            int scrollerH = Math.max(32, Math.min(height - 8, (int) ((long) height * height / Math.max(1, contentH))));
            grabOffset = (y >= top && y < top + scrollerH) ? y - top : scrollerH / 2.0;
            draggingBar = true;
            setScroll(Ui.scrollForDrag(y, getY(), height, contentH, grabOffset));
            onScroll.run();
            return true;
        }
        int hit = itemAt(x - getX(), y - getY() + scroll);
        if (hit < 0) return false;
        focus = hit;
        click();
        activate(items.get(hit));
        return true;
    }

    @Override
    protected boolean mouseDrag(double x, double y, int button, double dx, double dy) {
        if (!draggingBar) return false;
        setScroll(Ui.scrollForDrag(y, getY(), height, contentH, grabOffset));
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
    protected boolean wheel(double x, double y, double amount) {
        if (mode == Mode.ROW || contentH <= height) return false;
        setScroll(scroll - amount * SCROLL_STEP);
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
            setScroll(scroll + (key == Keys.PAGE_DOWN ? height - 20 : -(height - 20)));
            focusFirstVisible();
            onScroll.run();
            return true;
        }
        if (key == Keys.HOME || key == Keys.END) {
            setScroll(key == Keys.HOME ? 0 : maxScroll());
            focusFirstVisible();
            onScroll.run();
            return true;
        }
        int dir = key == Keys.LEFT ? 0 : key == Keys.RIGHT ? 1 : key == Keys.UP ? 2 : key == Keys.DOWN ? 3 : -1;
        if (dir < 0) return false;
        int next = neighbour(dir);
        if (next < 0) return false; // at the edge: vanilla moves focus to the next widget
        focus = next;
        reveal(items.get(next));
        return true;
    }

    /** The focusable item in a direction: same row for left/right, nearest by x in the next row for up/down. */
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

    /** The first visible card (cards are what the panel is for), else the first visible button. */
    private int firstFocusable() {
        int top = (int) scroll;
        int button = -1;
        for (int i = firstVisible(top); i < items.size(); i++) {
            Item it = items.get(i);
            if (it.y >= top + height) break;
            if (it.focusable() && it.y + it.h > top) {
                if (it.type == T_CARD) return i;
                if (button < 0) button = i;
            }
        }
        if (button >= 0) return button;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).focusable()) return i;
        }
        return -1;
    }

    private void focusFirstVisible() {
        focus = firstFocusable();
    }

    private void reveal(Item it) {
        if (mode == Mode.ROW) return;
        if (it.y - 4 < scroll) setScroll(it.y - 4);
        else if (it.y + it.h + 4 > scroll + height) setScroll(it.y + it.h + 4 - height);
        onScroll.run();
    }

    private void activate(Item it) {
        if (it.type == T_CARD) {
            host.openPack(it.card);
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
        if (focused && (focus < 0 || focus >= items.size() || !items.get(focus).focusable())) focusFirstVisible();
        if (focused && focus >= 0 && Minecraft.getInstance().getLastInputType().isKeyboard()) reveal(items.get(focus));
    }

    // ------------------------------------------------------------------ narration

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        if (focus >= 0 && focus < items.size()) {
            Item it = items.get(focus);
            if (it.type == T_CARD) {
                ModCard c = it.card;
                output.add(NarratedElementType.TITLE, Component.translatable("packs.narration.card",
                        c.title, c.authorName(), Ui.cardMeta(c)));
                output.add(NarratedElementType.USAGE, Component.translatable("packs.narration.open"));
                return;
            }
            if (it.type == T_BUTTON) {
                Component label = it.section != null
                        ? Component.translatable("packs.narration.see_all", Sections.name(it.section))
                        : it.text;
                output.add(NarratedElementType.TITLE, label);
                output.add(NarratedElementType.USAGE, Component.translatable("packs.narration.press"));
                return;
            }
        }
        output.add(NarratedElementType.TITLE, getMessage());
    }
}
