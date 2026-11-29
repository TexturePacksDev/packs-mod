package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.api.dto.ModConfig;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.legacy.LegacyClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ResourceLocation;

import java.io.File;
import java.net.URI;
import java.util.Locale;

/**
 * Drawing and text helpers in the 1.8.9 vanilla language: the dirt list framing of GuiSlot
 * screens (Statistics, Resource Packs), vanilla tooltips, the vanilla font with shadow, vanilla
 * click sound. Colours follow SPEC section 2. Client thread only.
 */
public final class Ui {
    public static final int WHITE = 0xFFFFFF;
    public static final int GREY = 0xA0A0A0;
    public static final int DARK_GREY = 0x808080;
    public static final int GOLD = 0xFFAA00;
    public static final int YELLOW = 0xFFFF55;
    public static final int GREEN = 0x55FF55;
    public static final int RED = 0xFF5555;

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
        return Minecraft.getMinecraft().fontRendererObj;
    }

    public static String tr(String key, Object... args) {
        return I18n.format(key, args);
    }

    /** Translations without arguments, kept until the next resource reload (labels drawn every frame). */
    private static final java.util.Map<String, String> PLAIN = new java.util.HashMap<String, String>();

    /** A translation without arguments (cached: no formatting or allocation per frame). */
    public static String tr(String key) {
        String s = PLAIN.get(key);
        if (s == null) {
            s = I18n.format(key);
            PLAIN.put(key, s);
        }
        return s;
    }

    /** The language or the packs changed (resource reload): translations are read again. */
    public static void clearCache() {
        PLAIN.clear();
        Cards.clearCache();
    }

    /** True when the language has this key (1.8.9's I18n answers the key itself otherwise). */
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
        mc().getSoundHandler().playSound(PositionedSoundRecord.create(new ResourceLocation("gui.button.press"), 1.0F));
    }

    // ------------------------------------------------------------------ frames and panels

    /** A dirt band like GuiSlot's header and footer (shade 64) or list background (shade 32). */
    public static void dirt(int left, int top, int right, int bottom, int shade, float scrollY) {
        Tessellator t = Tessellator.getInstance();
        WorldRenderer w = t.getWorldRenderer();
        mc().getTextureManager().bindTexture(Gui.optionsBackground);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        float s = 32.0F;
        w.begin(7, DefaultVertexFormats.POSITION_TEX_COLOR);
        w.pos(left, bottom, 0.0D).tex(left / s, (bottom + scrollY) / s).color(shade, shade, shade, 255).endVertex();
        w.pos(right, bottom, 0.0D).tex(right / s, (bottom + scrollY) / s).color(shade, shade, shade, 255).endVertex();
        w.pos(right, top, 0.0D).tex(right / s, (top + scrollY) / s).color(shade, shade, shade, 255).endVertex();
        w.pos(left, top, 0.0D).tex(left / s, (top + scrollY) / s).color(shade, shade, shade, 255).endVertex();
        t.draw();
    }

    /**
     * The list framing of a vanilla 1.8.9 GuiSlot screen, drawn AFTER the list content: header and
     * footer dirt bands over the content (that is how vanilla clips the list) and the 4 px shadows.
     */
    public static void bands(int width, int height, int top, int bottom) {
        GlStateManager.disableDepth();
        dirt(0, 0, width, top, 64, 0);
        dirt(0, bottom, width, height, 64, 0);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 0, 1);
        GlStateManager.disableAlpha();
        GlStateManager.shadeModel(7425);
        GlStateManager.disableTexture2D();
        Tessellator t = Tessellator.getInstance();
        WorldRenderer w = t.getWorldRenderer();
        w.begin(7, DefaultVertexFormats.POSITION_TEX_COLOR);
        w.pos(0, top + 4, 0.0D).tex(0.0D, 1.0D).color(0, 0, 0, 0).endVertex();
        w.pos(width, top + 4, 0.0D).tex(1.0D, 1.0D).color(0, 0, 0, 0).endVertex();
        w.pos(width, top, 0.0D).tex(1.0D, 0.0D).color(0, 0, 0, 255).endVertex();
        w.pos(0, top, 0.0D).tex(0.0D, 0.0D).color(0, 0, 0, 255).endVertex();
        t.draw();
        w.begin(7, DefaultVertexFormats.POSITION_TEX_COLOR);
        w.pos(0, bottom, 0.0D).tex(0.0D, 1.0D).color(0, 0, 0, 255).endVertex();
        w.pos(width, bottom, 0.0D).tex(1.0D, 1.0D).color(0, 0, 0, 255).endVertex();
        w.pos(width, bottom - 4, 0.0D).tex(1.0D, 0.0D).color(0, 0, 0, 0).endVertex();
        w.pos(0, bottom - 4, 0.0D).tex(0.0D, 0.0D).color(0, 0, 0, 0).endVertex();
        t.draw();
        GlStateManager.enableTexture2D();
        GlStateManager.shadeModel(7424);
        GlStateManager.enableAlpha();
        GlStateManager.disableBlend();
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
    }

    /** A vertical gradient rectangle (vanilla Gui.drawGradientRect, which is protected). */
    public static void gradient(int left, int top, int right, int bottom, int startColor, int endColor) {
        float a1 = (startColor >> 24 & 255) / 255.0F, r1 = (startColor >> 16 & 255) / 255.0F, g1 = (startColor >> 8 & 255) / 255.0F, b1 = (startColor & 255) / 255.0F;
        float a2 = (endColor >> 24 & 255) / 255.0F, r2 = (endColor >> 16 & 255) / 255.0F, g2 = (endColor >> 8 & 255) / 255.0F, b2 = (endColor & 255) / 255.0F;
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.disableAlpha();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.shadeModel(7425);
        Tessellator t = Tessellator.getInstance();
        WorldRenderer w = t.getWorldRenderer();
        w.begin(7, DefaultVertexFormats.POSITION_COLOR);
        w.pos(right, top, 300.0D).color(r1, g1, b1, a1).endVertex();
        w.pos(left, top, 300.0D).color(r1, g1, b1, a1).endVertex();
        w.pos(left, bottom, 300.0D).color(r2, g2, b2, a2).endVertex();
        w.pos(right, bottom, 300.0D).color(r2, g2, b2, a2).endVertex();
        t.draw();
        GlStateManager.shadeModel(7424);
        GlStateManager.disableBlend();
        GlStateManager.enableAlpha();
        GlStateManager.enableTexture2D();
    }

    /** The vanilla 1.8.9 tooltip panel around the box x..x+w, y..y+h (purple edge, dark fill). */
    public static void tooltipPanel(int x, int y, int w, int h) {
        int bg = 0xF0100010;
        int l = x + 4, t = y + 4, cw = w - 8, ch = h - 8;
        gradient(l - 3, t - 4, l + cw + 3, t - 3, bg, bg);
        gradient(l - 3, t + ch + 3, l + cw + 3, t + ch + 4, bg, bg);
        gradient(l - 3, t - 3, l + cw + 3, t + ch + 3, bg, bg);
        gradient(l - 4, t - 3, l - 3, t + ch + 3, bg, bg);
        gradient(l + cw + 3, t - 3, l + cw + 4, t + ch + 3, bg, bg);
        int b1 = 0x505000FF;
        int b2 = (b1 & 0xFEFEFE) >> 1 | b1 & 0xFF000000;
        gradient(l - 3, t - 3 + 1, l - 3 + 1, t + ch + 3 - 1, b1, b2);
        gradient(l + cw + 2, t - 3 + 1, l + cw + 3, t + ch + 3 - 1, b1, b2);
        gradient(l - 3, t - 3, l + cw + 3, t - 3 + 1, b1, b1);
        gradient(l - 3, t + ch + 2, l + cw + 3, t + ch + 3, b2, b2);
    }

    /** A 1 px outline. */
    public static void outline(int x, int y, int w, int h, int color) {
        Gui.drawRect(x, y, x + w, y + 1, color);
        Gui.drawRect(x, y + h - 1, x + w, y + h, color);
        Gui.drawRect(x, y + 1, x + 1, y + h - 1, color);
        Gui.drawRect(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    /** A whole texture (of size texW x texH) drawn into x, y, w, h with alpha. */
    public static void image(ResourceLocation tex, int x, int y, int w, int h, int texW, int texH, float alpha) {
        mc().getTextureManager().bindTexture(tex);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.color(1.0F, 1.0F, 1.0F, alpha);
        Gui.drawScaledCustomSizeModalRect(x, y, 0, 0, texW, texH, w, h, texW, texH);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.disableBlend();
    }

    /** A whole GL texture (by id, of size texW x texH) drawn into x, y, w, h with alpha. */
    public static void image(int glId, int x, int y, int w, int h, int texW, int texH, float alpha) {
        GlStateManager.bindTexture(glId);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.color(1.0F, 1.0F, 1.0F, alpha);
        Gui.drawScaledCustomSizeModalRect(x, y, 0, 0, texW, texH, w, h, texW, texH);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.disableBlend();
    }

    /** A part of a GL texture (by id; u, v, uw, vh in a texW x texH texture) into x, y, w, h with alpha. */
    public static void image(int glId, int x, int y, int w, int h, float u, float v, int uw, int vh, int texW, int texH, float alpha) {
        GlStateManager.bindTexture(glId);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.color(1.0F, 1.0F, 1.0F, alpha);
        Gui.drawScaledCustomSizeModalRect(x, y, u, v, uw, vh, w, h, texW, texH);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.disableBlend();
    }

    /** A part of a texture (u, v, uw, vh in a texW x texH texture) into x, y, w, h. */
    public static void sprite(ResourceLocation tex, int x, int y, int w, int h, float u, float v, int uw, int vh, int texW, int texH) {
        mc().getTextureManager().bindTexture(tex);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        Gui.drawScaledCustomSizeModalRect(x, y, u, v, uw, vh, w, h, texW, texH);
        GlStateManager.disableBlend();
    }

    /** A vanilla inventory slot (18 x 18, from the chest texture). */
    public static void slot(int x, int y) {
        sprite(SLOT_TEXTURE, x, y, 18, 18, 7, 17, 18, 18, 256, 256);
    }

    /** The Packs icon (blue, or gold for Pack Enthusiasts): 8 x 8 cells in icons.png. */
    public static void badge(int x, int y, int size, boolean gold) {
        sprite(BADGES, x, y, size, size, gold ? 8 : 0, 0, 8, 8, 16, 8);
    }

    /** Corner Pack Enthusiast badge (12 x 12 dark plate + 8 x 8 gold emblem) for pack thumbnails. */
    public static void enthusiastBadge(int x, int y) {
        Gui.drawRect(x, y, x + 12, y + 12, 0xCC111111);
        badge(x + 2, y + 2, 8, true);
    }

    /** Sets a GUI projection for drawing at the end of a frame (outside any screen). */
    public static void setupOverlayProjection(Minecraft mc, ScaledResolution sr) {
        GlStateManager.viewport(0, 0, mc.displayWidth, mc.displayHeight);
        GlStateManager.clear(256);
        GlStateManager.matrixMode(5889);
        GlStateManager.loadIdentity();
        GlStateManager.ortho(0.0D, sr.getScaledWidth_double(), sr.getScaledHeight_double(), 0.0D, 1000.0D, 3000.0D);
        GlStateManager.matrixMode(5888);
        GlStateManager.loadIdentity();
        GlStateManager.translate(0.0F, 0.0F, -2000.0F);
        GlStateManager.disableLighting();
        GlStateManager.enableTexture2D();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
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

    /** Opens a trusted link in the browser (the way vanilla 1.8.9 opens links). */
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
