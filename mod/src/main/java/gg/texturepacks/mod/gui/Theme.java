package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.gui.compat.Gfx;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.Locale;

/**
 * The Packs look: Minecraft's own. Vanilla menu background, vanilla separators and sprite
 * buttons, square corners, white and vanilla-gray text, Minecraft green for the one main action
 * and gold for Pack Enthusiasts. Every colour the UI draws lives here.
 */
public final class Theme {
    // ---- Backdrops (vanilla menu background does the work; these stay transparent)
    public static final int BACKDROP_TOP = 0x00000000;
    public static final int BACKDROP_BOTTOM = 0x00000000;
    public static final int BACKDROP_GLOW_TOP = 0x00000000;
    /** Dims the page behind a popup. */
    public static final int MODAL_SCRIM = 0x99000000;

    // ---- Surfaces
    public static final int HEADER_TOP = 0x00000000;
    public static final int HEADER_BOTTOM = 0x00000000;
    public static final int FOOTER_TOP = 0x00000000;
    public static final int FOOTER_BOTTOM = 0x00000000;

    /** Card info strip under the picture. */
    public static final int STRIP = 0xA6000000;
    public static final int STRIP_HOT = 0xC0000000;
    public static final int CARD_TOP = STRIP;
    public static final int CARD_BOTTOM = STRIP;
    public static final int CARD_HOVER_TOP = STRIP_HOT;
    public static final int CARD_HOVER_BOTTOM = STRIP_HOT;

    /** In-page grouped block (account profile, settings groups). */
    public static final int PANEL = 0xC0101010;
    /** Popup panel and its 1 px border. */
    public static final int MODAL = 0xFF161616;
    public static final int MODAL_BORDER = 0xFF3F3F3F;
    public static final int MODAL_TOP = MODAL;
    public static final int MODAL_BOTTOM = MODAL;

    /** Small dark tag on pictures ("16x", "#1"). */
    public static final int TAG = 0x99000000;

    public static final int WELL_BG = 0x80000000;
    public static final int WELL_HOVER = 0xA0000000;
    public static final int WELL_BORDER = 0xFF555555;
    public static final int WELL_BORDER_HOT = 0xFFFFFFFF;

    // ---- Lines
    public static final int BORDER_SUBTLE = 0x00000000;
    public static final int BORDER_DEFAULT = 0xFF3F3F3F;
    /** Hover and keyboard focus: a 1 px white frame, as vanilla lists select. */
    public static final int BORDER_HOVER = 0xFFFFFFFF;
    public static final int SPECULAR_TOP = 0x00000000;
    public static final int DIVIDER = 0x33FFFFFF;

    // ---- Accent: white focus, yellow selection (vanilla's highlight colours). Never blue.
    public static final int ACCENT = 0xFFFFFFFF;
    public static final int ACCENT_BRIGHT = 0xFFFFFF55;
    public static final int YELLOW = 0xFFFFFF55;
    public static final int ACCENT_TOP = 0xFF3C8527;
    public static final int ACCENT_BOTTOM = 0xFF3C8527;
    public static final int ACCENT_HOVER_TOP = 0xFF4C9F33;
    public static final int ACCENT_HOVER_BOTTOM = 0xFF4C9F33;
    public static final int ACCENT_SOFT = 0x00000000;
    public static final int ACCENT_SOFT_HOT = 0x00000000;
    public static final int ACCENT_BORDER = 0xFFFFFFFF;

    // ---- Minecraft green primary action (Get, Apply, Update)
    public static final int GREEN_FACE = 0xFF3C8527;
    public static final int GREEN_FACE_HOT = 0xFF4C9F33;
    public static final int GREEN_LIGHT = 0xFF52A535;
    public static final int GREEN_LIGHT_HOT = 0xFF6CC349;
    public static final int GREEN_SHADE = 0xFF1D4D13;
    public static final int CTA_TOP = GREEN_FACE;
    public static final int CTA_BOTTOM = GREEN_FACE;
    public static final int CTA_HOVER_TOP = GREEN_FACE_HOT;
    public static final int CTA_HOVER_BOTTOM = GREEN_FACE_HOT;
    public static final int CTA_BORDER = 0xFF000000;
    public static final int CTA_SPECULAR = GREEN_LIGHT;

    // ---- Kept for callers; vanilla sprites draw buttons now
    public static final int BTN_TOP = 0x00000000;
    public static final int BTN_BOTTOM = 0x00000000;
    public static final int BTN_HOVER_TOP = 0x00000000;
    public static final int BTN_HOVER_BOTTOM = 0x00000000;
    public static final int BTN_DISABLED_BG = 0x00000000;
    public static final int BTN_DISABLED_BORDER = 0x00000000;

    // ---- Semantic text colours (vanilla chat colours)
    public static final int SUCCESS_BG = 0x00000000;
    public static final int SUCCESS_BORDER = 0x00000000;
    public static final int SUCCESS_TEXT = 0xFF55FF55;
    public static final int GREEN = 0xFF55FF55;

    public static final int DANGER_TOP = 0x00000000;
    public static final int DANGER_BOTTOM = 0x00000000;
    public static final int DANGER_HOVER_TOP = 0x00000000;
    public static final int DANGER_HOVER_BOTTOM = 0x00000000;
    public static final int DANGER_BORDER = 0x00000000;
    public static final int DANGER_TEXT = 0xFFFF5555;
    public static final int RED = 0xFFFF5555;

    public static final int GOLD = 0xFFFFAA00;
    public static final int GOLD_BRIGHT = 0xFFFFAA00;
    public static final int GOLD_SOFT = 0x00000000;
    public static final int GOLD_BORDER = 0xFFFFAA00;

    public static final int ROSE = 0xFFFF5555;
    public static final int ROSE_SOFT = 0x00000000;
    public static final int ROSE_BORDER = 0x00000000;

    // ---- Typography
    public static final int TEXT_PRIMARY = 0xFFFFFFFF;
    public static final int TEXT_BODY = 0xFFE0E0E0;
    public static final int TEXT_SECONDARY = 0xFFA0A0A0;
    public static final int TEXT_MUTED = 0xFF808080;

    // ---- Progress bars
    public static final int TRACK = 0xFF2A2A2A;

    /** Flat tile while a picture loads (never a spinner or shimmer). */
    public static final int PLACEHOLDER = 0x55000000;

    // ---- Vanilla textures
    private static final Identifier HEADER_SEPARATOR = Identifier.withDefaultNamespace("textures/gui/header_separator.png");
    private static final Identifier FOOTER_SEPARATOR = Identifier.withDefaultNamespace("textures/gui/footer_separator.png");
    private static final Identifier INWORLD_HEADER_SEPARATOR = Identifier.withDefaultNamespace("textures/gui/inworld_header_separator.png");
    private static final Identifier INWORLD_FOOTER_SEPARATOR = Identifier.withDefaultNamespace("textures/gui/inworld_footer_separator.png");

    private Theme() {
    }

    // ------------------------------------------------------------------ chrome

    /** Nothing: screens draw vanilla's menu background, so the world or panorama stays visible. */
    public static void backdrop(Gfx g, int w, int h) {
    }

    /** Vanilla header separator along the bottom of a header {@code h} tall. */
    public static void headerBar(Gfx g, int w, int h) {
        headerSeparator(g, 0, h, w);
    }

    /** Vanilla footer separator along the top of a footer starting at {@code y}. */
    public static void footerBar(Gfx g, int y, int w, int h) {
        footerSeparator(g, 0, y, w);
    }

    public static void headerSeparator(Gfx g, int x, int y, int w) {
        g.tiled(inWorld() ? INWORLD_HEADER_SEPARATOR : HEADER_SEPARATOR, x, y - 2, 0f, 0f, w, 2, 32, 2);
    }

    public static void footerSeparator(Gfx g, int x, int y, int w) {
        g.tiled(inWorld() ? INWORLD_FOOTER_SEPARATOR : FOOTER_SEPARATOR, x, y, 0f, 0f, w, 2, 32, 2);
    }

    private static boolean inWorld() {
        Minecraft mc = Minecraft.getInstance();
        return mc != null && mc.level != null;
    }

    /** Popup panel: flat dark gray with a 1 px gray border, square. The caller dims the page. */
    public static void modalSurface(Gfx g, int x, int y, int w, int h, int radius) {
        g.fill(x, y, x + w, y + h, MODAL);
        g.outline(x, y, w, h, MODAL_BORDER);
    }

    /** Popup title: 1.5x white with shadow. */
    public static void modalTitle(Gfx g, int x, int y, Component text) {
        g.scaledText(text, x, y, 1.5f, TEXT_PRIMARY);
    }

    /** Width of {@link #downloadIcon}. */
    public static final int DOWNLOAD_ICON_W = 7;

    /**
     * The website's download icon as pixels: an arrow dropping into a tray, 7 x 7 px with the
     * font's shadow. Pass the y of the text it sits beside; it lines up with the digits. Returns
     * its width.
     */
    public static int downloadIcon(Gfx g, int x, int y, int color) {
        int shadow = (color & 0xFF000000) | ((color & 0xFCFCFC) >> 2);
        downloadPixels(g, x + 1, y + 1, shadow);
        downloadPixels(g, x, y, color);
        return DOWNLOAD_ICON_W;
    }

    private static void downloadPixels(Gfx g, int x, int y, int c) {
        g.fill(x + 3, y, x + 4, y + 5, c);         // stem down to the tip
        g.fill(x + 1, y + 2, x + 2, y + 3, c);     // arrow head
        g.fill(x + 5, y + 2, x + 6, y + 3, c);
        g.fill(x + 2, y + 3, x + 3, y + 4, c);
        g.fill(x + 4, y + 3, x + 5, y + 4, c);
        g.fill(x, y + 4, x + 1, y + 6, c);         // tray
        g.fill(x + 6, y + 4, x + 7, y + 6, c);
        g.fill(x + 1, y + 6, x + 6, y + 7, c);
    }

    /** In-page group block. */
    public static void panel(Gfx g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, PANEL);
    }

    /** 1 px white frame just outside a rectangle (hover and focus). */
    public static void hoverFrame(Gfx g, int x, int y, int w, int h) {
        g.outline(x - 1, y - 1, w + 2, h + 2, BORDER_HOVER);
    }

    /** Section label: UPPERCASE white with shadow (pass it upper-cased to avoid a copy). Returns its width. */
    public static int sectionTitle(Gfx g, int x, int y, String text) {
        String up = text == null ? "" : text.toUpperCase(Locale.ROOT);
        g.text(up, x, y, TEXT_PRIMARY, true);
        return g.font().width(up);
    }

    // ------------------------------------------------------------------ buttons

    /** Every Packs button face. */
    public static void button(Gfx g, int x, int y, int w, int h, Component label,
                              boolean hot, boolean active, Style style) {
        switch (style) {
            case PRIMARY_GREEN:
            case ACCENT_BLUE:
                if (!active) {
                    vanillaButton(g, x, y, w, h, label, false, false, TEXT_SECONDARY);
                } else {
                    greenButton(g, x, y, w, h, label, hot);
                }
                break;
            case DANGER:
            case DANGER_GHOST:
                vanillaButton(g, x, y, w, h, label, hot, active, hot ? 0xFFFF7777 : RED);
                break;
            case GOLD:
                vanillaButton(g, x, y, w, h, label, hot, active, hot ? YELLOW : GOLD);
                break;
            case GHOST:
                link(g, x, y, w, h, label, hot && active, active ? TEXT_SECONDARY : TEXT_MUTED);
                break;
            case NAV_ACTIVE:
                link(g, x, y, w, h, label, false, TEXT_PRIMARY);
                break;
            case SECONDARY:
            default:
                vanillaButton(g, x, y, w, h, label, hot, active, TEXT_PRIMARY);
                break;
        }
    }

    public enum Style {
        SECONDARY, PRIMARY_GREEN, ACCENT_BLUE, DANGER, DANGER_GHOST, GOLD, GHOST, NAV_ACTIVE
    }

    /** Vanilla stone button sprite with a centred label. */
    public static void vanillaButton(Gfx g, int x, int y, int w, int h, Component label, boolean hot, boolean active, int color) {
        g.sprite(!active ? Ui.BUTTON_OFF : (hot ? Ui.BUTTON_HOT : Ui.BUTTON), x, y, w, h);
        drawCenteredLabel(g, label, x, y, w, h, active ? color : TEXT_SECONDARY);
    }

    /** Minecraft green button: flat face, light top edge, dark bottom edge, black outline. */
    public static void greenButton(Gfx g, int x, int y, int w, int h, Component label, boolean hot) {
        g.fill(x, y, x + w, y + h, 0xFF000000);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, hot ? GREEN_FACE_HOT : GREEN_FACE);
        g.fill(x + 1, y + 1, x + w - 1, y + 2, hot ? GREEN_LIGHT_HOT : GREEN_LIGHT);
        g.fill(x + 1, y + h - 3, x + w - 1, y + h - 1, GREEN_SHADE);
        if (hot) g.outline(x, y, w, h, 0xFFFFFFFF);
        drawCenteredLabel(g, label, x, y - 1, w, h, TEXT_PRIMARY);
    }

    /** Text-only link: label in {@code color}; hover turns it white with a 1 px underline. */
    public static void link(Gfx g, int x, int y, int w, int h, Component label, boolean hot, int color) {
        if (label == null) return;
        int room = Math.max(8, w - 4);
        int tw = g.font().width(label);
        int ty = y + (h - 8) / 2;
        int tx;
        if (tw <= room) {
            tx = x + (w - tw) / 2;
            g.text(label, tx, ty, hot ? TEXT_PRIMARY : color, true);
        } else {
            String text = Ui.trim(g.font(), label.getString(), room);
            tw = g.font().width(text);
            tx = x + (w - tw) / 2;
            g.text(text, tx, ty, hot ? TEXT_PRIMARY : color, true);
        }
        if (hot) g.fill(tx, ty + 9, tx + tw, ty + 10, TEXT_PRIMARY);
    }

    /** Square "x" close button. */
    public static void closeButton(Gfx g, int x, int y, int size, boolean hot) {
        g.fill(x, y, x + size, y + size, 0xFF2A2A2A);
        g.outline(x, y, size, size, hot ? TEXT_PRIMARY : 0xFF555555);
        // A pixel "x" centred in the box
        int c = size / 2;
        int r = Math.max(2, size / 4);
        int color = hot ? TEXT_PRIMARY : TEXT_SECONDARY;
        for (int i = -r; i <= r; i++) {
            g.fill(x + c + i - 1, y + c + i - 1, x + c + i, y + c + i, color);
            g.fill(x + c + i - 1, y + c - i - 1, x + c + i, y + c - i, color);
        }
    }

    /** Carousel arrow: dark square with a white pixel triangle; {@code dir} -1 left, 1 right. */
    public static void arrowButton(Gfx g, int x, int y, int w, int h, int dir, boolean hot) {
        g.fill(x, y, x + w, y + h, hot ? 0xDD000000 : 0xAA000000);
        if (hot) g.outline(x, y, w, h, TEXT_PRIMARY);
        int rows = 4;
        int cx = x + w / 2;
        int cy = y + h / 2;
        for (int i = 0; i < rows; i++) {
            int len = (rows - i) * 2 - 1;
            int col = dir > 0 ? cx - 2 + i : cx + 1 - i;
            int top = cy - len / 2;
            g.fill(col, top, col + 1, top + len, TEXT_PRIMARY);
        }
    }

    /** Small keyboard hint ("Ctrl+F"). Returns the drawn width. */
    public static int keycap(Gfx g, int x, int y, String key) {
        int tw = g.font().width(key);
        int w = Math.max(12, tw + 6);
        g.fill(x, y, x + w, y + 12, TAG);
        g.text(key, x + 3, y + 2, TEXT_SECONDARY, false);
        return w;
    }

    private static void drawCenteredLabel(Gfx g, Component label, int x, int y, int w, int h, int color) {
        if (label == null) return;
        int ty = y + (h - 8) / 2;
        int room = Math.max(8, w - 8);
        int tw = g.font().width(label);
        if (tw <= room) {
            // Fits: draw the component as is (no per-frame allocation).
            g.text(label, x + (w - tw) / 2, ty, color, true);
            return;
        }
        String text = Ui.trim(g.font(), label.getString(), room);
        g.text(text, x + (w - g.font().width(text)) / 2, ty, color, true);
    }

    /** Toggle chip (filter choices): vanilla button with a white label; selected = yellow label and a white frame. */
    public static void chip(Gfx g, int x, int y, int w, int h, String label, boolean selected, boolean hot) {
        g.sprite(hot ? Ui.BUTTON_HOT : Ui.BUTTON, x, y, w, h);
        if (selected) g.outline(x - 1, y - 1, w + 2, h + 2, TEXT_PRIMARY);
        String shown = Ui.trim(g.font(), label, Math.max(8, w - 8));
        g.text(shown, x + (w - g.font().width(shown)) / 2, y + (h - 8) / 2, selected ? YELLOW : TEXT_PRIMARY, true);
    }

    /** Flat tag on a picture. {@code borderArgb} is ignored (tags have no border). Returns the width. */
    public static int badge(Gfx g, int x, int y, String text, int bgArgb, int borderArgb, int textArgb) {
        int w = g.font().width(text) + 6;
        g.fill(x, y, x + w, y + 11, TAG);
        g.text(text, x + 3, y + 2, textArgb, true);
        return w;
    }

    /** Flat tag with the default colours. Returns the width. */
    public static int tag(Gfx g, int x, int y, String text, int textArgb) {
        return badge(g, x, y, text, TAG, 0, textArgb);
    }

    public static int badgeWidth(Font font, String text) {
        return font.width(text) + 6;
    }

    /** Square progress bar. */
    public static void progress(Gfx g, int x, int y, int w, int h, float fraction, int fillArgb) {
        g.fill(x, y, x + w, y + h, TRACK);
        int fw = Math.round(w * Math.max(0f, Math.min(1f, fraction)));
        if (fraction > 0f) fw = Math.max(3, fw);
        if (fw > 0) g.fill(x, y, x + fw, y + h, fillArgb);
    }

    /** Vanilla scrollbar (scroller background and scroller sprites). */
    public static void scrollbar(Gfx g, int x, int y, int h, double scroll, int contentH, boolean hot) {
        Ui.scrollbar(g, x, y, h, scroll, contentH);
    }

    /** Placeholder while a picture loads: a flat dark tile. */
    public static void shimmer(Gfx g, int x, int y, int w, int h, long nowMs) {
        g.fill(x, y, x + w, y + h, PLACEHOLDER);
    }

    // ------------------------------------------------------------------ helpers

    /** Compact count: 5120 -> "5.1K", 140000 -> "140K", 1250000 -> "1.3M". */
    public static String compactNumber(long n) {
        if (n < 1_000L) return String.valueOf(n);
        if (n < 10_000L) return String.format(Locale.ROOT, "%.1fK", n / 1_000.0);
        if (n < 1_000_000L) return Math.round(n / 1_000.0) + "K";
        return String.format(Locale.ROOT, "%.1fM", n / 1_000_000.0);
    }

    public static int lerpColor(int a, int b, float t) {
        if (t <= 0f) return a;
        if (t >= 1f) return b;
        int aa = (a >>> 24) & 0xFF, ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >>> 16) & 0xFF, bg = (b >>> 8) & 0xFF, bb = b & 0xFF;
        return (Math.round(aa + (ba - aa) * t) << 24)
                | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8)
                | Math.round(ab + (bb - ab) * t);
    }

    public static float easeOut(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        float inv = 1f - t;
        return 1f - inv * inv * inv;
    }

    /** Framerate-independent damping factor for smooth scrolling. */
    public static float damp(float speed, float dtSeconds) {
        if (Ui.reduceMotion()) return 1f;
        return 1f - (float) Math.exp(-speed * Math.max(0f, Math.min(0.1f, dtSeconds)));
    }
}
