package gg.texturepacks.mod.gui.pack;

import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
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
 * sprite, so a GUI resource pack restyles them), with vanilla's white slot highlight on hover and
 * the item's vanilla name as tooltip. Empty slots until the pictures arrive.
 * <p>
 * The slots touch like in a vanilla inventory (no gaps) and start on the column's left edge:
 * plain 18 px slots, double size (36 px slots, 32 px items, still whole pixels) only when the
 * column is {@value #DOUBLE_W} wide. A column narrower than eight plain slots gets two rows of four.
 */
public final class ItemSlots extends PacksWidget {
    public static final int SLOTS = 8;
    public static final int SLOT = 18;
    /** Column width at which the slots show at double size, edge to edge. */
    public static final int DOUBLE_W = SLOTS * SLOT * 2;
    /** Vanilla's hovered-slot highlight, drawn over the item. */
    private static final int HIGHLIGHT = 0x80FFFFFF;

    private final List<String> urls = new ArrayList<String>();
    /** Per item its tooltip (the game's name), or null when the item is not known. */
    private final List<List<FormattedCharSequence>> tooltips = new ArrayList<List<FormattedCharSequence>>();
    private int scale = 1;
    private int columns = SLOTS;

    public ItemSlots() {
        super(0, 0, SLOTS * SLOT, SLOT, Component.translatable("packs.pack.items"));
    }

    public void setItems(List<String> list) {
        urls.clear();
        tooltips.clear();
        for (String url : list == null ? Collections.<String>emptyList() : list) {
            if (urls.size() >= SLOTS) break;
            urls.add(url);
            Component name = itemName(url);
            tooltips.add(name == null ? null : Collections.singletonList(name.getVisualOrderText()));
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

    /** Slots per row in a column {@code w} wide: all eight, or four when they do not fit. */
    private static int columnsFor(int w) {
        return w >= SLOTS * SLOT ? SLOTS : SLOTS / 2;
    }

    /** The slots' height in a column {@code w} wide. */
    public static int heightFor(int w) {
        int rows = (SLOTS + columnsFor(w) - 1) / columnsFor(w);
        return rows * SLOT * (w >= DOUBLE_W ? 2 : 1);
    }

    /** Places the slots from the column's left edge, touching (2x slots when the column is {@value #DOUBLE_W} wide). */
    public void layout(int x, int y, int w) {
        scale = w >= DOUBLE_W ? 2 : 1;
        columns = columnsFor(w);
        int slot = SLOT * scale;
        setPosition(x, y);
        setWidth(columns * slot);
        setHeight(heightFor(w));
    }

    private int slotX(int i) {
        return getX() + (i % columns) * SLOT * scale;
    }

    private int slotY(int i) {
        return getY() + (i / columns) * SLOT * scale;
    }

    /** The slot rectangles' left edges and size (tests): {x0, x1, ... x7, size}. */
    public int[] slotsForTest() {
        int[] out = new int[SLOTS + 1];
        for (int i = 0; i < SLOTS; i++) out[i] = slotX(i);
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
            int x = slotX(i);
            int y = slotY(i);
            boolean hot = mouseX >= x && mouseX < x + slot && mouseY >= y && mouseY < y + slot;
            g.sprite(Ui.SLOT, x, y, slot, slot);
            if (i < urls.size()) {
                Textures.Tex tex = Textures.get().get(urls.get(i), PacksExecutors.PRIORITY_VISIBLE, false);
                if (tex != null && tex.ready()) Ui.cover(g, tex, x + s, y + s, 16 * s, 16 * s, now);
            }
            if (hot) {
                g.fill(x + s, y + s, x + s + 16 * s, y + s + 16 * s, HIGHLIGHT);
                hovered = i;
            }
        }
        if (hovered >= 0 && hovered < tooltips.size() && tooltips.get(hovered) != null) {
            g.tooltip(tooltips.get(hovered), mouseX, mouseY);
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
