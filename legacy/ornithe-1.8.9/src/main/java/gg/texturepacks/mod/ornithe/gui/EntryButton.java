package gg.texturepacks.mod.ornithe.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;

import java.lang.ref.WeakReference;

/**
 * The buttons Packs puts on other screens. It carries out its own press ({@link #mouseClicked},
 * as vanilla's sliders do), because the screens it sits on do not pass a click on: vanilla's title
 * and Resource Packs screens and every replacement override {@code buttonClicked} without calling
 * {@code Screen}'s. It is drawn like a vanilla button at any height.
 */
public final class EntryButton extends ButtonWidget {
    private static final int BADGE = 8;
    private static final int ICON = 16;
    /** Weak, so EntryPoints can keep buttons by their screen without keeping the screen. */
    private final WeakReference<Screen> screen;
    private final boolean icon;
    /** True once drawn in this frame (reset by EntryPoints at frame start). */
    boolean drawn;
    /** True when the screen does not draw it itself, so Packs draws it and takes its clicks. */
    boolean overlay;

    /** @param label null for the icon alone */
    EntryButton(Screen screen, int id, int x, int y, int w, int h, String label, boolean icon) {
        super(id, x, y, w, h, label == null ? "" : label);
        this.icon = icon;
        this.screen = new WeakReference<Screen>(screen);
    }

    static int widthOf(String label) {
        return ICON + 4 + Ui.width(label) + 8;
    }

    boolean iconOnly() {
        return message.isEmpty();
    }

    boolean contains(int mouseX, int mouseY) {
        return visible && mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height;
    }

    @Override
    public boolean mouseClicked(Minecraft mc, int mouseX, int mouseY) {
        if (!super.mouseClicked(mc, mouseX, mouseY)) return false;
        Screen on = screen.get();
        if (on != null) EntryPoints.press(on);
        return true;
    }

    @Override
    public void render(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        drawn = true;
        hovered = contains(mouseX, mouseY);
        Ui.button(x, y, width, height, getYImage(hovered));
        int color = !active ? 0xA0A0A0 : (hovered ? 0xFFFFA0 : 0xE0E0E0);
        int textW = Ui.width(message);
        if (!icon) {
            mc.textRenderer.drawWithShadow(message, x + (width - textW) / 2, y + (height - 8) / 2, color);
            return;
        }
        // Pictures at their own size, never scaled (that makes their pixels uneven): the 16x16
        // icon in a button of vanilla height, the 8x8 badge in a lower one.
        int size = height >= 20 ? ICON : BADGE;
        int gap = 4;
        int ix = x + (width - (iconOnly() ? size : size + gap + textW)) / 2;
        int iy = y + (height - size) / 2;
        if (size == ICON) Ui.image(Ui.PACKS_ICON, ix, iy, ICON, ICON, ICON, ICON, active ? 1f : 0.5f);
        else Ui.badge(ix, iy, BADGE, false);
        if (!iconOnly()) mc.textRenderer.drawWithShadow(message, ix + size + gap, y + (height - 8) / 2, color);
    }
}
