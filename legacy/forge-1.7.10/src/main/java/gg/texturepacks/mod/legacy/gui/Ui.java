package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.legacy.LegacyClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

import java.io.File;
import java.net.URI;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Drawing and text helpers in the Vanilla+ look on 1.7.10: the vanilla default background with
 * thin header and footer separators, flat square panels and tags (no rounding, no gradients, no
 * blue), the vanilla font with shadow, vanilla buttons and scrollbar, vanilla click sound. White
 * and gray text; green only for the main action and success, gold only for Pack Enthusiasts,
 * yellow for the selected tab. Client thread only.
 */
public final class Ui {
    // Text colours (the font takes RGB).
    public static final int WHITE = 0xFFFFFF;
    public static final int BODY = 0xE0E0E0;
    public static final int GREY = 0xA0A0A0;
    public static final int DARK_GREY = 0x808080;
    public static final int GOLD = 0xFFAA00;
    public static final int YELLOW = 0xFFFF55;
    public static final int GREEN = 0x55FF55;
    public static final int RED = 0xFF5555;

    // Fills (ARGB).
    /** A card's info strip under its picture. */
    public static final int STRIP = 0xA6000000;
    /** A small tag on a picture ("16x", "#1"). */
    public static final int TAG = 0x99000000;
    /** A grouped block inside a page (the Account profile). */
    public static final int PANEL = 0x80000000;
    /** A popup's panel and its 1 px border. */
    public static final int MODAL = 0xF2161616;
    public static final int MODAL_BORDER = 0xFF3F3F3F;
    /** Dims the page behind a popup. */
    public static final int SCRIM = 0x99000000;
    /** The flat tile a picture fades in over. */
    public static final int PLACEHOLDER = 0x55000000;
    /** Hover and keyboard focus: a 1 px white frame outside the box. */
    public static final int HOVER = 0xFFFFFFFF;
    /** The selected tab's underline. */
    public static final int UNDERLINE = 0xFFFFFF55;

    // The green primary button (Minecraft green).
    private static final int GREEN_FACE = 0xFF3C8527;
    private static final int GREEN_FACE_HOT = 0xFF4C9F33;
    private static final int GREEN_LIGHT = 0xFF52A535;
    private static final int GREEN_LIGHT_HOT = 0xFF6CC349;
    private static final int GREEN_SHADE = 0xFF1D4D13;
    /** A progress fill inside the green button (vanilla green). */
    private static final int PROGRESS = 0xFF55FF55;

    public static final ResourceLocation SLOT_TEXTURE = new ResourceLocation("textures/gui/container/generic_54.png");
    public static final ResourceLocation PACKS_ICON = new ResourceLocation("packs", "textures/gui/sprites/icon/packs.png");
    public static final ResourceLocation BADGES = new ResourceLocation("packs", "textures/font/icons.png");
    public static final ResourceLocation UNKNOWN_PACK = new ResourceLocation("textures/misc/unknown_pack.png");

    private Ui() {
    }

    public static Minecraft mc() {
        return Minecraft.getMinecraft();
    }

    public static FontRenderer font() {
        return Minecraft.getMinecraft().fontRenderer;
    }

    public static String tr(String key, Object... args) {
        return I18n.format(key, args);
    }

    /** Translations without arguments, kept until the next resource reload (labels drawn every frame). */
    private static final Map<String, String> PLAIN = new HashMap<String, String>();
    /** Upper-case titles (section titles), kept until the next resource reload. */
    private static final Map<String, String> UPPER = new HashMap<String, String>();
    private static final int MAX_UPPER = 256;

    /** A translation without arguments (cached: no formatting or allocation per frame). */
    public static String tr(String key) {
        String s = PLAIN.get(key);
        if (s == null) {
            s = I18n.format(key);
            PLAIN.put(key, s);
        }
        return s;
    }

    /** The translation of {@code key}, or {@code fallback} while the language does not have it yet. */
    public static String trOr(String key, String fallback) {
        String s = tr(key);
        return s.equals(key) ? fallback : s;
    }

    /** {@code s} in upper case (cached: section titles are drawn every frame). */
    public static String upper(String s) {
        if (s == null) return "";
        String u = UPPER.get(s);
        if (u == null) {
            if (UPPER.size() >= MAX_UPPER) UPPER.clear();
            u = s.toUpperCase(Locale.ROOT);
            UPPER.put(s, u);
        }
        return u;
    }

    /** The language or the packs changed (resource reload): translations are read again. */
    public static void clearCache() {
        PLAIN.clear();
        UPPER.clear();
        Cards.clearCache();
    }

    /** True when the language has this key (1.7.10's I18n answers the key itself otherwise). */
    public static boolean has(String key) {
        return !I18n.format(key).equals(key);
    }

    public static int width(String s) {
        return font().getStringWidth(s);
    }

    /** {@code s} cut to {@code w} pixels with "..." when it does not fit. */
    public static String trim(String s, int w) {
        if (s == null) return "";
        FontRenderer f = font();
        if (f.getStringWidth(s) <= w) return s;
        int dots = f.getStringWidth("...");
        if (w <= dots) return "";
        return f.trimStringToWidth(s, w - dots) + "...";
    }

    public static void text(String s, int x, int y, int color) {
        font().drawStringWithShadow(s, x, y, color);
    }

    public static void centered(String s, int cx, int y, int color) {
        FontRenderer f = font();
        f.drawStringWithShadow(s, cx - f.getStringWidth(s) / 2, y, color);
    }

    /** Thousands as 1.2k, millions as 3.4M (vanilla-like short numbers). */
    public static String count(long n) {
        if (n < 1000) return Long.toString(n);
        if (n < 1000000) return trimZero(String.format(Locale.ROOT, "%.1f", n / 1000.0)) + "k";
        return trimZero(String.format(Locale.ROOT, "%.1f", n / 1000000.0)) + "M";
    }

    private static String trimZero(String s) {
        return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
    }

    public static String size(long bytes) {
        if (bytes < 1024 * 1024) return Math.max(1, bytes / 1024) + " KB";
        return trimZero(String.format(Locale.ROOT, "%.1f", bytes / (1024.0 * 1024.0))) + " MB";
    }

    public static void click() {
        mc().getSoundHandler().playSound(PositionedSoundRecord.func_147674_a(new ResourceLocation("gui.button.press"), 1.0F));
    }

    // ------------------------------------------------------------------ 1.7.10 Gui texture helpers

    /** Draws a textured rectangle with a custom texture size (replaces 1.8.9's Gui.drawModalRectWithCustomSizedTexture). */
    public static void drawModalRectWithCustomSizedTexture(int x, int y, float u, float v, int width, int height, float textureWidth, float textureHeight) {
        float f = 1.0F / textureWidth;
        float f1 = 1.0F / textureHeight;
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.addVertexWithUV((double) x, (double) (y + height), 0.0D, (double) (u * f), (double) ((v + (float) height) * f1));
        t.addVertexWithUV((double) (x + width), (double) (y + height), 0.0D, (double) ((u + (float) width) * f), (double) ((v + (float) height) * f1));
        t.addVertexWithUV((double) (x + width), (double) y, 0.0D, (double) ((u + (float) width) * f), (double) (v * f1));
        t.addVertexWithUV((double) x, (double) y, 0.0D, (double) (u * f), (double) (v * f1));
        t.draw();
    }

    /** Draws a scaled sub-rectangle from a custom-sized texture (replaces 1.8.9's Gui.drawScaledCustomSizeModalRect). */
    public static void drawScaledCustomSizeModalRect(int x, int y, float u, float v, int uWidth, int vHeight, int width, int height, float textureWidth, float textureHeight) {
        float f = 1.0F / textureWidth;
        float f1 = 1.0F / textureHeight;
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.addVertexWithUV((double) x, (double) (y + height), 0.0D, (double) (u * f), (double) ((v + (float) vHeight) * f1));
        t.addVertexWithUV((double) (x + width), (double) (y + height), 0.0D, (double) ((u + (float) uWidth) * f), (double) ((v + (float) vHeight) * f1));
        t.addVertexWithUV((double) (x + width), (double) y, 0.0D, (double) ((u + (float) uWidth) * f), (double) (v * f1));
        t.addVertexWithUV((double) x, (double) y, 0.0D, (double) (u * f), (double) (v * f1));
        t.draw();
    }

    // ------------------------------------------------------------------ frames and panels

    /** Header separator (2 px, a light line over a dark one) ending at {@code y}, like modern vanilla's. */
    public static void headerSeparator(int x, int y, int w) {
        Gui.drawRect(x, y - 2, x + w, y - 1, 0x40FFFFFF);
        Gui.drawRect(x, y - 1, x + w, y, 0x80000000);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** Footer separator (2 px, a dark line over a light one) starting at {@code y}. */
    public static void footerSeparator(int x, int y, int w) {
        Gui.drawRect(x, y, x + w, y + 1, 0x80000000);
        Gui.drawRect(x, y + 1, x + w, y + 2, 0x40FFFFFF);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static int scaleDisplayW = -1;
    private static int scaleDisplayH = -1;
    private static int scaleSetting = -1;
    private static int scaleFactor = 1;

    /** The GUI scale factor (recomputed only when the window or the GUI scale changes). */
    public static int scaleFactor() {
        Minecraft mc = mc();
        if (mc.displayWidth != scaleDisplayW || mc.displayHeight != scaleDisplayH || mc.gameSettings.guiScale != scaleSetting) {
            scaleDisplayW = mc.displayWidth;
            scaleDisplayH = mc.displayHeight;
            scaleSetting = mc.gameSettings.guiScale;
            scaleFactor = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight).getScaleFactor();
        }
        return scaleFactor;
    }

    /** Clips drawing to the rows {@code top} to {@code bottom} (GUI px) until {@link #endClip}. */
    public static void beginClip(int top, int bottom) {
        Minecraft mc = mc();
        int f = scaleFactor();
        int h = Math.max(0, bottom - top) * f;
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(0, Math.max(0, mc.displayHeight - bottom * f), mc.displayWidth, h);
    }

    public static void endClip() {
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
    }

    /** Vanilla GuiSlot scrollbar: black track, grey thumb with a light edge. */
    public static void scrollbar(int x, int top, int bottom, int contentHeight, float scroll) {
        int view = bottom - top;
        int max = Math.max(0, contentHeight - view);
        if (max <= 0) return;
        int thumb = view * view / contentHeight;
        thumb = Math.max(32, Math.min(view - 8, thumb));
        int y = (int) (scroll * (view - thumb) / max) + top;
        if (y < top) y = top;
        Gui.drawRect(x, top, x + 6, bottom, 0xFF000000);
        Gui.drawRect(x, y, x + 6, y + thumb, 0xFF808080);
        Gui.drawRect(x, y, x + 5, y + thumb - 1, 0xFFC0C0C0);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** Dims the whole screen behind a popup. */
    public static void scrim(int width, int height) {
        Gui.drawRect(0, 0, width, height, SCRIM);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** A popup's panel: flat dark gray with a 1 px gray border, square corners. */
    public static void modal(int x, int y, int w, int h) {
        Gui.drawRect(x, y, x + w, y + h, MODAL);
        outline(x, y, w, h, MODAL_BORDER);
    }

    /** A grouped block inside a page: flat translucent black, no border. */
    public static void panel(int x, int y, int w, int h) {
        Gui.drawRect(x, y, x + w, y + h, PANEL);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** Hover or keyboard focus on a card: a 1 px white frame just outside the box. */
    public static void hoverFrame(int x, int y, int w, int h) {
        outline(x - 1, y - 1, w + 2, h + 2, HOVER);
    }

    /** An upper-case section title in {@code color} (white; gold for Pack Enthusiasts), no bar. */
    public static void sectionTitle(String title, int x, int y, int color) {
        text(upper(title), x, y, color);
    }

    /** A small flat tag on a picture: 11 px tall, 3 px padding, no border. Returns its width. */
    public static int tag(String s, int x, int y, int color) {
        int w = width(s) + 6;
        Gui.drawRect(x, y, x + w, y + 11, TAG);
        text(s, x + 3, y + 2, color);
        return w;
    }

    /**
     * The green primary button face: Minecraft green with a 1 px light top line, a 2 px dark bottom
     * shade and a 1 px black outline; lighter while hovered.
     */
    public static void greenButton(int x, int y, int w, int h, boolean hot) {
        Gui.drawRect(x, y, x + w, y + h, 0xFF000000);
        Gui.drawRect(x + 1, y + 1, x + w - 1, y + h - 1, hot ? GREEN_FACE_HOT : GREEN_FACE);
        Gui.drawRect(x + 1, y + 1, x + w - 1, y + 2, hot ? GREEN_LIGHT_HOT : GREEN_LIGHT);
        Gui.drawRect(x + 1, y + h - 3, x + w - 1, y + h - 1, GREEN_SHADE);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** A thin progress fill along the bottom of a green button (0 to 1). */
    public static void buttonProgress(int x, int y, int w, int h, float progress) {
        int inner = w - 2;
        int fill = Math.max(1, Math.min(inner, Math.round(inner * Math.min(1f, progress))));
        Gui.drawRect(x + 1, y + h - 3, x + 1 + fill, y + h - 1, PROGRESS);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** A vanilla button reading ON (green) or OFF (gray), for a toggle row. */
    public static void toggle(GuiButton b, boolean on) {
        b.displayString = tr(on ? "options.on" : "options.off");
        b.packedFGColour = on ? GREEN : GREY;
    }

    /** A flat rectangle at z = 300 (over items and the HUD, like vanilla tooltips). */
    private static void rectOnTop(int left, int top, int right, int bottom, int color) {
        if (right <= left || bottom <= top) return;
        float a = (color >>> 24 & 255) / 255.0F, r = (color >>> 16 & 255) / 255.0F, g = (color >>> 8 & 255) / 255.0F, b = (color & 255) / 255.0F;
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        OpenGlHelper.glBlendFunc(770, 771, 1, 0);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setColorRGBA_F(r, g, b, a);
        t.addVertex(right, top, 300.0D);
        t.addVertex(left, top, 300.0D);
        t.addVertex(left, bottom, 300.0D);
        t.addVertex(right, bottom, 300.0D);
        t.draw();
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** A small floating panel (HUD notes, icon hints) at x, y, w, h: the popup panel, drawn on top. */
    public static void tooltipPanel(int x, int y, int w, int h) {
        if (w <= 0 || h <= 0) return;
        rectOnTop(x, y, x + w, y + h, MODAL);
        rectOnTop(x, y, x + w, y + 1, MODAL_BORDER);
        rectOnTop(x, y + h - 1, x + w, y + h, MODAL_BORDER);
        rectOnTop(x, y + 1, x + 1, y + h - 1, MODAL_BORDER);
        rectOnTop(x + w - 1, y + 1, x + w, y + h - 1, MODAL_BORDER);
    }

    /** A 1 px outline. */
    public static void outline(int x, int y, int w, int h, int color) {
        Gui.drawRect(x, y, x + w, y + 1, color);
        Gui.drawRect(x, y + h - 1, x + w, y + h, color);
        Gui.drawRect(x, y + 1, x + 1, y + h - 1, color);
        Gui.drawRect(x + w - 1, y + 1, x + w, y + h - 1, color);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** A whole texture (of size texW x texH) drawn into x, y, w, h with alpha. */
    public static void image(ResourceLocation tex, int x, int y, int w, int h, int texW, int texH, float alpha) {
        mc().getTextureManager().bindTexture(tex);
        GL11.glEnable(GL11.GL_BLEND);
        OpenGlHelper.glBlendFunc(770, 771, 1, 0);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, alpha);
        drawScaledCustomSizeModalRect(x, y, 0, 0, texW, texH, w, h, texW, texH);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glDisable(GL11.GL_BLEND);
    }

    /** A whole GL texture (by id, of size texW x texH) drawn into x, y, w, h with alpha. */
    public static void image(int glId, int x, int y, int w, int h, int texW, int texH, float alpha) {
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, glId);
        GL11.glEnable(GL11.GL_BLEND);
        OpenGlHelper.glBlendFunc(770, 771, 1, 0);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, alpha);
        drawScaledCustomSizeModalRect(x, y, 0, 0, texW, texH, w, h, texW, texH);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glDisable(GL11.GL_BLEND);
    }

    /** A part of a GL texture (by id; u, v, uw, vh in a texW x texH texture) into x, y, w, h with alpha. */
    public static void image(int glId, int x, int y, int w, int h, float u, float v, int uw, int vh, int texW, int texH, float alpha) {
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, glId);
        GL11.glEnable(GL11.GL_BLEND);
        OpenGlHelper.glBlendFunc(770, 771, 1, 0);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, alpha);
        drawScaledCustomSizeModalRect(x, y, u, v, uw, vh, w, h, texW, texH);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glDisable(GL11.GL_BLEND);
    }

    /** A part of a texture (u, v, uw, vh in a texW x texH texture) into x, y, w, h. */
    public static void sprite(ResourceLocation tex, int x, int y, int w, int h, float u, float v, int uw, int vh, int texW, int texH) {
        mc().getTextureManager().bindTexture(tex);
        GL11.glEnable(GL11.GL_BLEND);
        OpenGlHelper.glBlendFunc(770, 771, 1, 0);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        drawScaledCustomSizeModalRect(x, y, u, v, uw, vh, w, h, texW, texH);
        GL11.glDisable(GL11.GL_BLEND);
    }

    /** A vanilla inventory slot (18 x 18, from the chest texture). */
    public static void slot(int x, int y) {
        sprite(SLOT_TEXTURE, x, y, 18, 18, 7, 17, 18, 18, 256, 256);
    }

    private static final ResourceLocation WIDGETS = new ResourceLocation("textures/gui/widgets.png");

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

    /** The Packs icon (blue, or gold for Pack Enthusiasts): 8 x 8 cells in icons.png. */
    public static void badge(int x, int y, int size, boolean gold) {
        sprite(BADGES, x, y, size, size, gold ? 8 : 0, 0, 8, 8, 16, 8);
    }

    /** Corner Pack Enthusiast tag for pack pictures: a 12 x 12 flat tag with the 8 x 8 gold emblem. */
    public static void enthusiastBadge(int x, int y) {
        Gui.drawRect(x, y, x + 12, y + 12, TAG);
        badge(x + 2, y + 2, 8, true);
    }

    /** Sets a GUI projection for drawing at the end of a frame (outside any screen). */
    public static void setupOverlayProjection(Minecraft mc, ScaledResolution sr) {
        GL11.glViewport(0, 0, mc.displayWidth, mc.displayHeight);
        GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glLoadIdentity();
        GL11.glOrtho(0.0D, sr.getScaledWidth_double(), sr.getScaledHeight_double(), 0.0D, 1000.0D, 3000.0D);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadIdentity();
        GL11.glTranslatef(0.0F, 0.0F, -2000.0F);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    // ------------------------------------------------------------------ links

    public static String site() {
        return gg.texturepacks.mod.core.ui.SiteLinks.site(LegacyClient.coreOrNull());
    }

    public static String enthusiastsLink() {
        return gg.texturepacks.mod.core.ui.SiteLinks.enthusiasts(LegacyClient.coreOrNull());
    }

    public static String privacyLink() {
        return gg.texturepacks.mod.core.ui.SiteLinks.privacy(LegacyClient.coreOrNull());
    }

    public static String packPage(String slug) {
        return gg.texturepacks.mod.core.ui.SiteLinks.packPage(LegacyClient.coreOrNull(), slug);
    }

    public static String userPage(String username) {
        return gg.texturepacks.mod.core.ui.SiteLinks.userPage(LegacyClient.coreOrNull(), username);
    }

    /** {@code url} when it is a trusted texturepacks.gg link, else the site's home page. */
    public static URI safe(String url) {
        return gg.texturepacks.mod.core.ui.SiteLinks.safe(url);
    }

    /** Dev smoke walk only: links and folders are noted, not opened (no browser or Explorer windows). */
    private static final boolean DRY_OPEN = System.getProperty("packs.smoke", "").length() > 0;
    private static String lastOpened;

    /** The last link or folder a button asked to open (smoke checks). */
    public static String lastOpened() {
        return lastOpened;
    }

    /** Opens a trusted link in the browser (the way vanilla 1.7.10 opens links). */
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

    /** Opens a folder like the vanilla Resource Packs screen does. */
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
