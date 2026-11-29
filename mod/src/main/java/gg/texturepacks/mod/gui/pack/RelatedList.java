package gg.texturepacks.mod.gui.pack;

import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.gui.Colors;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * "More like this" on the pack page (P2 round 2): related packs as a column of compact rows, a
 * small 16:9 picture with the title and one quiet line: the creator, plus the resolution unless the
 * title already says it. A pack without a creator has no second line (no lone "16x"). It fills
 * the right column under the description, so the column ends where the gallery's strip ends. Shows
 * whole rows only; the page decides how many fit and how tall they are (the pictures grow a little
 * rather than leaving a band of empty space).
 */
public final class RelatedList extends PacksWidget {
    /** The usual smallest row: a 64x36 picture (rows are counted at this height). */
    public static final int ROW_H = 36;
    /** A lone compact row where not even one usual row fits (small GUI spaces): a 42x24 picture. */
    public static final int ROW_H_MIN = 24;
    /** The tallest row the page grows them to (a 113x64 picture). */
    public static final int ROW_H_MAX = 64;
    public static final int ROW_GAP = 4;
    private static final java.util.regex.Pattern RES = java.util.regex.Pattern.compile("(?i)(?<![0-9])([0-9]{1,4})\\s?x(?![a-z0-9])");

    private final List<ModCard> cards = new ArrayList<ModCard>();
    private final List<String> titles = new ArrayList<String>();
    private final List<String> lines = new ArrayList<String>();
    private final List<Boolean> trimmed = new ArrayList<Boolean>();
    private final List<FormattedCharSequence> tooltip = new ArrayList<FormattedCharSequence>(2);
    private final Consumer<ModCard> open;
    private int rows;
    private int rowH = ROW_H;
    /** Space between rows: {@link #ROW_GAP} or a little more, so the last row ends on the column's edge. */
    private int gap = ROW_GAP;
    private int textFor = -1;
    private int focus;

    public RelatedList(Consumer<ModCard> open) {
        super(0, 0, 100, ROW_H, Component.translatable("packs.pack.more_like_this"));
        this.open = open;
    }

    public void setCards(List<ModCard> list) {
        cards.clear();
        if (list != null) {
            for (ModCard c : list) {
                if (c != null && c.title != null) cards.add(c);
            }
        }
        textFor = -1;
        focus = 0;
    }

    public int count() {
        return cards.size();
    }

    /** How many rows show (the page sets it from the room it has). */
    public void setRows(int rows) {
        this.rows = Math.max(0, Math.min(rows, cards.size()));
        if (focus >= this.rows) focus = 0;
    }

    public int rows() {
        return rows;
    }

    public void setGap(int gap) {
        this.gap = Math.max(ROW_GAP, gap);
    }

    /** Row height, {@link #ROW_H_MIN} to {@link #ROW_H_MAX}; the picture stays 16:9. */
    public void setRowHeight(int h) {
        int clamped = Math.max(ROW_H_MIN, Math.min(ROW_H_MAX, h));
        if (clamped != rowH) textFor = -1;
        rowH = clamped;
    }

    public int rowHeight() {
        return rowH;
    }

    private int thumbW() {
        return rowH * 16 / 9;
    }

    private int textX() {
        return thumbW() + 6;
    }

    /** Height of the rows shown with the current row height and gap. */
    public int listHeight() {
        return rows <= 0 ? 0 : rows * rowH + (rows - 1) * gap;
    }

    /** Height of {@code k} rows. */
    public static int heightFor(int k) {
        return k <= 0 ? 0 : k * ROW_H + (k - 1) * ROW_GAP;
    }

    /** Rows that fit a height. */
    public static int rowsFor(int h) {
        return Math.max(0, (h + ROW_GAP) / (ROW_H + ROW_GAP));
    }

    private void texts() {
        int key = width * 1000 + rowH;
        if (textFor == key) return;
        textFor = key;
        titles.clear();
        lines.clear();
        trimmed.clear();
        Font font = Minecraft.getInstance().font;
        int textW = Math.max(10, width - textX());
        String sep = Component.translatable("packs.separator").getString();
        for (ModCard c : cards) {
            String title = Ui.trim(font, c.title, textW);
            titles.add(title);
            trimmed.add(!title.equals(c.title));
            lines.add(Ui.trim(font, line(c, sep), textW));
        }
    }

    /**
     * The quiet second line: the creator, with the resolution only when the title does not already
     * say it ("Midori 16x" gets no "16x"); empty without a creator (no lone resolution).
     */
    public static String line(ModCard c, String sep) {
        String author = c.authorName();
        if (author.isEmpty()) return "";
        String meta = Ui.cardMeta(c);
        return meta.isEmpty() || titleNamesRes(c.title, c.res) ? author : author + sep + meta;
    }

    /** True when the title already carries the resolution ("Flashy 32x", "32X Pack", "16 x"). */
    public static boolean titleNamesRes(String title, int res) {
        if (title == null || res <= 0) return false;
        java.util.regex.Matcher m = RES.matcher(title);
        while (m.find()) {
            if (m.group(1).equals(String.valueOf(res))) return true;
        }
        return false;
    }

    private int rowY(int i) {
        return getY() + i * (rowH + gap);
    }

    private int rowAt(double mx, double my) {
        if (mx < getX() || mx >= getX() + width) return -1;
        for (int i = 0; i < rows; i++) {
            int y = rowY(i);
            if (my >= y && my < y + rowH) return i;
        }
        return -1;
    }

    @Override
    public boolean isMouseOver(double mx, double my) {
        return visible && rowAt(mx, my) >= 0;
    }

    @Override
    protected boolean mouseDown(double mx, double my, int button) {
        if (button != 0) return false;
        int i = rowAt(mx, my);
        if (i < 0) return false;
        focus = i;
        click();
        open.accept(cards.get(i));
        return true;
    }

    @Override
    protected boolean key(int key, int modifiers) {
        if (rows == 0) return false;
        if (Keys.isActivate(key)) {
            click();
            open.accept(cards.get(Math.min(focus, rows - 1)));
            return true;
        }
        if (key == Keys.UP && focus > 0) {
            focus--;
            return true;
        }
        if (key == Keys.DOWN && focus < rows - 1) {
            focus++;
            return true;
        }
        return false;
    }

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        texts();
        long now = System.currentTimeMillis();
        int hover = rowAt(mouseX, mouseY);
        int x = getX();
        int tw = thumbW();
        int tx = x + textX();
        for (int i = 0; i < rows; i++) {
            ModCard c = cards.get(i);
            int y = rowY(i);
            boolean hot = i == hover || (isFocused() && i == focus);
            int frame = hot ? Ui.FRAME_HOT : Ui.FRAME;
            g.outline(x, y, tw, rowH, frame);
            g.fill(x + 1, y + 1, x + tw - 1, y + rowH - 1, Ui.FRAME);
            Ui.picture(g, c.thumb, c.icon, PacksExecutors.PRIORITY_VISIBLE, x + 1, y + 1, tw - 2, rowH - 2, now);
            if (c.enthusiast) Ui.enthusiastBadge(g, x + tw, y);
            String line = lines.get(i);
            // One or two lines, centred on the picture.
            int ty = line.isEmpty() ? y + (rowH - 8) / 2 : y + (rowH - 20) / 2;
            g.text(titles.get(i), tx, ty, Colors.TEXT, true);
            if (!line.isEmpty()) g.text(line, tx, ty + 12, Colors.SECONDARY, true);
            if (isFocused() && i == focus) g.outline(x - 2, y - 2, width + 4, rowH + 4, Ui.FRAME_HOT);
        }
        if (hover >= 0 && trimmed.get(hover)) {
            ModCard c = cards.get(hover);
            tooltip.clear();
            tooltip.add(Component.literal(c.title).getVisualOrderText());
            if (!c.authorName().isEmpty()) tooltip.add(Component.literal(c.authorName()).withColor(Colors.SECONDARY).getVisualOrderText());
            g.tooltip(tooltip, mouseX, mouseY);
        }
    }

    // ------------------------------------------------------------------ tests

    @Override
    public List<TestTarget> clickTargetsForTest() {
        List<TestTarget> out = new ArrayList<TestTarget>();
        if (!visible) return out;
        for (int i = 0; i < rows; i++) out.add(new TestTarget("related " + cards.get(i).title, getX(), rowY(i), width, rowH, "pack:" + cards.get(i).slug));
        return out;
    }

    @Override
    public TestTarget focusedTargetForTest() {
        if (!visible || rows == 0) return null;
        int i = Math.min(focus, rows - 1);
        return new TestTarget("related " + cards.get(i).title, getX(), rowY(i), width, rowH, "pack:" + cards.get(i).slug);
    }

    /** The bottom edge of the last row shown (tests). */
    public int bottomForTest() {
        return rows == 0 ? getY() : rowY(rows - 1) + rowH;
    }

    /** The second line of each row shown (tests). */
    public List<String> linesForTest() {
        texts();
        return new ArrayList<String>(lines.subList(0, Math.min(rows, lines.size())));
    }

    /** The cards of the rows shown (tests). */
    public List<ModCard> cardsForTest() {
        return new ArrayList<ModCard>(cards.subList(0, Math.min(rows, cards.size())));
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        if (rows == 0) {
            output.add(NarratedElementType.TITLE, getMessage());
            return;
        }
        ModCard c = cards.get(Math.min(focus, rows - 1));
        output.add(NarratedElementType.TITLE, Component.translatable("packs.pack.more_like_this.item", c.title, focus + 1, rows));
    }
}
