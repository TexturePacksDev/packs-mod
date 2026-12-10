package gg.texturepacks.mod.gui.pack;

import gg.texturepacks.mod.gui.Colors;
import gg.texturepacks.mod.gui.Theme;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.Mc;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * Plain wrapped text in a fixed box. Lines are wrapped once per text or width change, never per
 * frame, with the same margin on the right whether or not a scroll bar shows.
 * <p>
 * Expandable (the pack page description, P2): the box shows the lines that fit; when the text is
 * longer, its last line ends in "..." followed by a "More" link on the same line. More opens the
 * whole text (the page gives it the column), which scrolls (wheel, scroll bar drag, arrows and Page
 * keys while focused) above a "Less" link that always stays in view. Enter or a click on the link
 * toggles, and the page is told so it can lay itself out again.
 */
public final class ScrollText extends PacksWidget {
    private static final int LINE_H = 10;
    private static final Component MORE = Component.translatable("packs.pack.more");
    private static final Component LESS = Component.translatable("packs.pack.less");

    private final Font font;
    private final List<FormattedCharSequence> lines = new ArrayList<FormattedCharSequence>();
    /** The same lines as plain text (expandable boxes: the cut last line is built from it). */
    private final List<String> plain = new ArrayList<String>();
    private Component text = Component.empty();
    private int color = Colors.TEXT;
    private int wrappedFor = -1;
    private String lastLine = "";
    private int lastFor = -1;
    private double scroll;
    private boolean dragging;
    private double grabOffset;
    private boolean expandable;
    private boolean expanded;
    private Runnable onToggle = () -> {
    };
    private final int[] linkRect = new int[4];

    public ScrollText(Font font, Component narration) {
        super(0, 0, 100, 40, narration);
        this.font = font;
    }

    public void setText(Component text, int color) {
        this.text = text == null ? Component.empty() : text;
        this.color = color;
        wrappedFor = -1;
        lastFor = -1;
        scroll = 0;
    }

    /** Collapsed with a More link when the text is longer than the box (the pack page). */
    public void setExpandable(boolean expandable) {
        this.expandable = expandable;
        if (!expandable) expanded = false;
    }

    /** Called after More or Less changed the state (the page gives the box another height). */
    public void setOnToggle(Runnable onToggle) {
        this.onToggle = onToggle == null ? () -> {
        } : onToggle;
    }

    public boolean expanded() {
        return expanded;
    }

    public void setExpanded(boolean expanded) {
        this.expanded = expanded && expandable;
        scroll = 0;
    }

    /** The text needs more room than the box gives it (a More link shows while collapsed). */
    public boolean overflows() {
        wrap();
        return lines.size() > fitLines();
    }

    /** The text as set (tests). */
    public String textForTest() {
        return text.getString();
    }

    /** Lines the text takes at the current width (0 without text). */
    public int lineCount() {
        if (text.getString().isEmpty()) return 0;
        wrap();
        return lines.size();
    }

    private int textWidth() {
        return Math.max(10, width - Ui.SCROLLBAR_W - 6);
    }

    private void wrap() {
        if (wrappedFor == width) return;
        wrappedFor = width;
        lastFor = -1;
        lines.clear();
        plain.clear();
        int w = textWidth();
        lines.addAll(font.split(text, w));
        if (expandable) {
            for (FormattedText part : font.getSplitter().splitLines(text, w, Style.EMPTY)) plain.add(Mc.plain(part));
        }
    }

    private int fitLines() {
        return Math.max(1, (height + 1) / LINE_H);
    }

    private boolean collapsed() {
        return expandable && !expanded && lines.size() > fitLines();
    }

    /** Height the text scrolls in: the whole box, less the line kept for "Less" while expanded. */
    private int viewH() {
        return expandable && expanded ? Math.max(LINE_H, height - LINE_H) : height;
    }

    /** True while the text scrolls in the box (expanded, or a plain box that overflows). */
    private boolean scrolling() {
        return (!expandable || expanded) && contentH() > viewH();
    }

    private int contentH() {
        return lines.size() * LINE_H;
    }

    private int maxScroll() {
        return Math.max(0, contentH() - viewH());
    }

    private void setScroll(double value) {
        scroll = Math.max(0, Math.min(maxScroll(), value));
    }

    /**
     * The last line of a collapsed box: its own text cut so "... More" fits after it. It always
     * ends in "..." (the text goes on), never mid-sentence without a mark.
     */
    private String lastLine() {
        int k = fitLines() - 1;
        if (lastFor == k * 10000 + width) return lastLine;
        lastFor = k * 10000 + width;
        String s = k < plain.size() ? plain.get(k) : "";
        int room = textWidth() - font.width(" ") - font.width(MORE) - 2 - font.width(Ui.ELLIPSIS);
        String cut = font.plainSubstrByWidth(s, Math.max(0, room));
        // End on a whole word when one fits, and never on a space or a comma before the dots.
        if (cut.length() < s.length()) {
            int space = cut.lastIndexOf(' ');
            if (space > cut.length() / 2) cut = cut.substring(0, space);
        }
        cut = cut.replaceAll("[\\s,;:.\\-]+$", "");
        lastLine = cut + Ui.ELLIPSIS;
        return lastLine;
    }

    /** The toggle link's rectangle {x, y, w, h} in GUI pixels (one reused array), or null when none shows. */
    private int[] linkRect() {
        wrap();
        if (!expandable || !expanded && lines.size() <= fitLines()) return null;
        if (expanded) {
            // "Less" stays in view: right after the text, or on the box's last line while it scrolls.
            return rect(getX(), getY() + Math.min(contentH(), viewH()), font.width(LESS) + 2);
        }
        return rect(getX() + font.width(lastLine()) + font.width(" "), getY() + (fitLines() - 1) * LINE_H, font.width(MORE) + 2);
    }

    private int[] rect(int x, int y, int w) {
        linkRect[0] = x;
        linkRect[1] = y;
        linkRect[2] = w;
        linkRect[3] = LINE_H;
        return linkRect;
    }

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        wrap();
        setScroll(scroll);
        int x = getX();
        int y = getY();
        boolean collapsed = collapsed();
        int view = viewH();
        g.scissor(x, y, x + width, y + view);
        if (collapsed) {
            int k = fitLines() - 1;
            for (int i = 0; i < k; i++) g.text(lines.get(i), x, y + i * LINE_H, color, true);
            g.text(lastLine(), x, y + k * LINE_H, color, true);
        } else {
            int first = (int) (scroll / LINE_H);
            for (int i = first; i < lines.size(); i++) {
                int ly = y + i * LINE_H - (int) scroll;
                if (ly >= y + view) break;
                g.text(lines.get(i), x, ly, color, true);
            }
        }
        g.endScissor();
        int[] link = linkRect();
        if (link != null) {
            boolean hot = (mouseX >= link[0] && mouseX < link[0] + link[2] && mouseY >= link[1] && mouseY < link[1] + link[3]) || isFocused();
            Component label = expanded ? LESS : MORE;
            // A text link: gray, white with a 1 px underline on hover or focus.
            g.text(label, link[0], link[1], hot ? Theme.TEXT_PRIMARY : Theme.TEXT_SECONDARY, true);
            if (hot) g.fill(link[0], link[1] + 9, link[0] + font.width(label), link[1] + 10, Theme.TEXT_PRIMARY);
        }
        if (scrolling()) Ui.scrollbar(g, x + width - Ui.SCROLLBAR_W, y, view, scroll, contentH());
    }

    /** The More or Less link, and the bottom of the scroll bar while the text scrolls. */
    @Override
    public List<TestTarget> clickTargetsForTest() {
        List<TestTarget> out = new ArrayList<TestTarget>();
        wrap();
        if (!visible) return out;
        int[] link = linkRect();
        if (link != null) out.add(new TestTarget(expanded ? "description less" : "description more", link[0], link[1], link[2], link[3], expanded ? "collapse" : "expand"));
        if (scrolling()) {
            out.add(new TestTarget("description scroll bar", getX() + width - Ui.SCROLLBAR_W, getY() + viewH() - 7, Ui.SCROLLBAR_W, 6, "scroll"));
        }
        return out;
    }

    /** With focus Enter or Space opens and closes the text (More and Less); else the arrows scroll it. */
    @Override
    public TestTarget focusedTargetForTest() {
        wrap();
        if (!visible) return null;
        if (expandable && (expanded || overflows())) {
            return new TestTarget(expanded ? "description less" : "description more", getX(), getY(), width, viewH(), expanded ? "collapse" : "expand");
        }
        if (scrolling()) return new TestTarget("description (Down key)", getX(), getY(), width, viewH(), "keyDown:scroll");
        return null;
    }

    @Override
    public String stateForTest() {
        return (expanded ? "expanded" : "collapsed") + " scroll " + Math.round(scroll);
    }

    /** The cut last line of the collapsed box, or empty when the whole text shows (tests). */
    public String lastLineForTest() {
        wrap();
        return collapsed() ? lastLine() : "";
    }

    private boolean overBar(double mx, double my) {
        return scrolling() && mx >= getX() + width - Ui.SCROLLBAR_W && my < getY() + viewH();
    }

    private void toggle() {
        expanded = !expanded;
        scroll = 0;
        onToggle.run();
    }

    @Override
    protected boolean mouseDown(double x, double y, int button) {
        if (button != 0) return false;
        int[] link = linkRect();
        if (link != null && x >= link[0] && x < link[0] + link[2] && y >= link[1] && y < link[1] + link[3]) {
            click();
            toggle();
            return true;
        }
        if (!overBar(x, y)) return false;
        int view = viewH();
        double top = Ui.scrollerTop(getY(), view, scroll, contentH());
        int scrollerH = Math.max(32, Math.min(view - 8, (int) ((long) view * view / Math.max(1, contentH()))));
        grabOffset = (y >= top && y < top + scrollerH) ? y - top : scrollerH / 2.0;
        dragging = true;
        setScroll(Ui.scrollForDrag(y, getY(), view, contentH(), grabOffset));
        return true;
    }

    @Override
    protected boolean mouseDrag(double x, double y, int button, double dx, double dy) {
        if (!dragging) return false;
        setScroll(Ui.scrollForDrag(y, getY(), viewH(), contentH(), grabOffset));
        return true;
    }

    @Override
    protected boolean mouseUp(double x, double y, int button) {
        boolean was = dragging;
        dragging = false;
        return was;
    }

    @Override
    protected boolean wheel(double x, double y, double amount) {
        if (!scrolling()) return false;
        setScroll(scroll - amount * LINE_H * 3);
        return true;
    }

    @Override
    protected boolean key(int key, int modifiers) {
        if (expandable && Keys.isActivate(key) && (expanded || overflows())) {
            click();
            toggle();
            return true;
        }
        if (!scrolling()) return false;
        int view = viewH();
        if (key == Keys.DOWN) setScroll(scroll + LINE_H);
        else if (key == Keys.UP) setScroll(scroll - LINE_H);
        else if (key == Keys.PAGE_DOWN) setScroll(scroll + view - LINE_H);
        else if (key == Keys.PAGE_UP) setScroll(scroll - view + LINE_H);
        else if (key == Keys.HOME) setScroll(0);
        else if (key == Keys.END) setScroll(maxScroll());
        else return false;
        return true;
    }

    /** Focusable only when there is something to do (scroll, or More and Less). */
    @Override
    public net.minecraft.client.gui.ComponentPath nextFocusPath(net.minecraft.client.gui.navigation.FocusNavigationEvent event) {
        wrap();
        return scrolling() || (expandable && (expanded || overflows())) ? super.nextFocusPath(event) : null;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, text);
        if (expandable && !expanded && overflows()) output.add(NarratedElementType.USAGE, Component.translatable("packs.pack.more.usage"));
    }
}
