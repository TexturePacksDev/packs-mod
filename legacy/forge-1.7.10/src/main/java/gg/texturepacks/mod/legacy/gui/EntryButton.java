package gg.texturepacks.mod.legacy.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

import java.lang.ref.WeakReference;

/**
 * The buttons Packs puts on other screens. It carries out its own press ({@link #mousePressed}, as
 * vanilla's sliders do), so it works on any screen. It is drawn like a vanilla button at any height.
 */
public final class EntryButton extends GuiButton {
    private static final int BADGE = 8;
    private static final int ICON = 16;
    /** Weak, so EntryPoints can keep buttons by their screen without keeping the screen. */
    private final WeakReference<GuiScreen> screen;
    private final boolean icon;
    /** True once drawn in this frame (reset by EntryPoints before the screen draws). */
    boolean drawn;
    /** True when the screen does not draw it itself, so Packs draws it and takes its clicks. */
    boolean overlay;

    /** @param label null for the icon alone */
    EntryButton(GuiScreen screen, int id, int x, int y, int w, int h, String label, boolean icon) {
        super(id, x, y, w, h, label == null ? "" : label);
        this.icon = icon;
        this.screen = new WeakReference<GuiScreen>(screen);
    }

    static int widthOf(String label) {
        return ICON + 4 + Ui.width(label) + 8;
    }

    boolean iconOnly() {
        return displayString.isEmpty();
    }

    boolean contains(int mouseX, int mouseY) {
        return visible && mouseX >= xPosition && mouseY >= yPosition && mouseX < xPosition + width && mouseY < yPosition + height;
    }

    @Override
    public boolean mousePressed(Minecraft mc, int mouseX, int mouseY) {
        if (!super.mousePressed(mc, mouseX, mouseY)) return false;
        GuiScreen on = screen.get();
        if (on != null) EntryPoints.press(on);
        return true;
    }

    @Override
    public void drawButton(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        drawn = true;
        field_146123_n = contains(mouseX, mouseY);
        Ui.button(xPosition, yPosition, width, height, getHoverState(field_146123_n));
        int color = !enabled ? 0xA0A0A0 : (field_146123_n ? 0xFFFFA0 : 0xE0E0E0);
        int textW = Ui.width(displayString);
        if (!icon) {
            mc.fontRenderer.drawStringWithShadow(displayString, xPosition + (width - textW) / 2, yPosition + (height - 8) / 2, color);
            return;
        }
        // Pictures at their own size, never scaled (that makes their pixels uneven): the 16x16
        // icon in a button of vanilla height, the 8x8 badge in a lower one.
        int size = height >= 20 ? ICON : BADGE;
        int gap = 4;
        int ix = xPosition + (width - (iconOnly() ? size : size + gap + textW)) / 2;
        int iy = yPosition + (height - size) / 2;
        if (size == ICON) Ui.image(Ui.PACKS_ICON, ix, iy, ICON, ICON, ICON, ICON, enabled ? 1f : 0.5f);
        else Ui.badge(ix, iy, BADGE, false);
        if (!iconOnly()) mc.fontRenderer.drawStringWithShadow(displayString, ix + size + gap, yPosition + (height - 8) / 2, color);
    }
}
