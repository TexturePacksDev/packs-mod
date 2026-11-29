package gg.texturepacks.mod.ornithe.gui;

import gg.texturepacks.mod.core.api.dto.ModCard;
import net.minecraft.client.gui.GuiElement;

import java.util.IdentityHashMap;
import java.util.Map;

/** Pack card renderer in the 1.8.9 vanilla look, with corner gold badge for Pack Enthusiast packs. */
public final class Cards {
    public static final int PLACEHOLDER = 0xFF181818;
    public static final int FRAME = 0xFF000000;
    public static final int TEXT_H = 34;
    private static final int MAX_LABELS = 512;

    private static final class Labels {
        int width = -1;
        String title;
        String author;
        String meta;
        boolean titleCut;
    }

    private static final Map<ModCard, Labels> LABELS = new IdentityHashMap<ModCard, Labels>();

    private Cards() {
    }

    public static int thumbHeight(int w) {
        return w * 9 / 16;
    }

    public static int height(int w) {
        return thumbHeight(w) + TEXT_H;
    }

    public static void draw(ModCard card, int x, int y, int w, boolean hovered) {
        int th = thumbHeight(w);
        int frame = hovered ? 0xFFFFFFFF : FRAME;
        GuiElement.fill(x - 1, y - 1, x + w + 1, y + th + 1, frame);
        GuiElement.fill(x, y, x + w, y + th, PLACEHOLDER);
        if (card == null) {
            GuiElement.fill(x, y + th + 5, x + 24, y + th + 29, PLACEHOLDER);
            GuiElement.fill(x + 28, y + th + 5, x + 28 + Math.min(80, w - 32), y + th + 12, PLACEHOLDER);
            GuiElement.fill(x + 28, y + th + 16, x + 28 + Math.min(50, w - 32), y + th + 22, PLACEHOLDER);
            return;
        }
        Tex.get().draw(Tex.get().image(card.thumb, true), x, y, w, th);
        if (card.enthusiast) Ui.enthusiastBadge(x + w - 14, y + 2);
        Tex.Image icon = Tex.get().image(card.icon, false);
        if (!Tex.get().draw(icon, x, y + th + 5, 24, 24)) {
            if (card.icon == null || (icon != null && icon.failed())) Ui.image(Ui.UNKNOWN_PACK, x, y + th + 5, 24, 24, 64, 64, 1f);
            else GuiElement.fill(x, y + th + 5, x + 24, y + th + 29, PLACEHOLDER);
        }
        int tx = x + 28;
        Labels l = labels(card, w);
        Ui.text(l.title, tx, y + th + 4, Ui.WHITE);
        Ui.text(l.author, tx, y + th + 14, Ui.GREY);
        Ui.text(l.meta, tx, y + th + 24, Ui.GREY);
    }

    private static Labels labels(ModCard card, int w) {
        Labels l = LABELS.get(card);
        if (l == null) {
            if (LABELS.size() >= MAX_LABELS) LABELS.clear();
            l = new Labels();
            LABELS.put(card, l);
        }
        if (l.width != w) {
            int tw = w - 28;
            l.width = w;
            l.title = Ui.trim(card.title, tw);
            l.author = Ui.trim(card.authorName(), tw);
            l.meta = Ui.trim(meta(card), tw);
            l.titleCut = Ui.width(card.title) > tw;
        }
        return l;
    }

    static void clearCache() {
        LABELS.clear();
    }

    public static String meta(ModCard card) {
        StringBuilder sb = new StringBuilder();
        if (card.res > 0) sb.append(card.res).append('x');
        if (card.ver != null && !card.ver.isEmpty()) {
            if (sb.length() > 0) sb.append(Ui.tr("packs.separator"));
            sb.append(card.ver);
        }
        return sb.toString();
    }

    public static boolean titleCut(ModCard card, int w) {
        return card != null && labels(card, w).titleCut;
    }
}
