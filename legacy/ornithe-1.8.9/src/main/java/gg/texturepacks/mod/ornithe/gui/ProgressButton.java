package gg.texturepacks.mod.ornithe.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.render.platform.GlStateManager;

/** Vanilla 1.8.9 button whose face fills with progress while a pack downloads. */
public class ProgressButton extends ButtonWidget {
    private float progress = -1f;
    private boolean running;

    public ProgressButton(int id, int x, int y, int w, int h, String label) {
        super(id, x, y, w, h, label);
    }

    public void idle(String label) {
        message = label;
        running = false;
        progress = -1f;
        active = true;
    }

    public void running(String label, float progress) {
        message = label;
        running = true;
        this.progress = progress;
    }

    public boolean isRunning() {
        return running;
    }

    @Override
    public boolean mouseClicked(Minecraft mc, int mouseX, int mouseY) {
        return !running && super.mouseClicked(mc, mouseX, mouseY);
    }

    @Override
    public void render(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        String label = message;
        message = "";
        boolean wasActive = active;
        if (running) active = true;
        super.render(mc, running ? -1 : mouseX, running ? -1 : mouseY);
        active = wasActive;
        message = label;
        if (running && progress > 0f) {
            int inner = width - 4;
            int fill = Math.max(1, Math.min(inner, Math.round(inner * Math.min(1f, progress))));
            GlStateManager.enableBlend();
            GuiElement.fill(x + 2, y + 2, x + 2 + fill, y + height - 3, 0x50FFFFFF);
            GlStateManager.disableBlend();
        }
        int color = !active && !running ? 0xA0A0A0 : (hovered && !running ? 0xFFFFA0 : 0xE0E0E0);
        drawCenteredString(mc.textRenderer, Ui.trim(label, width - 8), x + width / 2, y + (height - 8) / 2, color);
    }
}
