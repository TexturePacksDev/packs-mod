package gg.texturepacks.mod.gui.pack;

import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Mc;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import gg.texturepacks.mod.gui.tex.Textures;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Eight of the pack's item textures in vanilla inventory slots (the {@code container/slot}
 * sprite, so a GUI resource pack restyles them), with the vanilla slot highlight and the item's
 * vanilla name as tooltip. Empty slots until the pictures arrive.
 * <p>
 * The row spans the column like Get does: at double size (36 px slots, 32 px items, still whole
 * pixels) when the column is {@value #DOUBLE_W} wide, else plain slots spread with equal gaps. The
 * page sizes its column with {@link #fitWidth} so the row ends exactly on the buttons' right edge.
 */
public final class ItemSlots extends PacksWidget {
    public static final int SLOTS = 8;
    public static final int SLOT = 18;
    /** Column width at which the slots show at double size, edge to edge. */
    public static final int DOUBLE_W = SLOTS * SLOT * 2;
    private static final net.minecraft.resources.Identifier HIGHLIGHT_BACK =
            net.minecraft.resources.Identifier.withDefaultNamespace("container/slot_highlight_back");
    private static final net.minecraft.resources.Identifier HIGHLIGHT_FRONT =
            net.minecraft.resources.Identifier.withDefaultNamespace("container/slot_highlight_front");

    private final List<String> urls = new ArrayList<String>();
    private final List<Component> names = new ArrayList<Component>();
    private final List<FormattedCharSequence> tooltip = new ArrayList<FormattedCharSequence>(1);
    private int scale = 1;
    private int gap;

    public ItemSlots() {
        super(0, 0, SLOTS * SLOT, SLOT, Component.translatable("packs.pack.items"));
    }

    public void setItems(List<String> list) {
        urls.clear();
        names.clear();
        for (String url : list == null ? Collections.<String>emptyList() : list) {
            if (urls.size() >= SLOTS) break;
            urls.add(url);
            names.add(itemName(url));
        }
    }

    /** {@code .../diamond_sword.png} to the game's own "Diamond Sword", or null when unknown. */
    static Component itemName(String url) {
        if (url == null) return null;
        // The live API also hands out .../textures?path=assets%2Fminecraft%2Ftextures%2Fitem%2Fdiamond_sword.png&size=32.
        int q = url.indexOf("?path=");
        if (q < 0) q = url.indexOf("&path=");
        if (q >= 0) {
            int end = url.indexOf('&', q + 6);
            String path = url.substring(q + 6, end < 0 ? url.length() : end).replace("%2F", "/").replace("%2f", "/");
            url = path;
        }
        int slash = url.lastIndexOf('/');
        int dot = url.lastIndexOf('.');
        if (slash < 0 || dot <= slash + 1) return null;
        String id = url.substring(slash + 1, dot).toLowerCase(Locale.ROOT);
        if (!id.matches("[a-z0-9_]{1,64}")) return null;
        for (String prefix : new String[]{"item.minecraft.", "block.minecraft."}) {
            if (Language.getInstance().has(prefix + id)) return Component.translatable(prefix + id);
        }
        return null;
    }

    /**
     * The widest column width up to {@code w} that the row fills exactly: {@value #DOUBLE_W} at
     * double size, else eight plain slots and seven equal gaps.
     */
    public static int fitWidth(int w) {
        if (w >= DOUBLE_W) return DOUBLE_W;
        if (w < SLOTS * SLOT) return w;
        return SLOTS * SLOT + (SLOTS - 1) * ((w - SLOTS * SLOT) / (SLOTS - 1));
    }

    /** The row's height at a column width. */
    public static int heightFor(int w) {
        return w >= DOUBLE_W ? 2 * SLOT : SLOT;
    }

    /** Places the row at the top left of a column {@code w} wide. */
    public void layout(int x, int y, int w) {
        scale = w >= DOUBLE_W ? 2 : 1;
        int slot = SLOT * scale;
        gap = w > SLOTS * slot ? (w - SLOTS * slot) / (SLOTS - 1) : 0;
        setPosition(x, y);
        setWidth(SLOTS * slot + (SLOTS - 1) * gap);
        setHeight(slot);
    }

    /** The slot rectangles' left edges and size (tests): {x0, x1, ... x7, size}. */
    public int[] slotsForTest() {
        int[] out = new int[SLOTS + 1];
        for (int i = 0; i < SLOTS; i++) out[i] = getX() + i * (SLOT * scale + gap);
        out[SLOTS] = SLOT * scale;
        return out;
    }

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        long now = System.currentTimeMillis();
        int hovered = -1;
        int s = scale;
        int slot = SLOT * s;
        for (int i = 0; i < SLOTS; i++) {
            int x = getX() + i * (slot + gap);
            int y = getY();
            g.sprite(Ui.SLOT, x, y, slot, slot);
            boolean hot = mouseX >= x + s && mouseX < x + slot - s && mouseY >= y + s && mouseY < y + slot - s;
            if (hot) Mc.slotHighlightBack(g, x, y, s);
            if (i < urls.size()) {
                Textures.Tex tex = Textures.get().get(urls.get(i), PacksExecutors.PRIORITY_VISIBLE, false);
                if (tex != null && tex.ready()) Ui.cover(g, tex, x + s, y + s, 16 * s, 16 * s, now);
            }
            if (hot) {
                hovered = i;
                Mc.slotHighlightFront(g, x, y, slot, s);
            }
        }
        if (hovered >= 0 && hovered < names.size() && names.get(hovered) != null) {
            tooltip.clear();
            tooltip.add(names.get(hovered).getVisualOrderText());
            g.tooltip(tooltip, mouseX, mouseY);
        }
    }

    @Override
    public boolean isMouseOver(double mouseX, double mouseY) {
        return visible && mouseX >= getX() && mouseY >= getY() && mouseX < getX() + width && mouseY < getY() + height;
    }

    /** Not a stop for Tab: the slots only show pictures. */
    @Override
    public net.minecraft.client.gui.ComponentPath nextFocusPath(net.minecraft.client.gui.navigation.FocusNavigationEvent event) {
        return null;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, getMessage());
    }
}
