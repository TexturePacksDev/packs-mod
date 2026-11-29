package gg.texturepacks.mod.ornithe.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.widget.ButtonWidget;

/** A 20x20 vanilla button with the centered 16x16 blue Packs icon. */
public final class IconButton extends ButtonWidget {
    public IconButton(int id, int x, int y) {
        super(id, x, y, 20, 20, "");
    }

    @Override
    public void render(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        super.render(mc, mouseX, mouseY);
        Ui.image(Ui.PACKS_ICON, x + 2, y + 2, 16, 16, 16, 16, active ? 1f : 0.5f);
    }
}
