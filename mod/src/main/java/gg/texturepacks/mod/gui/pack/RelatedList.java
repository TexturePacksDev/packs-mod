package gg.texturepacks.mod.gui.pack;

import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.gui.Colors;
import gg.texturepacks.mod.gui.Theme;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import gg.texturepacks.mod.gui.tex.CardArt;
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
 * "More like this" on the pack page: related packs as a column of compact rows, a small 16:9
 * picture (sharp once the pack's details are known, see {@link CardArt}) beside a dark strip with
 * the white title and one line under it: the creator in gray and, on the right, the downloads
 * (a small arrow and a compact count, muted). Hover and focus frame the row in 1 px white. It
 * fills the right column under the description, so the column ends where the gallery's strip
 * ends. Shows whole rows only; the page decides how many fit and how tall they are (the pictures
 * grow a little rather than leaving a band of empty space).
 */
public final class RelatedList extends PacksWidget {
    /** The usual smallest row: a 64x36 picture (rows are counted at this height). */
    public static final int ROW_H = 36;
    /** A lone compact row where not even one usual row fits (small GUI spaces): a 42x24 picture. */
    public static final int ROW_H_MIN = 24;
    /** The tallest row the page grows them to (a 113x64 picture). */
    public static final int ROW_H_MAX = 64;
    public static final int ROW_GAP = 4;
    /** Space kept on the strip's right, after the downloads. */
    private static final int PAD_RIGHT = 4;
    /** Space between the download arrow and its count, and between the creator and the count. */
    private static final int DOWNLOADS_GAP = 2;
    private static final int AUTHOR_GAP = 6;
    /** The width {@link Theme#downloadIcon} draws. */
    private static final int DOWNLOAD_ICON_W = Theme.DOWNLOAD_ICON_W;
    private static final java.util.regex.Pattern RES = java.util.regex.Pattern.compile("(?i)(?<![0-9])([0-9]{1,4})\\s?x(?![a-z0-9])");

    private final List<ModCard> cards = new ArrayList<ModCard>();
    private final List<String> titles = new ArrayList<String>();
    private final List<String> lines = new ArrayList<String>();
    /** Per row the compact download count ("" for none) and how wide it is with its arrow. */
    private final List<String> downloads = new ArrayList<String>();
    private final List<Integer> downloadsW = new ArrayList<Integer>();
    private final List<Boolean> trimmed = new ArrayList<Boolean>();
    private final List<FormattedCharSequence> tooltip = new ArrayList<FormattedCharSequence>(2);
    private final Consumer<ModCard> open;
    private int rows;
    private int rowH = ROW_H;
    /** Space between rows: {@link #ROW_GAP} or a little more, so the last row ends on the column's edge. */
    private int gap = ROW_GAP;
    private int textFor = -1;
    /** The row whose title {@link #tooltip} holds (built once per hovered row, not per frame). */
    private int tooltipFor = -1;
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
        tooltipFor = -1;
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
        tooltipFor = -1;
        titles.clear();
        lines.clear();
        trimmed.clear();
        downloads.clear();
        downloadsW.clear();
        Font font = Minecraft.getInstance().font;
        int textW = Math.max(10, width - textX() - PAD_RIGHT);
        for (ModCard c : cards) {
            String title = Ui.trim(font, c.title, textW);
            titles.add(title);
            trimmed.add(!title.equals(c.title));
            String count = c.downloads > 0 ? Theme.compactNumber(c.downloads) : "";
            int countW = count.isEmpty() ? 0 : DOWNLOAD_ICON_W + DOWNLOADS_GAP + font.width(count);
            downloads.add(count);
            downloadsW.add(countW);
            lines.add(Ui.trim(font, c.authorName(), Math.max(10, textW - (countW > 0 ? countW + AUTHOR_GAP : 0))));
        }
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
            // A card's info strip turned sideways: picture on the left, the text on a dark strip.
            g.fill(x + tw, y, x + width, y + rowH, hot ? Theme.STRIP_HOT : Theme.STRIP);
            CardArt.draw(g, c, x, y, tw, rowH, now);
            if (c.enthusiast) Ui.enthusiastBadge(g, x + tw, y);
            String line = lines.get(i);
            String count = downloads.get(i);
            boolean second = !line.isEmpty() || !count.isEmpty();
            int ty = second ? y + (rowH - 20) / 2 : y + (rowH - 8) / 2;
            g.text(titles.get(i), tx, ty, Theme.TEXT_PRIMARY, true);
            if (!line.isEmpty()) g.text(line, tx, ty + 11, Theme.TEXT_SECONDARY, true);
            if (!count.isEmpty()) {
                int dx = x + width - PAD_RIGHT - downloadsW.get(i);
                dx += Theme.downloadIcon(g, dx, ty + 11, Theme.TEXT_MUTED) + DOWNLOADS_GAP;
                g.text(count, dx, ty + 11, Theme.TEXT_MUTED, true);
            }
            if (hot) Theme.hoverFrame(g, x, y, width, rowH);
        }
        if (hover >= 0 && trimmed.get(hover)) {
            if (tooltipFor != hover) {
                tooltipFor = hover;
                ModCard c = cards.get(hover);
                tooltip.clear();
                tooltip.add(Component.literal(c.title).getVisualOrderText());
                if (!c.authorName().isEmpty()) tooltip.add(Component.literal(c.authorName()).withColor(Colors.SECONDARY).getVisualOrderText());
            }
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

    /** The creator line of each row shown (tests). */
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
