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

import java.io.File;
import java.net.URI;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Drawing and text helpers in the 1.8.9 vanilla language (Argentum/Cera GL-state safe). */
public final class Ui {
    public static final int WHITE = 0xFFFFFF;
    public static final int GREY = 0xA0A0A0;
    public static final int DARK_GREY = 0x808080;
    public static final int GOLD = 0xFFAA00;
    public static final int YELLOW = 0xFFFF55;
    public static final int GREEN = 0x55FF55;
    public static final int RED = 0xFF5555;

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

    public static void text(String s, int x, int y, int color) {
        font().drawWithShadow(s, x, y, color);
    }

    public static void centered(String s, int cx, int y, int color) {
        TextRenderer f = font();
        f.drawWithShadow(s, cx - f.getWidth(s) / 2, y, color);
    }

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
        mc().getSoundManager().play(SimpleSoundInstance.of(new Identifier("gui.button.press"), 1.0F));
    }

    // ------------------------------------------------------------------ frames and panels

    public static void dirt(int left, int top, int right, int bottom, int shade, float scrollY) {
        Tesselator t = Tesselator.getInstance();
        BufferBuilder w = t.getBuffer();
        mc().getTextureManager().bind(GuiElement.BACKGROUND_LOCATION);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        float s = 32.0F;
        w.begin(7, DefaultVertexFormat.POSITION_TEX_COLOR);
        w.vertex(left, bottom, 0.0D).texture(left / s, (bottom + scrollY) / s).color(shade, shade, shade, 255).nextVertex();
        w.vertex(right, bottom, 0.0D).texture(right / s, (bottom + scrollY) / s).color(shade, shade, shade, 255).nextVertex();
        w.vertex(right, top, 0.0D).texture(right / s, (top + scrollY) / s).color(shade, shade, shade, 255).nextVertex();
        w.vertex(left, top, 0.0D).texture(left / s, (top + scrollY) / s).color(shade, shade, shade, 255).nextVertex();
        t.end();
    }

    public static void bands(int width, int height, int top, int bottom) {
        GlStateManager.disableDepthTest();
        dirt(0, 0, width, top, 64, 0);
        dirt(0, bottom, width, height, 64, 0);
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(770, 771, 0, 1);
        GlStateManager.disableAlphaTest();
        GlStateManager.shadeModel(7425);
        GlStateManager.disableTexture();
        Tesselator t = Tesselator.getInstance();
        BufferBuilder w = t.getBuffer();
        w.begin(7, DefaultVertexFormat.POSITION_TEX_COLOR);
        w.vertex(0, top + 4, 0.0D).texture(0.0D, 1.0D).color(0, 0, 0, 0).nextVertex();
        w.vertex(width, top + 4, 0.0D).texture(1.0D, 1.0D).color(0, 0, 0, 0).nextVertex();
        w.vertex(width, top, 0.0D).texture(1.0D, 0.0D).color(0, 0, 0, 255).nextVertex();
        w.vertex(0, top, 0.0D).texture(0.0D, 0.0D).color(0, 0, 0, 255).nextVertex();
        t.end();
        w.begin(7, DefaultVertexFormat.POSITION_TEX_COLOR);
        w.vertex(0, bottom, 0.0D).texture(0.0D, 1.0D).color(0, 0, 0, 255).nextVertex();
        w.vertex(width, bottom, 0.0D).texture(1.0D, 1.0D).color(0, 0, 0, 255).nextVertex();
        w.vertex(width, bottom - 4, 0.0D).texture(1.0D, 0.0D).color(0, 0, 0, 0).nextVertex();
        w.vertex(0, bottom - 4, 0.0D).texture(0.0D, 0.0D).color(0, 0, 0, 0).nextVertex();
        t.end();
        GlStateManager.enableTexture();
        GlStateManager.shadeModel(7424);
        GlStateManager.enableAlphaTest();
        GlStateManager.disableBlend();
    }

    public static void scrollbar(int x, int top, int bottom, int contentHeight, float scroll) {
        int view = bottom - top;
        int max = Math.max(0, contentHeight - view);
        if (max <= 0) return;
        int thumb = view * view / contentHeight;
        thumb = Math.max(32, Math.min(view - 8, thumb));
        int y = (int) (scroll * (view - thumb) / max) + top;
        if (y < top) y = top;
        GuiElement.fill(x, top, x + 6, bottom, 0xFF000000);
        GuiElement.fill(x, y, x + 6, y + thumb, 0xFF808080);
        GuiElement.fill(x, y, x + 5, y + thumb - 1, 0xFFC0C0C0);
    }

    public static void gradient(int left, int top, int right, int bottom, int startColor, int endColor) {
        float a1 = (startColor >> 24 & 255) / 255.0F, r1 = (startColor >> 16 & 255) / 255.0F, g1 = (startColor >> 8 & 255) / 255.0F, b1 = (startColor & 255) / 255.0F;
        float a2 = (endColor >> 24 & 255) / 255.0F, r2 = (endColor >> 16 & 255) / 255.0F, g2 = (endColor >> 8 & 255) / 255.0F, b2 = (endColor & 255) / 255.0F;
        GlStateManager.disableTexture();
        GlStateManager.enableBlend();
        GlStateManager.disableAlphaTest();
        GlStateManager.blendFuncSeparate(770, 771, 1, 0);
        GlStateManager.shadeModel(7425);
        Tesselator t = Tesselator.getInstance();
        BufferBuilder w = t.getBuffer();
        w.begin(7, DefaultVertexFormat.POSITION_COLOR);
        w.vertex(right, top, 300.0D).color(r1, g1, b1, a1).nextVertex();
        w.vertex(left, top, 300.0D).color(r1, g1, b1, a1).nextVertex();
        w.vertex(left, bottom, 300.0D).color(r2, g2, b2, a2).nextVertex();
        w.vertex(right, bottom, 300.0D).color(r2, g2, b2, a2).nextVertex();
        t.end();
        GlStateManager.shadeModel(7424);
        GlStateManager.disableBlend();
        GlStateManager.enableAlphaTest();
        GlStateManager.enableTexture();
    }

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

    public static void outline(int x, int y, int w, int h, int color) {
        GuiElement.fill(x, y, x + w, y + 1, color);
        GuiElement.fill(x, y + h - 1, x + w, y + h, color);
        GuiElement.fill(x, y + 1, x + 1, y + h - 1, color);
        GuiElement.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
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

    public static void slot(int x, int y) {
        sprite(SLOT_TEXTURE, x, y, 18, 18, 7, 17, 18, 18, 256, 256);
    }

    public static void badge(int x, int y, int size, boolean gold) {
        sprite(BADGES, x, y, size, size, gold ? 8 : 0, 0, 8, 8, 16, 8);
    }

    public static void enthusiastBadge(int x, int y) {
        GuiElement.fill(x, y, x + 12, y + 12, 0xCC111111);
        badge(x + 2, y + 2, 8, true);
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
