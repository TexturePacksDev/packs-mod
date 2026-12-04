package gg.texturepacks.mod.legacy.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.renderer.GlStateManager;

/**
 * The green primary button on 1.8.9 (Get, Apply, Update, Get recolored): a flat Minecraft-green
 * face with a light top line, a dark bottom shade and a black outline, white label. While it runs
 * (Downloading 42%) the progress is a thin green fill along its bottom edge; an unknown progress
 * (Preparing) shows no fill, and the button is not clickable. Remove is a vanilla button with a
 * red label; a disabled button is the vanilla disabled face.
 */
public class ProgressButton extends GuiButton {
    private float progress = -1f;
    private boolean running;

    public ProgressButton(int id, int x, int y, int w, int h, String label) {
        super(id, x, y, w, h, label);
    }

    public void idle(String label) {
        displayString = label;
        running = false;
        progress = -1f;
        enabled = true;
    }

    public void running(String label, float progress) {
        displayString = label;
        running = true;
        this.progress = progress;
    }

    public boolean isRunning() {
        return running;
    }

    @Override
    public boolean mousePressed(Minecraft mc, int mouseX, int mouseY) {
        return !running && super.mousePressed(mc, mouseX, mouseY);
    }

    @Override
    public void drawButton(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        String label = displayString == null ? "" : displayString;
        String shown = Ui.trim(label, Math.max(8, width - 8));
        if (!running && (!enabled || Ui.tr("packs.get.remove").equals(label))) {
            // The vanilla face: disabled, or Remove with a red label.
            displayString = shown;
            int color = packedFGColour;
            packedFGColour = enabled ? Ui.RED : 0;
            super.drawButton(mc, mouseX, mouseY);
            packedFGColour = color;
            displayString = label;
            return;
        }
        hovered = !running && mouseX >= xPosition && mouseY >= yPosition && mouseX < xPosition + width && mouseY < yPosition + height;
        Ui.greenButton(xPosition, yPosition, width, height, hovered);
        if (running && progress > 0f) Ui.buttonProgress(xPosition, yPosition, width, height, progress);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        drawCenteredString(mc.fontRendererObj, shown, xPosition + width / 2, yPosition + (height - 8) / 2, Ui.WHITE);
    }
}
