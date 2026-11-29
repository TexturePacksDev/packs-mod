package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.tex.Textures;
import gg.texturepacks.mod.social.Badges;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.text.NumberFormat;
import java.util.Locale;

/** Small shared pieces of the Packs UI: sprites, text trimming, number and card lines. */
public final class Ui {
    /** The flat dark tile shown where an image is still loading (never a spinner). */
    public static final int PLACEHOLDER = 0x66000000;
    public static final int FRAME = 0xFF000000;
    public static final int FRAME_HOT = 0xFFFFFFFF;
    public static final int FRAME_GOLD = 0xFF000000 | Colors.GOLD;

    public static final Identifier BUTTON = Identifier.withDefaultNamespace("widget/button");
    public static final Identifier BUTTON_HOT = Identifier.withDefaultNamespace("widget/button_highlighted");
    public static final Identifier BUTTON_OFF = Identifier.withDefaultNamespace("widget/button_disabled");
    public static final Identifier SCROLLER = Identifier.withDefaultNamespace("widget/scroller");
    public static final Identifier SCROLLER_BACKGROUND = Identifier.withDefaultNamespace("widget/scroller_background");
    public static final Identifier SLOT = Identifier.withDefaultNamespace("container/slot");
    public static final Identifier HEART = Identifier.withDefaultNamespace("hud/heart/full");
    public static final Identifier HEART_CONTAINER = Identifier.withDefaultNamespace("hud/heart/container");
    public static final Identifier PACKS_ICON = Identifier.fromNamespaceAndPath("packs", "icon/packs");
    public static final Identifier TAB_HEADER_BACKGROUND = Identifier.withDefaultNamespace("textures/gui/tab_header_background.png");
    /** Vanilla's icon for a pack without one (the same the Resource Packs screen shows). */
    public static final Identifier UNKNOWN_PACK = Identifier.withDefaultNamespace("textures/misc/unknown_pack.png");
    public static final Identifier MENU_LIST_BACKGROUND = Identifier.withDefaultNamespace("textures/gui/menu_list_background.png");
    public static final Identifier INWORLD_MENU_LIST_BACKGROUND = Identifier.withDefaultNamespace("textures/gui/inworld_menu_list_background.png");

    public static final int SCROLLBAR_W = 6;

    public static final String ELLIPSIS = "...";

    private Ui() {
    }

    /** {@code text} cut to {@code width} pixels with "..." when it does not fit. */
    public static String trim(Font font, String text, int width) {
        if (text == null) return "";
        if (font.width(text) <= width) return text;
        int room = Math.max(0, width - font.width(ELLIPSIS));
        return font.plainSubstrByWidth(text, room) + ELLIPSIS;
    }

    /** 5120 as "5,120" in the player's locale. */
    public static String number(long n) {
        return NumberFormat.getIntegerInstance(Locale.getDefault()).format(n);
    }

    /** The small card line {@code 16x · 1.8.9}, leaving out what the pack does not have. */
    public static String cardMeta(ModCard card) {
        // Only the resolution: most of the catalog is made for 1.8.9, and "1.8.9" on a card read as
        // "not for my version". The pack page says what it was made for and what it works on.
        return card.res > 0 ? card.res + "x" : "";
    }

    /** A wait as "6 h", "25 min" or "1 min" (resets, cooldowns). */
    public static String duration(long millis) {
        long minutes = Math.max(1, (millis + 59_999) / 60_000);
        if (minutes >= 60) return Component.translatable("packs.time.hours", (minutes + 30) / 60).getString();
        return Component.translatable("packs.time.minutes", minutes).getString();
    }

    /** Human size: 31.2 MB, 640 KB. */
    public static String size(long bytes) {
        if (bytes <= 0) return "";
        if (bytes >= 1024L * 1024L) {
            double mb = bytes / (1024.0 * 1024.0);
            return (mb >= 10 ? String.valueOf(Math.round(mb)) : String.format(Locale.ROOT, "%.1f", mb)) + " MB";
        }
        return Math.max(1, Math.round(bytes / 1024.0)) + " KB";
    }

    public static boolean reduceMotion() {
        PacksCore core = PacksClient.coreOrNull();
        return core != null && core.settings().reduceMotion;
    }

    /**
     * Draws a texture to fill the rectangle, cropping the longer side so it is never stretched
     * (16:9 screenshots in 16:9 frames are drawn whole).
     */
    public static void cover(Gfx g, Textures.Tex tex, int x, int y, int w, int h, long nowMs) {
        float imgAspect = tex.width() / (float) Math.max(1, tex.height());
        float boxAspect = w / (float) Math.max(1, h);
        float u0 = 0f, v0 = 0f, u1 = 1f, v1 = 1f;
        if (imgAspect > boxAspect + 0.01f) {
            float keep = boxAspect / imgAspect;
            u0 = (1f - keep) / 2f;
            u1 = u0 + keep;
        } else if (imgAspect < boxAspect - 0.01f) {
            float keep = imgAspect / boxAspect;
            v0 = (1f - keep) / 2f;
            v1 = v0 + keep;
        }
        g.texture(tex.id(), x, y, w, h, u0, v0, u1, v1, tex.width(), tex.height(), tex.alpha(nowMs, reduceMotion()));
    }

    /** A remote image filling the box, or the flat placeholder until it is uploaded. */
    public static void image(Gfx g, String url, int priority, boolean linear, int x, int y, int w, int h, long nowMs) {
        Textures.Tex tex = Textures.get().get(url, priority, linear);
        if (tex != null && tex.ready()) {
            cover(g, tex, x, y, w, h, nowMs);
        } else {
            g.fill(x, y, x + w, y + h, PLACEHOLDER);
        }
    }

    /** The tile of a pack without a picture: dark, never a light block. */
    public static final int NO_PICTURE = 0xFF141414;

    /**
     * A card or gallery picture: the image, the flat placeholder while it loads, and for a pack
     * without a picture (none, or it failed) its icon centred on a dark tile.
     */
    public static void picture(Gfx g, String url, String iconUrl, int priority, int x, int y, int w, int h, long nowMs) {
        Textures.Tex tex = url == null || url.isEmpty() ? null : Textures.get().get(url, priority, true);
        if (tex != null && tex.ready()) {
            cover(g, tex, x, y, w, h, nowMs);
        } else if (tex == null || tex.failed()) {
            noPicture(g, iconUrl, priority, x, y, w, h, nowMs);
        } else {
            g.fill(x, y, x + w, y + h, PLACEHOLDER);
        }
    }

    /** The pack's icon centred on a dark tile (sizes in steps of 16, so the pixel art stays sharp). */
    public static void noPicture(Gfx g, String iconUrl, int priority, int x, int y, int w, int h, long nowMs) {
        g.fill(x, y, x + w, y + h, NO_PICTURE);
        int size = Math.min(128, (Math.min(w, h) * 2 / 3) / 16 * 16);
        if (size >= 16) packIcon(g, iconUrl, priority, x + (w - size) / 2, y + (h - size) / 2, size, nowMs);
    }

    /** A pack icon: the image, a flat tile while it loads, vanilla's unknown pack icon when there is none. */
    public static void packIcon(Gfx g, String url, int priority, int x, int y, int size, long nowMs) {
        // Pixel art: nearest filtering, like the vanilla Resource Packs list.
        Textures.Tex tex = Textures.get().get(url, priority, false);
        if (tex != null && tex.ready()) {
            cover(g, tex, x, y, size, size, nowMs);
        } else if (tex == null || tex.failed()) {
            g.texture(UNKNOWN_PACK, x, y, size, size, 0f, 0f, 1f, 1f, 128, 128, 1f);
        } else {
            g.fill(x, y, x + size, y + size, PLACEHOLDER);
        }
    }

    /** Small dark corner badge with the gold Pack Enthusiast icon (used instead of a gold border). */
    public static void enthusiastBadge(Gfx g, int rightEdge, int topY) {
        int size = 12;
        int bx = rightEdge - size - 3;
        int by = topY + 3;
        g.fill(bx, by, bx + size, by + size, 0xC8000000);
        g.outline(bx, by, size, size, 0x99000000);
        g.text(Badges.ENTHUSIAST_ICON, bx + 2, by + 2, Colors.TEXT, false);
    }

    /** A vanilla button face (sprite plus centred label), for buttons drawn inside a panel. */
    public static void buttonFace(Gfx g, int x, int y, int w, int h, Component label, boolean hot, boolean active) {
        g.sprite(!active ? BUTTON_OFF : (hot ? BUTTON_HOT : BUTTON), x, y, w, h);
        g.centeredText(label, x + w / 2, y + (h - 8) / 2, active ? Colors.TEXT : Colors.SECONDARY);
    }

    /** Vanilla scrollbar: background track and scroller sprites, sized like vanilla lists. */
    public static void scrollbar(Gfx g, int x, int y, int h, double scroll, int contentH) {
        if (contentH <= h) return;
        int max = contentH - h;
        int scrollerH = Math.max(32, Math.min(h - 8, (int) ((long) h * h / contentH)));
        int scrollerY = y + (int) Math.round(scroll * (h - scrollerH) / (double) max);
        g.sprite(SCROLLER_BACKGROUND, x, y, SCROLLBAR_W, h);
        g.sprite(SCROLLER, x, scrollerY, SCROLLBAR_W, scrollerH);
    }

    /** Scroll position for a scrollbar drag to {@code mouseY}. */
    public static double scrollForDrag(double mouseY, int y, int h, int contentH, double grabOffset) {
        int max = Math.max(0, contentH - h);
        int scrollerH = Math.max(32, Math.min(h - 8, (int) ((long) h * h / Math.max(1, contentH))));
        double track = Math.max(1, h - scrollerH);
        double top = mouseY - grabOffset - y;
        return Math.max(0, Math.min(max, top / track * max));
    }

    public static double scrollerTop(int y, int h, double scroll, int contentH) {
        int max = Math.max(1, contentH - h);
        int scrollerH = Math.max(32, Math.min(h - 8, (int) ((long) h * h / Math.max(1, contentH))));
        return y + scroll * (h - scrollerH) / max;
    }
}
