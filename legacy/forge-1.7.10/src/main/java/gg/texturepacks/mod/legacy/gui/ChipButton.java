package gg.texturepacks.mod.legacy.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;

/**
 * A filter chip: a vanilla button whose label is gray when off, white with a 1 px white frame
 * just outside the button when on.
 */
public final class ChipButton extends GuiButton {
    public boolean selected;

    public ChipButton(int id, int x, int y, int w, int h, String label, boolean selected) {
        super(id, x, y, w, h, label);
        this.selected = selected;
    }

    @Override
    public void drawButton(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        packedFGColour = selected ? Ui.WHITE : Ui.GREY;
        super.drawButton(mc, mouseX, mouseY);
        if (selected) Ui.hoverFrame(xPosition, yPosition, width, height);
    }
}
