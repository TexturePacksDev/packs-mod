package gg.texturepacks.mod.ornithe.gui;

import gg.texturepacks.mod.core.ui.SiteLinks;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.mixin.ButtonWidgetAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.client.sound.instance.SimpleSoundInstance;
import net.minecraft.resource.Identifier;
import org.lwjgl.opengl.GL11;

import java.io.File;
import java.net.URI;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Drawing and text helpers in the Vanilla+ look on Ornithe 1.8.9 (Argentum/Cera GL-state safe):
 * vanilla backgrounds and buttons, flat dark strips and tags, square corners, white and gray text.
 */
public final class Ui {
    public static final int WHITE = 0xFFFFFF;
    public static final int GREY = 0xA0A0A0;
    public static final int DARK_GREY = 0x808080;
    public static final int GOLD = 0xFFAA00;
    public static final int YELLOW = 0xFFFF55;
    public static final int GREEN = 0x55FF55;
    public static final int RED = 0xFF5555;

    // Vanilla+ tokens (same values as the modern Theme)
    public static final int TEXT_PRIMARY = 0xFFFFFFFF;
    public static final int TEXT_BODY = 0xFFE0E0E0;
    public static final int TEXT_SECONDARY = 0xFFA0A0A0;
    public static final int TEXT_MUTED = 0xFF808080;
    /** Card info strip under the picture. */
    public static final int STRIP = 0xA6000000;
    /** Tag on a picture (resolution, rank, Enthusiast). */
    public static final int TAG = 0x99000000;
    /** In-page group block (neutral over bright skies). */
    public static final int PANEL = 0xC0101010;
    /** Popup panel, opaque. */
    public static final int MODAL = 0xFF161616;
    public static final int MODAL_BORDER = 0xFF3F3F3F;
    public static final int SCRIM = 0x99000000;
    /** Hover and focus frame, drawn 1 px outside the rectangle. */
    public static final int HOVER = 0xFFFFFFFF;
    /** Flat tile while a picture loads. */
    public static final int PLACEHOLDER = 0x55000000;
    public static final int TRACK = 0xFF2A2A2A;
    public static final int GREEN_FACE = 0xFF3C8527;
    public static final int GREEN_FACE_HOT = 0xFF4C9F33;
    public static final int GREEN_LIGHT = 0xFF52A535;
    public static final int GREEN_LIGHT_HOT = 0xFF6CC349;
    public static final int GREEN_SHADE = 0xFF1D4D13;

    /** Header height of the Packs screen (one row); the separator sits on its bottom edge. */
    public static final int HEADER_H = 40;
    /** Footer height of the Packs screen; the separator sits on its top edge. */
    public static final int FOOTER_H = 36;
    public static final int TAG_H = 11;

    private static final int SEPARATOR_LIGHT = 0x33FFFFFF;
    private static final int SEPARATOR_DARK = 0xBF000000;
    private static final int WORLD_TOP = 0xC0101010;
    private static final int WORLD_BOTTOM = 0xD0101010;

    public static final Identifier SLOT_TEXTURE = new Identifier("textures/gui/container/generic_54.png");
    public static final Identifier PACKS_ICON = new Identifier("packs", "textures/gui/sprites/icon/packs.png");
    public static final Identifier BADGES = new Identifier("packs", "textures/font/icons.png");
    public static final Identifier UNKNOWN_PACK = new Identifier("textures/misc/unknown_pack.png");

    private static final Map<String, String> PLAIN = new HashMap<String, String>();

    private Ui() {
    }

    public static Minecraft mc() {
        return Minecraft.getInstance();
    }

    public static TextRenderer font() {
        return Minecraft.getInstance().textRenderer;
    }

    public static int buttonHeight(ButtonWidget b) {
        return ((ButtonWidgetAccessor) b).packs$getHeight();
    }

    public static String tr(String key, Object... args) {
        return I18n.translate(key, args);
    }

    public static String tr(String key) {
        String s = PLAIN.get(key);
        if (s == null) {
            s = I18n.translate(key);
            PLAIN.put(key, s);
        }
        return s;
    }

    /** The translation of {@code key}, or {@code fallback} while the language file has no such key. */
    public static String trOr(String key, String fallback) {
        String s = tr(key);
        return s.equals(key) ? fallback : s;
    }

    public static void clearCache() {
        PLAIN.clear();
        Cards.clearCache();
    }

    public static boolean has(String key) {
        return !I18n.translate(key).equals(key);
    }

    public static int width(String s) {
        return font().getWidth(s);
    }

    public static String trim(String s, int w) {
        if (s == null) return "";
        TextRenderer f = font();
        if (f.getWidth(s) <= w) return s;
        int dots = f.getWidth("...");
        if (w <= dots) return "";
        return f.trim(s, w - dots) + "...";
    }

    public static String upper(String s) {
        return s == null ? "" : s.toUpperCase(Locale.ROOT);
    }

    public static void text(String s, int x, int y, int color) {
        font().drawWithShadow(s, x, y, color);
    }

    public static void centered(String s, int cx, int y, int color) {
        TextRenderer f = font();
        f.drawWithShadow(s, cx - f.getWidth(s) / 2, y, color);
    }

    /** Popup title: 1.5x white with shadow, drawn at the panel's x + 10, y + 10. */
    public static void modalTitle(String s, int panelX, int panelY) {
        textScaled(s, panelX + 10, panelY + 10, 1.5f, WHITE);
    }

    /** Text drawn at {@code scale} (1.5 for page titles) with its top-left corner at x, y. */
    public static void textScaled(String s, int x, int y, float scale, int color) {
        GlStateManager.pushMatrix();
        GlStateManager.translatef(x, y, 0);
        GlStateManager.scalef(scale, scale, 1f);
        font().drawWithShadow(s, 0, 0, color);
        GlStateManager.popMatrix();
    }

    /** Compact count, the same as the modern mod: 950, 1.2K, 50K, 1.5M. */
    public static String count(long n) {
        if (n < 1000L) return Long.toString(n);
        if (n < 10000L) return String.format(Locale.ROOT, "%.1fK", n / 1000.0);
        if (n < 1000000L) return Math.round(n / 1000.0) + "K";
        return String.format(Locale.ROOT, "%.1fM", n / 1000000.0);
    }

    private static String trimZero(String s) {
        return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
    }

    public static String size(long bytes) {
        if (bytes < 1024 * 1024) return Math.max(1, bytes / 1024) + " KB";
        return trimZero(String.format(Locale.ROOT, "%.1f", bytes / (1024.0 * 1024.0))) + " MB";
    }

    public static void click() {
        mc().getSoundManager().play(SimpleSoundInstance.of(new Identifier("gui.button.press"), 1.0F));
    }

    // ------------------------------------------------------------------ layout

    /** Width of the centred content column: header, sections and footer align to it. */
    public static int contentWidth(int width) {
        return Math.max(120, Math.min(820, width - 2 * Math.max(26, width / 14)));
    }

    /** Cards per row for every card row (carousels, Trending, results): 3, 4 or 5 by column width. */
    public static int columns(int contentW) {
        return contentW < 620 ? 3 : contentW < 820 ? 4 : 5;
    }

    public static int contentLeft(int width) {
        return (width - contentWidth(width)) / 2;
    }

    // ------------------------------------------------------------------ backgrounds and frames

    public static void dirt(int left, int top, int right, int bottom, int shade) {
        Tesselator t = Tesselator.getInstance();
        BufferBuilder w = t.getBuffer();
        mc().getTextureManager().bind(GuiElement.BACKGROUND_LOCATION);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        float s = 32.0F;
        w.begin(7, DefaultVertexFormat.POSITION_TEX_COLOR);
        w.vertex(left, bottom, 0.0D).texture(left / s, bottom / s).color(shade, shade, shade, 255).nextVertex();
        w.vertex(right, bottom, 0.0D).texture(right / s, bottom / s).color(shade, shade, shade, 255).nextVertex();
        w.vertex(right, top, 0.0D).texture(right / s, top / s).color(shade, shade, shade, 255).nextVertex();
        w.vertex(left, top, 0.0D).texture(left / s, top / s).color(shade, shade, shade, 255).nextVertex();
        t.end();
    }

    /**
     * Vanilla menu background for the whole screen: inside a world the usual darkening over the world,
     * otherwise the options dirt with the darker list dirt between {@code top} and {@code bottom}.
     */
    public static void menuBackground(int width, int height, int top, int bottom) {
        if (mc().world != null) {
            gradient(0, 0, width, height, WORLD_TOP, WORLD_BOTTOM, 0.0D);
            return;
        }
        dirt(0, 0, width, height, 64);
        if (bottom > top) dirt(0, top, width, bottom, 32);
    }

    /** Vanilla-style header separator (light over dark, 2 px) ending on {@code y}. */
    public static void headerSeparator(int x, int y, int w) {
        GuiElement.fill(x, y - 2, x + w, y - 1, SEPARATOR_LIGHT);
        GuiElement.fill(x, y - 1, x + w, y, SEPARATOR_DARK);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** Vanilla-style footer separator (dark over light, 2 px) starting on {@code y}. */
    public static void footerSeparator(int x, int y, int w) {
        GuiElement.fill(x, y, x + w, y + 1, SEPARATOR_DARK);
        GuiElement.fill(x, y + 1, x + w, y + 2, SEPARATOR_LIGHT);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** Clips drawing to the rows between {@code top} and {@code bottom} of a {@code width} x {@code height} screen. */
    public static void scissor(int width, int height, int top, int bottom) {
        Minecraft mc = mc();
        int scale = Math.max(1, Math.round(mc.width / (float) Math.max(1, width)));
        int y = Math.max(0, mc.height - bottom * scale);
        int h = Math.max(0, (bottom - top) * scale);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(0, y, mc.width, h);
    }

    public static void endScissor() {
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
    }

    /**
     * Sets the GL colour back to opaque white for real, not only in GlStateManager's cache, so a vanilla
     * button drawn next is never tinted by an earlier fill, text or vertex-coloured draw.
     */
    public static void resetColor() {
        GlStateManager.clearColor();
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /**
     * The website's download icon as pixels: an arrow dropping into a tray, 7 x 7 px with the
     * font's shadow. Pass the y of the text beside it. Returns its width.
     */
    public static int downloadIcon(int x, int y, int color) {
        int shadow = (color & 0xFF000000) | ((color & 0xFCFCFC) >> 2);
        downloadPixels(x + 1, y + 1, shadow);
        downloadPixels(x, y, color);
        return 7;
    }

    private static void downloadPixels(int x, int y, int c) {
        GuiElement.fill(x + 3, y, x + 4, y + 5, c);
        GuiElement.fill(x + 1, y + 2, x + 2, y + 3, c);
        GuiElement.fill(x + 5, y + 2, x + 6, y + 3, c);
        GuiElement.fill(x + 2, y + 3, x + 3, y + 4, c);
        GuiElement.fill(x + 4, y + 3, x + 5, y + 4, c);
        GuiElement.fill(x, y + 4, x + 1, y + 6, c);
        GuiElement.fill(x + 6, y + 4, x + 7, y + 6, c);
        GuiElement.fill(x + 1, y + 6, x + 6, y + 7, c);
    }

    /** Dims everything drawn so far, under a popup. */
    public static void scrim(int width, int height) {
        GuiElement.fill(0, 0, width, height, SCRIM);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** Popup panel: flat dark gray with a 1 px gray border, square. */
    public static void modal(int x, int y, int w, int h) {
        GuiElement.fill(x, y, x + w, y + h, MODAL);
        outline(x, y, w, h, MODAL_BORDER);
    }

    /** In-page group block, no border. */
    public static void panel(int x, int y, int w, int h) {
        GuiElement.fill(x, y, x + w, y + h, PANEL);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** 1 px white frame just outside a rectangle (hover and focus). */
    public static void hoverFrame(int x, int y, int w, int h) {
        outline(x - 1, y - 1, w + 2, h + 2, HOVER);
    }

    /** Vanilla scroller: black track, gray thumb with a light inner edge. {@code view} is the visible list height. */
    public static void scrollbar(int x, int top, int bottom, int contentHeight, int view, float scroll) {
        int max = Math.max(0, contentHeight - view);
        int track = bottom - top;
        if (max <= 0 || track <= 8) return;
        int thumb = scrollThumb(track, view, contentHeight);
        int y = (int) (scroll * (track - thumb) / max) + top;
        if (y < top) y = top;
        GuiElement.fill(x, top, x + 6, bottom, 0xFF000000);
        GuiElement.fill(x, y, x + 6, y + thumb, 0xFF808080);
        GuiElement.fill(x, y, x + 5, y + thumb - 1, 0xFFC0C0C0);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    static int scrollThumb(int track, int view, int contentHeight) {
        int thumb = track * view / Math.max(1, contentHeight);
        return Math.max(Math.min(32, track / 2), Math.min(track - 8, thumb));
    }

    /** Vertical two-colour fill at depth {@code z} (300 draws over items, like vanilla tooltips). */
    public static void gradient(int left, int top, int right, int bottom, int startColor, int endColor, double z) {
        if (right <= left || bottom <= top) return;
        float a1 = (startColor >>> 24 & 255) / 255.0F, r1 = (startColor >>> 16 & 255) / 255.0F, g1 = (startColor >>> 8 & 255) / 255.0F, b1 = (startColor & 255) / 255.0F;
        float a2 = (endColor >>> 24 & 255) / 255.0F, r2 = (endColor >>> 16 & 255) / 255.0F, g2 = (endColor >>> 8 & 255) / 255.0F, b2 = (endColor & 255) / 255.0F;
        GlStateManager.disableTexture();
        GlStateManager.enableBlend();
        GlStateManager.disableAlphaTest();
        GlStateManager.blendFuncSeparate(770, 771, 1, 0);
        GlStateManager.shadeModel(7425);
        Tesselator t = Tesselator.getInstance();
        BufferBuilder w = t.getBuffer();
        w.begin(7, DefaultVertexFormat.POSITION_COLOR);
        w.vertex(right, top, z).color(r1, g1, b1, a1).nextVertex();
        w.vertex(left, top, z).color(r1, g1, b1, a1).nextVertex();
        w.vertex(left, bottom, z).color(r2, g2, b2, a2).nextVertex();
        w.vertex(right, bottom, z).color(r2, g2, b2, a2).nextVertex();
        t.end();
        GlStateManager.shadeModel(7424);
        GlStateManager.disableBlend();
        GlStateManager.enableAlphaTest();
        GlStateManager.enableTexture();
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** Small floating panel (hover hints, the applying notice): the popup surface, square. */
    public static void tooltipPanel(int x, int y, int w, int h) {
        if (w <= 0 || h <= 0) return;
        gradient(x, y, x + w, y + h, MODAL, MODAL, 300.0D);
        gradient(x, y, x + w, y + 1, MODAL_BORDER, MODAL_BORDER, 300.0D);
        gradient(x, y + h - 1, x + w, y + h, MODAL_BORDER, MODAL_BORDER, 300.0D);
        gradient(x, y + 1, x + 1, y + h - 1, MODAL_BORDER, MODAL_BORDER, 300.0D);
        gradient(x + w - 1, y + 1, x + w, y + h - 1, MODAL_BORDER, MODAL_BORDER, 300.0D);
    }

    public static void outline(int x, int y, int w, int h, int color) {
        GuiElement.fill(x, y, x + w, y + 1, color);
        GuiElement.fill(x, y + h - 1, x + w, y + h, color);
        GuiElement.fill(x, y + 1, x + 1, y + h - 1, color);
        GuiElement.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** Flat tag (11 px tall, 3 px padding, no border). {@code textW} is the precomputed text width. Returns the tag width. */
    public static int tag(int x, int y, String text, int textW, int color) {
        int w = textW + 6;
        GuiElement.fill(x, y, x + w, y + TAG_H, TAG);
        text(text, x + 3, y + 2, color);
        return w;
    }

    /** Section label: an already UPPERCASE string, white (or gold for Pack Enthusiasts) with shadow. */
    public static void sectionTitle(String upper, int x, int y, int color) {
        text(upper, x, y, color);
    }

    /** Minecraft green button face: flat face, light top edge, 2 px dark bottom edge, black outline. */
    public static void greenButton(int x, int y, int w, int h, boolean hot) {
        GuiElement.fill(x, y, x + w, y + h, 0xFF000000);
        GuiElement.fill(x + 1, y + 1, x + w - 1, y + h - 1, hot ? GREEN_FACE_HOT : GREEN_FACE);
        GuiElement.fill(x + 1, y + 1, x + w - 1, y + 2, hot ? GREEN_LIGHT_HOT : GREEN_LIGHT);
        GuiElement.fill(x + 1, y + h - 3, x + w - 1, y + h - 1, GREEN_SHADE);
        if (hot) outline(x, y, w, h, HOVER);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** Carousel arrow: dark square with a white pixel triangle; {@code dir} -1 left, 1 right. */
    public static void arrow(int x, int y, int w, int h, int dir, boolean hot) {
        GuiElement.fill(x, y, x + w, y + h, hot ? 0xDD000000 : 0xAA000000);
        if (hot) outline(x, y, w, h, HOVER);
        int rows = 4;
        int cx = x + w / 2;
        int cy = y + h / 2;
        for (int i = 0; i < rows; i++) {
            int len = (rows - i) * 2 - 1;
            int col = dir > 0 ? cx - 2 + i : cx + 1 - i;
            int top = cy - len / 2;
            GuiElement.fill(col, top, col + 1, top + len, TEXT_PRIMARY);
        }
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    public static void image(Identifier tex, int x, int y, int w, int h, int texW, int texH, float alpha) {
        mc().getTextureManager().bind(tex);
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(770, 771, 1, 0);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, alpha);
        GuiElement.drawTexture(x, y, 0, 0, texW, texH, w, h, texW, texH);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.disableBlend();
    }

    public static void image(int glId, int x, int y, int w, int h, int texW, int texH, float alpha) {
        GlStateManager.bindTexture(glId);
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(770, 771, 1, 0);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, alpha);
        GuiElement.drawTexture(x, y, 0, 0, texW, texH, w, h, texW, texH);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.disableBlend();
    }

    public static void image(int glId, int x, int y, int w, int h, float u, float v, int uw, int vh, int texW, int texH, float alpha) {
        GlStateManager.bindTexture(glId);
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(770, 771, 1, 0);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, alpha);
        GuiElement.drawTexture(x, y, u, v, uw, vh, w, h, texW, texH);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.disableBlend();
    }

    public static void sprite(Identifier tex, int x, int y, int w, int h, float u, float v, int uw, int vh, int texW, int texH) {
        mc().getTextureManager().bind(tex);
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(770, 771, 1, 0);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        GuiElement.drawTexture(x, y, u, v, uw, vh, w, h, texW, texH);
        GlStateManager.disableBlend();
    }

    private static final Identifier WIDGETS = new Identifier("textures/gui/widgets.png");

    /**
     * A vanilla button's face at any height up to 20: the four corners of the texture, so the
     * bottom edge stays when it is shorter (vanilla draws the top part and cuts the bottom off).
     *
     * @param row 0 disabled, 1 normal, 2 hovered
     */
    public static void button(int x, int y, int w, int h, int row) {
        int l = w / 2;
        int r = w - l;
        int t = h / 2;
        int b = h - t;
        int v = 46 + row * 20;
        sprite(WIDGETS, x, y, l, t, 0, v, l, t, 256, 256);
        sprite(WIDGETS, x + l, y, r, t, 200 - r, v, r, t, 256, 256);
        sprite(WIDGETS, x, y + t, l, b, 0, v + 20 - b, l, b, 256, 256);
        sprite(WIDGETS, x + l, y + t, r, b, 200 - r, v + 20 - b, r, b, 256, 256);
    }

    public static void slot(int x, int y) {
        sprite(SLOT_TEXTURE, x, y, 18, 18, 7, 17, 18, 18, 256, 256);
    }

    public static void badge(int x, int y, int size, boolean gold) {
        sprite(BADGES, x, y, size, size, gold ? 8 : 0, 0, 8, 8, 16, 8);
    }

    /** Gold Pack Enthusiast mark on a TAG square, 12 x 12. */
    public static void enthusiastBadge(int x, int y) {
        GuiElement.fill(x, y, x + 12, y + 12, TAG);
        badge(x + 2, y + 2, 8, true);
    }

    /** Vanilla full red heart (liked) on a TAG square, 11 x 11. */
    public static void heartBadge(int x, int y) {
        GuiElement.fill(x, y, x + TAG_H, y + TAG_H, TAG);
        sprite(GuiElement.ICONS_LOCATION, x + 1, y + 1, 9, 9, 52, 0, 9, 9, 256, 256);
    }

    public static void setupOverlayProjection(Minecraft mc, Window sr) {
        GlStateManager.viewport(0, 0, mc.width, mc.height);
        GlStateManager.clear(256);
        GlStateManager.matrixMode(5889);
        GlStateManager.loadIdentity();
        GlStateManager.ortho(0.0D, sr.getScaledWidth(), sr.getScaledHeight(), 0.0D, 1000.0D, 3000.0D);
        GlStateManager.matrixMode(5888);
        GlStateManager.loadIdentity();
        GlStateManager.translatef(0.0F, 0.0F, -2000.0F);
        GlStateManager.disableLighting();
        GlStateManager.enableTexture();
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    // ------------------------------------------------------------------ links

    public static String site() {
        return SiteLinks.site(OrnitheClient.coreOrNull());
    }

    public static String enthusiastsLink() {
        return SiteLinks.enthusiasts(OrnitheClient.coreOrNull());
    }

    public static String privacyLink() {
        return SiteLinks.privacy(OrnitheClient.coreOrNull());
    }

    public static String packPage(String slug) {
        return SiteLinks.packPage(OrnitheClient.coreOrNull(), slug);
    }

    public static String userPage(String username) {
        return SiteLinks.userPage(OrnitheClient.coreOrNull(), username);
    }

    public static URI safe(String url) {
        return SiteLinks.safe(url);
    }

    private static final boolean DRY_OPEN = System.getProperty("packs.smoke", "").length() > 0;
    private static String lastOpened;

    public static String lastOpened() {
        return lastOpened;
    }

    public static void openLink(String url) {
        URI uri = safe(url);
        lastOpened = uri.toString();
        if (DRY_OPEN) return;
        try {
            Class<?> desktop = Class.forName("java.awt.Desktop");
            Object d = desktop.getMethod("getDesktop").invoke(null);
            desktop.getMethod("browse", URI.class).invoke(d, uri);
        } catch (Throwable t) {
            Log.warn("could not open the browser: " + t);
        }
    }

    public static void openFolder(File dir) {
        String path = dir.getAbsolutePath();
        lastOpened = path;
        if (DRY_OPEN) return;
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        try {
            if (os.contains("win")) {
                Runtime.getRuntime().exec(new String[]{"cmd.exe", "/C", "start", "\"Open file\"", path});
                return;
            }
            if (os.contains("mac")) {
                Runtime.getRuntime().exec(new String[]{"/usr/bin/open", path});
                return;
            }
            Class<?> desktop = Class.forName("java.awt.Desktop");
            Object d = desktop.getMethod("getDesktop").invoke(null);
            desktop.getMethod("browse", URI.class).invoke(d, dir.toURI());
        } catch (Throwable t) {
            Log.warn("could not open the folder: " + t);
        }
    }
}
