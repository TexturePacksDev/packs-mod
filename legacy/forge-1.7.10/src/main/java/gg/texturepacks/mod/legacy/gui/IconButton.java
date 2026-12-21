package gg.texturepacks.mod.legacy.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;

/** A 20 x 20 vanilla button face with the Packs icon on it (like the title screen's language button). */
public final class IconButton extends GuiButton {
    public IconButton(int id, int x, int y) {
        super(id, x, y, 20, 20, "");
    }

    @Override
    public void drawButton(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        super.drawButton(mc, mouseX, mouseY);
        Ui.image(Ui.PACKS_ICON, xPosition + 2, yPosition + 2, 16, 16, 16, 16, enabled ? 1f : 0.5f);
    }
}
