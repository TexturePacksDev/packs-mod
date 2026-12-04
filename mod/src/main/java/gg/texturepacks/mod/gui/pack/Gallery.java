package gg.texturepacks.mod.gui.pack;

import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.gui.Theme;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import gg.texturepacks.mod.gui.tex.Textures;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Screenshot gallery (P2): one large picture and, right under it, a strip of equal thumbnails
 * whose outer edges line up with the picture's. Up to four thumbnails share the width; with more
 * the strip scrolls sideways (wheel or drag) and shows part of the next one at the edge. Square
 * corners, no frames: a click on a thumbnail shows it (a 1 px white outline marks the selected
 * thumbnail, the others are slightly dimmed), a click on the picture shows the next (its left edge
 * the previous; carousel arrows appear there on hover, none back on the first picture and none
 * forward on the last), Left and Right step while the gallery has focus. A dark tag in the
 * picture's corner counts "1 / 3". A pack without screenshots gets {@link #layoutIconBox}: a small
 * square with the pack's icon.
 * <p>
 * Every thumbnail is asked for at on-screen priority the moment the screenshots are known, kept
 * alive while the page is open (also those scrolled out of the strip), and the big picture shows
 * its own thumbnail until the large file is uploaded. A screenshot whose picture can never load
 * (missing on the server, or not a picture) leaves the gallery instead of leaving an empty tile.
 * A slow or flaky link never removes one: its placeholder stays and the picture is asked for
 * again until it comes (2.5 s, 5 s, 10 s, then every 15 s). While it waits for the next try the
 * tile shows the pack's icon on the dark no-picture tile, so it reads as loading, not as broken.
 * <p>
 * Widths come from {@link #snap}: four thumbnails and their three gaps fill the strip to the
 * pixel, so the strip's outer edges are the picture's. Two or three thumbnails sit centred.
 */
public final class Gallery extends PacksWidget {
    /** Space between the picture and the strip, and between thumbnails. */
    public static final int GAP = 4;
    /** Thumbnails that share the strip width when they all fit. */
    public static final int PER_ROW = 4;
    /** The picture's edge zones that step back (left) or forward (right), where the arrows show. */
    private static final int ARROW_ZONE = 28;
    private static final int ARROW_W = 14;
    private static final int ARROW_H = 22;
    /** Dims the thumbnails that are not selected (nor hovered), so the selected one reads first. */
    private static final int THUMB_DIM = 0x40000000;

    private final List<Catalog.Screenshot> shots = new ArrayList<Catalog.Screenshot>();
    private String fallbackThumb;
    private String icon;
    private int index;
    private int imageH;
    private int stripH;
    /** Laid out as the small icon box of a pack without screenshots. */
    private boolean iconBox;
    private double stripScroll;
    private boolean dragging;
    private double dragFrom;
    private double dragScrollFrom;
    private Runnable onChange = () -> {
    };
    /** The "1 / 3" counter, rebuilt only when the position or the count changes. */
    private String counter = "";
    private int counterFor = -1;
    /** Screenshots left out because their picture could not be had (tests, logs). */
    private int dropped;

    public Gallery() {
        super(0, 0, 100, 100, Component.translatable("packs.pack.gallery"));
    }

    public void setFallback(String thumbUrl) {
        this.fallbackThumb = thumbUrl;
    }

    /** The pack icon, shown centred on a dark tile when the pack has no picture at all. */
    public void setIcon(String iconUrl) {
        this.icon = iconUrl;
    }

    /**
     * The pack's screenshots. Every thumbnail is requested at once at on-screen priority (not
     * when it scrolls into the strip), so none of them is still loading when the player looks.
     */
    public void setShots(List<Catalog.Screenshot> list) {
        shots.clear();
        if (list != null) {
            for (Catalog.Screenshot s : list) {
                if (s != null && s.best() != null) shots.add(s);
            }
        }
        if (index >= shots.size()) index = 0;
        Textures textures = Textures.get();
        for (Catalog.Screenshot s : shots) textures.get(s.small(), PacksExecutors.PRIORITY_VISIBLE, true);
        if (!shots.isEmpty()) textures.get(shots.get(index).best(), PacksExecutors.PRIORITY_VISIBLE, true);
        clampScroll();
        onChange.run();
    }

    public void setOnChange(Runnable onChange) {
        this.onChange = onChange;
    }

    public int count() {
        return shots.size();
    }

    public int index() {
        return index;
    }

    /** Screenshots left out because their picture could not be had. */
    public int dropped() {
        return dropped;
    }

    // ------------------------------------------------------------------ geometry

    /** Lays the gallery out at a width; its height follows (16:9 plus the strip when {@code strip}). */
    public void layout(int x, int y, int w, boolean strip) {
        iconBox = false;
        setX(x);
        setY(y);
        setWidth(w);
        imageH = w * 9 / 16;
        stripH = strip ? stripHeight(w) : 0;
        setHeight(imageH + (strip ? GAP + stripH : 0));
        clampScroll();
    }

    /** Lays the gallery out as a square {@code size} box with the pack's icon (no screenshots). */
    public void layoutIconBox(int x, int y, int size) {
        iconBox = true;
        setX(x);
        setY(y);
        setWidth(size);
        setHeight(size);
        imageH = size;
        stripH = 0;
        clampScroll();
    }

    /** The strip's height at a gallery width: one 16:9 thumbnail of four across. */
    public static int stripHeight(int w) {
        return Math.max(12, thumbWidth(w, PER_ROW) * 9 / 16);
    }

    public static int heightFor(int w, boolean strip) {
        return w * 9 / 16 + (strip ? GAP + stripHeight(w) : 0);
    }

    /** The widest gallery whose height (with or without the strip) fits {@code h}, snapped. */
    public static int widthFor(int h, boolean strip) {
        int w = Math.max(16, h * 16 / 9);
        while (w > 16 && heightFor(w, strip) > h) w--;
        return snap(w, strip);
    }

    /**
     * The widest width up to {@code w} at which four equal thumbnails and their gaps fill the
     * strip exactly (no leftover pixels at the right edge).
     */
    public static int snap(int w, boolean strip) {
        if (!strip || w <= (PER_ROW - 1) * GAP + PER_ROW * 8) return w;
        return w - (w - (PER_ROW - 1) * GAP) % PER_ROW;
    }

    private static int thumbWidth(int w, int across) {
        return Math.max(8, (w - (across - 1) * GAP) / across);
    }

    public int imageHeight() {
        return imageH;
    }

    public int stripY() {
        return getY() + imageH + GAP;
    }

    public boolean hasStrip() {
        return stripH > 0;
    }

    /** True when the strip is drawn: there is room for it and more than one screenshot. */
    private boolean stripShown() {
        return stripH > 0 && shots.size() > 1;
    }

    /**
     * Thumbnail width: 2-4 shots fill the full gallery width flush edge-to-edge; with more than
     * four, four and a half are visible so the cut one at the edge says the strip goes on.
     */
    private int tw() {
        int n = shots.size();
        if (n > PER_ROW) return Math.max(8, (width - PER_ROW * GAP) * 2 / (2 * PER_ROW + 1));
        int across = Math.max(2, Math.min(PER_ROW, n));
        return thumbWidth(width, across);
    }

    private int thumbW(int i) {
        int n = shots.size();
        int base = tw();
        if (n >= 2 && n <= PER_ROW && i == n - 1) {
            return Math.max(base, width - (n - 1) * (base + GAP));
        }
        return base;
    }

    private int contentW() {
        int n = shots.size();
        if (n <= 0) return 0;
        if (n >= 2 && n <= PER_ROW) return width;
        return n * tw() + (n - 1) * GAP;
    }

    private double maxScroll() {
        return Math.max(0, contentW() - width);
    }

    private void clampScroll() {
        stripScroll = Math.max(0, Math.min(maxScroll(), stripScroll));
    }

    /** True when the strip holds more than it shows (it scrolls). */
    public boolean stripScrolls() {
        return stripShown() && maxScroll() > 0;
    }

    public double stripScroll() {
        return stripScroll;
    }

    public void setStripScroll(double value) {
        stripScroll = value;
        clampScroll();
    }

    private int thumbX(int i) {
        return getX() + lead() + i * (tw() + GAP) - (int) Math.round(stripScroll);
    }

    /** Strip starts flush with the main picture's left edge. */
    private int lead() {
        return 0;
    }

    /** Scrolls the strip so the selected thumbnail is fully in view. */
    private void reveal(int i) {
        if (!stripShown()) return;
        int left = i * (tw() + GAP);
        int right = left + tw();
        if (left < stripScroll) stripScroll = left;
        else if (right > stripScroll + width) stripScroll = right - width;
        clampScroll();
    }

    // ------------------------------------------------------------------ selection

    public void step(int delta) {
        if (shots.size() < 2) return;
        index = (index + delta + shots.size()) % shots.size();
        reveal(index);
        onChange.run();
    }

    public void select(int i) {
        if (i >= 0 && i < shots.size() && i != index) {
            index = i;
            reveal(index);
            onChange.run();
        }
    }

    /**
     * Leaves out screenshots whose picture can never be had: the thumbnail and the large file
     * both gone (one gone is fine, the other stands in). Render thread, from {@link #draw}.
     */
    private void prune() {
        Textures textures = Textures.get();
        for (int i = shots.size() - 1; i >= 0; i--) {
            Catalog.Screenshot s = shots.get(i);
            Textures.Tex small = textures.get(s.small(), PacksExecutors.PRIORITY_VISIBLE, true);
            if (small == null || !small.gone()) continue;
            if (s.best() != null && !s.best().equals(s.small())) {
                Textures.Tex big = textures.get(s.best(), PacksExecutors.PRIORITY_VISIBLE, true);
                if (big != null && !big.gone()) continue;
            }
            shots.remove(i);
            dropped++;
            if (index > i || index >= shots.size()) index = Math.max(0, index - 1);
            clampScroll();
            onChange.run();
        }
    }

    // ------------------------------------------------------------------ input

    /** The picture and the strip count as the gallery (not the gap between them). */
    @Override
    public boolean isMouseOver(double mx, double my) {
        if (!visible || mx < getX() || mx >= getX() + width || my < getY()) return false;
        if (my < getY() + imageH) return true;
        if (!stripShown()) return false;
        int sy = stripY();
        return my >= sy && my < sy + stripH;
    }

    private int thumbAt(double mx, double my) {
        if (!stripShown()) return -1;
        int sy = stripY();
        if (my < sy || my >= sy + stripH || mx < getX() || mx >= getX() + width) return -1;
        int tw = tw();
        for (int i = 0; i < shots.size(); i++) {
            int tx = thumbX(i);
            if (mx >= tx && mx < tx + tw) return i;
        }
        return -1;
    }

    @Override
    protected boolean mouseDown(double mx, double my, int button) {
        if (button != 0) return false;
        if (my < getY() + imageH) {
            if (shots.size() < 2) return false;
            click();
            // The left edge (its arrow) steps back, past the first picture; anywhere else advances.
            boolean leftArrow = index > 0 && mx < getX() + ARROW_ZONE;
            step(leftArrow ? -1 : 1);
            return true;
        }
        int t = thumbAt(mx, my);
        if (t < 0) return false;
        if (stripScrolls()) {
            dragging = true;
            dragFrom = mx;
            dragScrollFrom = stripScroll;
        }
        click();
        if (t == index) reveal(t);
        else select(t);
        return true;
    }

    @Override
    protected boolean mouseDrag(double mx, double my, int button, double dx, double dy) {
        if (!dragging) return false;
        stripScroll = dragScrollFrom - (mx - dragFrom);
        clampScroll();
        return true;
    }

    @Override
    protected boolean mouseUp(double mx, double my, int button) {
        boolean was = dragging;
        dragging = false;
        return was;
    }

    @Override
    protected boolean wheel(double mx, double my, double amount) {
        if (!stripScrolls() || my < stripY()) return false;
        stripScroll -= amount * (tw() + GAP) / 2.0;
        clampScroll();
        return true;
    }

    @Override
    protected boolean key(int key, int modifiers) {
        if (key == Keys.LEFT) {
            step(-1);
            return shots.size() > 1;
        }
        if (key == Keys.RIGHT) {
            step(1);
            return shots.size() > 1;
        }
        return false;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        prune();
        long now = System.currentTimeMillis();
        int x = getX();
        int y = getY();
        drawMain(g, x, y, width, imageH, now);
        int n = shots.size();
        if (n > 1) {
            boolean hotImage = mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + imageH;
            if (hotImage) {
                // Only the ways there are to go: no back arrow on the first picture, no forward on the last.
                int ay = y + (imageH - ARROW_H) / 2;
                boolean back = index > 0;
                boolean backHot = back && mouseX < x + ARROW_ZONE;
                if (back) Theme.arrowButton(g, x + 4, ay, ARROW_W, ARROW_H, -1, backHot);
                if (index < n - 1) Theme.arrowButton(g, x + width - 4 - ARROW_W, ay, ARROW_W, ARROW_H, 1, !backHot);
            }
            int key = index * 1000 + n;
            if (key != counterFor) {
                counterFor = key;
                counter = (index + 1) + " / " + n;
            }
            int bw = Theme.badgeWidth(g.font(), counter);
            Theme.tag(g, x + width - bw - 4, y + imageH - 15, counter, Theme.TEXT_PRIMARY);
        }
        Textures textures = Textures.get();
        // The neighbours' large files load early, so the next click is instant.
        if (n > 1) {
            textures.prefetch(shots.get((index + 1) % n).best(), true);
            textures.prefetch(shots.get((index - 1 + n) % n).best(), true);
        }
        if (!stripShown()) {
            // Without a strip the thumbnails still load, ready for a wider window.
            for (Catalog.Screenshot s : shots) textures.get(s.small(), PacksExecutors.PRIORITY_VISIBLE, true);
            return;
        }
        int sy = stripY();
        int hover = thumbAt(mouseX, mouseY);
        g.scissor(x, sy, x + width, sy + stripH);
        for (int i = 0; i < n; i++) {
            Catalog.Screenshot s = shots.get(i);
            int tx = thumbX(i);
            int cw = thumbW(i);
            if (tx + cw <= x || tx >= x + width) {
                textures.get(s.small(), PacksExecutors.PRIORITY_VISIBLE, true);
                continue;
            }
            drawThumb(g, s, tx, sy, cw, stripH, now);
            if (i == index) g.outline(tx, sy, cw, stripH, Theme.BORDER_HOVER);
            else if (i == hover) g.outline(tx, sy, cw, stripH, Theme.TEXT_SECONDARY);
            else g.fill(tx, sy, tx + cw, sy + stripH, THUMB_DIM);
        }
        g.endScissor();
    }

    private void drawMain(Gfx g, int x, int y, int w, int h, long now) {
        Textures textures = Textures.get();
        if (iconBox) {
            // The pack's icon (64 px in the usual box) on the dark no-picture tile.
            Ui.noPicture(g, icon, PacksExecutors.PRIORITY_VISIBLE, x, y, w, h, now);
            return;
        }
        if (shots.isEmpty()) {
            Textures.Tex thumb = fallbackThumb == null ? null : textures.get(fallbackThumb, PacksExecutors.PRIORITY_VISIBLE, true);
            if (thumb != null && thumb.ready()) Ui.cover(g, thumb, x, y, w, h, now);
            else if (thumb == null || thumb.failed()) Ui.noPicture(g, icon, PacksExecutors.PRIORITY_VISIBLE, x, y, w, h, now);
            else g.fill(x, y, x + w, y + h, Theme.PLACEHOLDER);
            return;
        }
        Catalog.Screenshot s = shots.get(index);
        Textures.Tex big = textures.get(s.best(), PacksExecutors.PRIORITY_VISIBLE, true);
        boolean bigDone = big != null && big.ready() && big.alpha(now, Ui.reduceMotion()) >= 1f;
        if (!bigDone) {
            // The thumbnail of the same picture (already loading for the strip) stands in until the
            // large file is uploaded, and stays under it while it fades in (no dark flash); for the
            // first picture the card's thumbnail, usually in memory already.
            Textures.Tex small = textures.get(s.small(), PacksExecutors.PRIORITY_VISIBLE, true);
            Textures.Tex card = index == 0 && fallbackThumb != null ? textures.get(fallbackThumb, PacksExecutors.PRIORITY_VISIBLE, true) : null;
            if (small != null && small.ready()) Ui.cover(g, small, x, y, w, h, now);
            else if (card != null && card.ready()) Ui.cover(g, card, x, y, w, h, now);
            else if (big != null && big.failed()) Ui.noPicture(g, icon, PacksExecutors.PRIORITY_VISIBLE, x, y, w, h, now);
            else g.fill(x, y, x + w, y + h, Theme.PLACEHOLDER);
        }
        if (big != null && big.ready()) Ui.cover(g, big, x, y, w, h, now);
    }

    private void drawThumb(Gfx g, Catalog.Screenshot s, int x, int y, int w, int h, long now) {
        Textures textures = Textures.get();
        Textures.Tex small = textures.get(s.small(), PacksExecutors.PRIORITY_VISIBLE, true);
        if (small != null && small.ready()) {
            Ui.cover(g, small, x, y, w, h, now);
        } else if (small != null && small.failed()) {
            // The large file stands in while the thumbnail cannot load (or waits for its next try).
            Textures.Tex big = textures.get(s.best(), PacksExecutors.PRIORITY_VISIBLE, true);
            if (big != null && big.ready()) Ui.cover(g, big, x, y, w, h, now);
            else Ui.noPicture(g, icon, PacksExecutors.PRIORITY_VISIBLE, x, y, w, h, now);
        } else {
            g.fill(x, y, x + w, y + h, Theme.PLACEHOLDER);
        }
    }

    // ------------------------------------------------------------------ tests

    @Override
    public List<TestTarget> clickTargetsForTest() {
        List<TestTarget> out = new ArrayList<TestTarget>();
        if (!visible || shots.size() < 2) return out;
        out.add(new TestTarget("gallery picture", getX(), getY(), width, imageH, "gallery:" + ((index + 1) % shots.size())));
        if (stripShown()) {
            int tw = tw();
            for (int i = 0; i < shots.size(); i++) {
                int tx = thumbX(i);
                if (i == index || tx < getX() || tx + tw > getX() + width) continue;
                out.add(new TestTarget("gallery thumbnail " + (i + 1), tx, stripY(), tw, stripH, "gallery:" + i));
            }
        }
        return out;
    }

    /** With focus the arrow keys step through the screenshots (Right shows the next). */
    @Override
    public TestTarget focusedTargetForTest() {
        if (!visible || shots.size() < 2) return null;
        return new TestTarget("gallery (Right key)", getX(), getY(), width, imageH, "keyRight:gallery:" + ((index + 1) % shots.size()));
    }

    @Override
    public String stateForTest() {
        return "shot " + index + " strip " + Math.round(stripScroll);
    }

    /** The thumbnail rectangles {x, y, w, h} as drawn now, scrolled ones included (tests). */
    public List<int[]> thumbRectsForTest() {
        List<int[]> out = new ArrayList<int[]>();
        if (!stripShown()) return out;
        for (int i = 0; i < shots.size(); i++) out.add(new int[]{thumbX(i), stripY(), tw(), stripH});
        return out;
    }

    /** Per thumbnail: milliseconds from request to upload, -1 while not drawn yet, -2 when gone (tests, logs). */
    public long[] thumbLoadMillisForTest() {
        long[] out = new long[shots.size()];
        for (int i = 0; i < shots.size(); i++) {
            Textures.Tex t = Textures.get().get(shots.get(i).small(), PacksExecutors.PRIORITY_VISIBLE, true);
            out[i] = t == null ? -1 : t.gone() ? -2 : t.loadMillis();
        }
        return out;
    }

    /** Per thumbnail: failed answers in a row so far (tests: the flaky link). */
    public int[] thumbFailuresForTest() {
        int[] out = new int[shots.size()];
        for (int i = 0; i < shots.size(); i++) {
            Textures.Tex t = Textures.get().get(shots.get(i).small(), PacksExecutors.PRIORITY_VISIBLE, true);
            out[i] = t == null ? 0 : t.failures();
        }
        return out;
    }

    /** Replaces the screenshots (tests: a long strip). */
    public void setShotsForTest(List<Catalog.Screenshot> list) {
        setShots(list);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, shots.isEmpty()
                ? getMessage()
                : Component.translatable("packs.pack.gallery.position", index + 1, shots.size()));
        if (shots.size() > 1) output.add(NarratedElementType.USAGE, Component.translatable("packs.pack.gallery.usage"));
    }
}
