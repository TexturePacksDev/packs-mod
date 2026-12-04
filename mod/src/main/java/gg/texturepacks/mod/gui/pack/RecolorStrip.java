package gg.texturepacks.mod.gui.pack;

import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import gg.texturepacks.mod.gui.tex.Textures;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.FocusNavigationEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The recolor preview: eight item textures in vanilla inventory slots. Before a colour is chosen
 * it shows the pack's own items; then the server's preview strip (one PNG of eight tiles). While a
 * new colour loads the previous picture stays, a little faded, so the slots never blink empty.
 */
public final class RecolorStrip extends PacksWidget {
    private final List<String> originals = new ArrayList<String>();
    private String current;
    private String previous;

    private int scale = 1;
    private int gap = 2;

    public RecolorStrip(List<String> items) {
        super(0, 0, ItemSlots.SLOTS * ItemSlots.SLOT, ItemSlots.SLOT, Component.translatable("packs.recolor.preview"));
        for (String url : items == null ? Collections.<String>emptyList() : items) {
            if (originals.size() < ItemSlots.SLOTS) originals.add(url);
        }
    }

    /** Lays out the eight slots at 2x (36 px) when {@code w} fits, else 1x (18 px), with gaps of up to 4 px. */
    public void layout(int x, int y, int w) {
        scale = w >= ItemSlots.DOUBLE_W ? 2 : 1;
        int slot = ItemSlots.SLOT * scale;
        gap = w > ItemSlots.SLOTS * slot ? Math.min(4, (w - ItemSlots.SLOTS * slot) / (ItemSlots.SLOTS - 1)) : 0;
        int used = ItemSlots.SLOTS * slot + (ItemSlots.SLOTS - 1) * gap;
        setPosition(x + Math.max(0, (w - used) / 2), y);
        setWidth(used);
        setHeight(slot);
    }

    /** Shows the preview strip at this URL (the previous one stays until it is ready). */
    public void show(String url) {
        if (url == null || url.equals(current)) return;
        if (current != null) {
            Textures.Tex was = Textures.get().get(current, PacksExecutors.PRIORITY_VISIBLE, false);
            if (was != null && was.ready()) previous = current;
        }
        current = url;
    }

    /** The chosen colour's strip is on screen. */
    public boolean ready() {
        if (current == null) return false;
        Textures.Tex tex = Textures.get().get(current, PacksExecutors.PRIORITY_VISIBLE, false);
        return tex != null && tex.ready();
    }

    /** True while a newly chosen recolor strip is still fetching/decoding. */
    public boolean loading() {
        return current != null && !ready();
    }

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        long now = System.currentTimeMillis();
        Textures.Tex strip = null;
        if (current != null) {
            Textures.Tex tex = Textures.get().get(current, PacksExecutors.PRIORITY_VISIBLE, false);
            if (tex != null && tex.ready()) strip = tex;
            else if (previous != null) {
                Textures.Tex old = Textures.get().get(previous, PacksExecutors.PRIORITY_VISIBLE, false);
                if (old != null && old.ready()) strip = old;
            }
        }
        int s = scale;
        int slot = ItemSlots.SLOT * s;
        int icon = 16 * s;
        boolean waiting = loading();
        for (int i = 0; i < ItemSlots.SLOTS; i++) {
            int x = getX() + i * (slot + gap);
            int y = getY();
            g.sprite(Ui.SLOT, x, y, slot, slot);
            if (strip != null) {
                float u0 = i / (float) ItemSlots.SLOTS;
                float u1 = (i + 1) / (float) ItemSlots.SLOTS;
                g.texture(strip.id(), x + s, y + s, icon, icon, u0, 0f, u1, 1f, strip.width(), strip.height(), waiting ? 0.65f : 1f);
            } else if (i < originals.size()) {
                Textures.Tex tex = Textures.get().get(originals.get(i), PacksExecutors.PRIORITY_VISIBLE, false);
                // An empty slot until the item's picture arrives.
                if (tex != null && tex.ready()) Ui.cover(g, tex, x + s, y + s, icon, icon, now);
            }
        }
    }

    @Override
    public ComponentPath nextFocusPath(FocusNavigationEvent event) {
        return null;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, getMessage());
    }
}
