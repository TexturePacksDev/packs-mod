package gg.texturepacks.mod.ornithe.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.apply.OrnitheApplier;
import net.minecraft.client.gui.GuiElement;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Pack card renderer in the Vanilla+ look on Ornithe 1.8.9: the full 16:9 picture on top (sharp via
 * {@link CardArt}), a dark info strip below it (16 px icon, white name, gray author with the download count
 * right-aligned), flat corner tags, square corners and no border. Hover or focus adds a 1 px white frame
 * outside the card; nothing else changes. One card size everywhere; Trending adds "#1" to "#3" rank tags.
 */
public final class Cards {
    /** Info strip height under the picture. */
    public static final int TEXT_H = 26;
    private static final int ICON = 16;
    private static final int MAX_LABELS = 512;
    private static final String[] RANKS = {"#1", "#2", "#3"};
    private static final int[] RANK_W = new int[RANKS.length];

    private static String activeLabel;
    private static int activeLabelW;

    private static final class Labels {
        int width = -1;
        String title;
        String author;
        String res;
        int resW;
        String downloads;
        int downloadsW;
        boolean titleCut;
        int applierGen = Integer.MIN_VALUE;
        int libraryVersion = Integer.MIN_VALUE;
        int likesVersion = Integer.MIN_VALUE;
        boolean applied;
        boolean liked;
    }

    private static final Map<ModCard, Labels> LABELS = new IdentityHashMap<ModCard, Labels>();

    private Cards() {
    }

    /** Picture height: the full 16:9 picture. */
    public static int thumbHeight(int w) {
        return w * 9 / 16;
    }

    public static int height(int w) {
        return thumbHeight(w) + TEXT_H;
    }

    /** A card without a rank tag. */
    public static void draw(ModCard card, int x, int y, int w, boolean hovered) {
        draw(card, x, y, w, hovered, -1);
    }

    /** A card; {@code rank} 0 to 2 adds the "#1" to "#3" tag (Trending), -1 none. */
    public static void draw(ModCard card, int x, int y, int w, boolean hovered, int rank) {
        int th = thumbHeight(w);
        int sy = y + th;
        GuiElement.fill(x, y, x + w, sy, Ui.PLACEHOLDER);
        GuiElement.fill(x, sy, x + w, sy + TEXT_H, Ui.STRIP);
        if (card == null) {
            Ui.resetColor();
            return;
        }
        CardArt.draw(card, x, y, w, th);
        Labels l = labels(card, w);

        int tx = x + 2;
        if (rank >= 0 && rank < RANKS.length) {
            if (RANK_W[rank] == 0) RANK_W[rank] = Ui.width(RANKS[rank]);
            tx += Ui.tag(tx, y + 2, RANKS[rank], RANK_W[rank], Ui.YELLOW) + 2;
        }
        if (!l.res.isEmpty()) tx += Ui.tag(tx, y + 2, l.res, l.resW, Ui.WHITE) + 2;
        if (l.applied) Ui.tag(tx, y + 2, activeLabel, activeLabelW, Ui.GREEN);
        int rx = x + w - 2;
        if (card.enthusiast) {
            rx -= 12;
            Ui.enthusiastBadge(rx, y + 2);
            rx -= 2;
        }
        if (l.liked) Ui.heartBadge(rx - Ui.TAG_H, y + 2);

        int ix = x + 4;
        int iy = sy + (TEXT_H - ICON) / 2;
        Tex.Image icon = Tex.get().image(card.icon, false);
        if (!Tex.get().draw(icon, ix, iy, ICON, ICON)) {
            if (card.icon == null || (icon != null && icon.failed())) Ui.image(Ui.UNKNOWN_PACK, ix, iy, ICON, ICON, 64, 64, 1f);
            else GuiElement.fill(ix, iy, ix + ICON, iy + ICON, Ui.PLACEHOLDER);
        }
        int textX = ix + ICON + 4;
        int lineY = sy + (TEXT_H - 18) / 2;
        Ui.text(l.title, textX, lineY, Ui.WHITE);
        Ui.text(l.author, textX, lineY + 10, Ui.GREY);
        if (l.downloadsW > 0) {
            int dx = x + w - 4 - l.downloadsW;
            Ui.downloadIcon(dx - 9, lineY + 10, Ui.TEXT_MUTED);
            Ui.text(l.downloads, dx, lineY + 10, Ui.DARK_GREY);
        }
        if (hovered) Ui.hoverFrame(x, y, w, th + TEXT_H);
        Ui.resetColor();
    }

    private static Labels labels(ModCard card, int w) {
        Labels l = LABELS.get(card);
        if (l == null) {
            if (LABELS.size() >= MAX_LABELS) LABELS.clear();
            l = new Labels();
            LABELS.put(card, l);
        }
        if (l.width != w) {
            l.width = w;
            l.downloads = card.downloads > 0 ? Ui.count(card.downloads) : "";
            l.downloadsW = l.downloads.isEmpty() ? 0 : Ui.width(l.downloads);
            int tw = Math.max(8, w - 4 - ICON - 4 - 4);
            l.title = Ui.trim(card.title, tw);
            l.author = Ui.trim(card.authorName(), tw - (l.downloadsW > 0 ? l.downloadsW + 9 + 6 : 0));
            l.res = card.res > 0 ? card.res + "x" : "";
            l.resW = l.res.isEmpty() ? 0 : Ui.width(l.res);
            l.titleCut = Ui.width(card.title) > tw;
        }
        refreshState(card, l);
        return l;
    }

    /** Applied and liked marks, recomputed only when the pack stack, the library or the likes change. */
    private static void refreshState(ModCard card, Labels l) {
        PacksCore core = OrnitheClient.coreOrNull();
        if (core == null || card.slug == null) return;
        int gen = OrnitheApplier.get().generation();
        int lib = core.library().version();
        int likes = core.likes().version();
        if (gen == l.applierGen && lib == l.libraryVersion && likes == l.likesVersion) return;
        l.applierGen = gen;
        l.libraryVersion = lib;
        l.likesVersion = likes;
        l.liked = core.likes().contains(card.slug);
        l.applied = false;
        for (Library.Entry e : core.library().allOf(card.slug)) {
            if (OrnitheApplier.get().isSelected(e.file)) {
                l.applied = true;
                break;
            }
        }
        if (l.applied && activeLabel == null) {
            activeLabel = Ui.upper(Ui.trOr("packs.card.active", "Active"));
            activeLabelW = Ui.width(activeLabel);
        }
    }

    static void clearCache() {
        LABELS.clear();
        activeLabel = null;
        for (int i = 0; i < RANK_W.length; i++) RANK_W[i] = 0;
    }

    public static boolean titleCut(ModCard card, int w) {
        return card != null && labels(card, w).titleCut;
    }
}
