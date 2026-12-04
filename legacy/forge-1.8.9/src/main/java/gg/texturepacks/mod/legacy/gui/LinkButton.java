package gg.texturepacks.mod.legacy.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.renderer.GlStateManager;

/**
 * A text-only link button ("See all", "Clear"): gray, white with a 1 px underline while hovered.
 * A vanilla button underneath, so clicks, sounds and the smoke walk work as for any other.
 */
public final class LinkButton extends GuiButton {
    public static final int HEIGHT = 12;

    public LinkButton(int id, String label) {
        super(id, 0, 0, Ui.width(label) + 4, HEIGHT, label);
    }

    @Override
    public void drawButton(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        hovered = enabled && mouseX >= xPosition && mouseY >= yPosition && mouseX < xPosition + width && mouseY < yPosition + height;
        int tx = xPosition + 2;
        int ty = yPosition + 2;
        mc.fontRendererObj.drawStringWithShadow(displayString, tx, ty, hovered ? Ui.WHITE : Ui.GREY);
        if (hovered) Gui.drawRect(tx, ty + 9, xPosition + width - 2, ty + 10, 0xFF000000 | Ui.WHITE);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }
}
