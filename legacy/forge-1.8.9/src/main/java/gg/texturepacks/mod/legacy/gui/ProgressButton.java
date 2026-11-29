package gg.texturepacks.mod.legacy.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.renderer.GlStateManager;

/**
 * A vanilla 1.8.9 button whose face fills with progress (Get: Downloading 42%). The fill is a
 * lighter wash inside the button frame, under the label; an unknown progress (Preparing) shows
 * no fill. While running the button is not clickable but keeps the normal face.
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
        String label = displayString;
        displayString = "";
        boolean wasEnabled = enabled;
        if (running) enabled = true;
        super.drawButton(mc, running ? -1 : mouseX, running ? -1 : mouseY);
        enabled = wasEnabled;
        displayString = label;
        if (running && progress > 0f) {
            int inner = width - 4;
            int fill = Math.max(1, Math.min(inner, Math.round(inner * Math.min(1f, progress))));
            GlStateManager.enableBlend();
            Gui.drawRect(xPosition + 2, yPosition + 2, xPosition + 2 + fill, yPosition + height - 3, 0x50FFFFFF);
            GlStateManager.disableBlend();
        }
        int color = !enabled && !running ? 0xA0A0A0 : (hovered && !running ? 0xFFFFA0 : 0xE0E0E0);
        drawCenteredString(mc.fontRendererObj, Ui.trim(label, width - 8), xPosition + width / 2, yPosition + (height - 8) / 2, color);
    }
}
