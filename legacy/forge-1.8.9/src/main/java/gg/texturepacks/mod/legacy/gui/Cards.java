package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.apply.LegacyApplier;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * A pack card in the Vanilla+ look on 1.8.9: square corners and no border, one size everywhere.
 * The full 16:9 picture on top (sharp through {@link CardArt}) on a flat placeholder tile while it
 * loads (never a spinner, never a layout shift), a dark info strip under it with the 16 px pack
 * icon, the white title, the gray author and, right-aligned on the author's line, the downloads
 * after a small pixel down-arrow. Small flat tags on the picture: the rank on the first home row,
 * the resolution, "ACTIVE" on a pack in use, the gold Pack Enthusiasts emblem. Hover or keyboard focus draws a 1 px white
 * frame outside the card; nothing else changes. The text is cut to the card's width once per card
 * and width, not every frame.
 */
public final class Cards {
    /** The flat tile under a picture while it loads. */
    public static final int PLACEHOLDER = Ui.PLACEHOLDER;
    /** Info strip height. */
    public static final int STRIP_H = 26;
    private static final int ICON = 16;
    /** The download icon (the website's arrow into a tray): 7 px wide and tall, then a 2 px gap to the count. */
    private static final int ARROW_W = 7;
    private static final int ARROW_GAP = 2;
    private static final int MUTED = 0xFF000000 | Ui.DARK_GREY;
    /** The font's own shadow colour for the muted gray. */
    private static final int MUTED_SHADOW = 0xFF000000 | (Ui.DARK_GREY & 0xFCFCFC) >> 2;
    private static final int MAX_LABELS = 512;
    private static final String[] RANKS = {"#1", "#2", "#3"};

    /** A card's lines cut to one width. */
    private static final class Labels {
        int width = -1;
        String title;
        String author;
        String downloads;
        int downloadsW;
        String res;
        boolean titleCut;
        int applierGen = Integer.MIN_VALUE;
        int libraryVersion = Integer.MIN_VALUE;
        boolean applied;
    }

    private static final Map<ModCard, Labels> LABELS = new IdentityHashMap<ModCard, Labels>();

    private Cards() {
    }

    /** Picture height: the full 16:9 picture. */
    public static int thumbHeight(int w) {
        return w * 9 / 16;
    }

    /** Height of a card. */
    public static int height(int w) {
        return thumbHeight(w) + STRIP_H;
    }

    /** Draws a card; {@code card} null draws the loading skeleton with the same geometry. */
    public static void draw(ModCard card, int x, int y, int w, boolean hovered) {
        draw(card, x, y, w, -1, hovered);
    }

    /**
     * Draws a card with its rank tag ({@code rank} 0 to 2 for "#1" to "#3", -1 for none);
     * {@code card} null draws the loading skeleton.
     */
    public static void draw(ModCard card, int x, int y, int w, int rank, boolean hovered) {
        int th = thumbHeight(w);
        int h = th + STRIP_H;
        if (hovered) Ui.hoverFrame(x, y, w, h);
        Gui.drawRect(x, y, x + w, y + th, PLACEHOLDER);
        Gui.drawRect(x, y + th, x + w, y + h, Ui.STRIP);
        if (card == null) {
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            return;
        }
        CardArt.draw(card, x, y, w, th);

        Labels l = labels(card, w);
        // Tags on the picture: the rank, the resolution, the in-use mark; the gold emblem at the right.
        int tx = x + 3;
        if (rank >= 0 && rank < RANKS.length) tx += Ui.tag(RANKS[rank], tx, y + 3, Ui.YELLOW) + 2;
        if (!l.res.isEmpty()) tx += Ui.tag(l.res, tx, y + 3, Ui.WHITE) + 2;
        if (l.applied) Ui.tag(Ui.upper(Ui.trOr("packs.card.active", "Active")), tx, y + 3, Ui.GREEN);
        if (card.enthusiast) Ui.enthusiastBadge(x + w - 15, y + 3);

        // The strip: icon, title, author with the downloads right-aligned on its line.
        int sy = y + th;
        int iconX = x + 4;
        int iconY = sy + (STRIP_H - ICON) / 2;
        Tex.Image icon = Tex.get().image(card.icon, false);
        if (!Tex.get().draw(icon, iconX, iconY, ICON, ICON)) {
            if (card.icon == null || (icon != null && icon.failed())) Ui.image(Ui.UNKNOWN_PACK, iconX, iconY, ICON, ICON, 64, 64, 1f);
            else Gui.drawRect(iconX, iconY, iconX + ICON, iconY + ICON, PLACEHOLDER);
        }
        int textX = iconX + ICON + 4;
        int top = sy + (STRIP_H - 18) / 2;
        Ui.text(l.title, textX, top, Ui.WHITE);
        Ui.text(l.author, textX, top + 10, Ui.GREY);
        if (l.downloadsW > 0) {
            int dx = x + w - 4 - l.downloadsW;
            downloadArrow(dx - ARROW_GAP - ARROW_W, top + 10);
            Ui.text(l.downloads, dx, top + 10, Ui.DARK_GREY);
        }
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** The 7 x 7 pixel download icon in muted gray with the font's shadow, lined up with the digits at y. */
    private static void downloadArrow(int x, int y) {
        arrow(x + 1, y + 1, MUTED_SHADOW);
        arrow(x, y, MUTED);
    }

    private static void arrow(int x, int y, int c) {
        Gui.drawRect(x + 3, y, x + 4, y + 5, c);
        Gui.drawRect(x + 1, y + 2, x + 2, y + 3, c);
        Gui.drawRect(x + 5, y + 2, x + 6, y + 3, c);
        Gui.drawRect(x + 2, y + 3, x + 3, y + 4, c);
        Gui.drawRect(x + 4, y + 3, x + 5, y + 4, c);
        Gui.drawRect(x, y + 4, x + 1, y + 6, c);
        Gui.drawRect(x + 6, y + 4, x + 7, y + 6, c);
        Gui.drawRect(x + 1, y + 6, x + 6, y + 7, c);
    }

    private static Labels labels(ModCard card, int w) {
        Labels l = LABELS.get(card);
        if (l == null) {
            // Cards come from lists that are replaced as a whole: drop everything rather than grow.
            if (LABELS.size() >= MAX_LABELS) LABELS.clear();
            l = new Labels();
            LABELS.put(card, l);
        }
        if (l.width != w) {
            int tw = Math.max(8, w - 4 - ICON - 4 - 4);
            l.width = w;
            l.title = Ui.trim(card.title, tw);
            l.titleCut = Ui.width(card.title) > tw;
            l.downloads = card.downloads > 0 ? Ui.count(card.downloads) : "";
            l.downloadsW = l.downloads.isEmpty() ? 0 : Ui.width(l.downloads);
            int aw = l.downloadsW > 0 ? tw - l.downloadsW - ARROW_GAP - ARROW_W - 6 : tw;
            if (aw < 24) {
                // Too narrow for both: the author keeps the line.
                l.downloads = "";
                l.downloadsW = 0;
                aw = tw;
            }
            l.author = Ui.trim(card.authorName(), aw);
            l.res = card.res > 0 ? card.res + "x" : "";
        }
        refreshApplied(card, l);
        return l;
    }

    /** The in-use mark, looked up again only when the pack stack or the library changed. */
    private static void refreshApplied(ModCard card, Labels l) {
        PacksCore core = LegacyClient.coreOrNull();
        if (core == null || card.slug == null) return;
        int gen = LegacyApplier.get().generation();
        int lib = core.library().version();
        if (gen == l.applierGen && lib == l.libraryVersion) return;
        l.applierGen = gen;
        l.libraryVersion = lib;
        l.applied = false;
        for (Library.Entry e : core.library().allOf(card.slug)) {
            if (LegacyApplier.get().isSelected(e.file)) {
                l.applied = true;
                break;
            }
        }
    }

    /** The language changed (resource reload): the lines are cut again. */
    static void clearCache() {
        LABELS.clear();
    }

    /** True when the full title does not fit the card (the card shows a tooltip then). */
    public static boolean titleCut(ModCard card, int w) {
        return card != null && labels(card, w).titleCut;
    }
}
