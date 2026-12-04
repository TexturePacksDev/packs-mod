package gg.texturepacks.mod.ornithe.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.render.platform.GlStateManager;

/**
 * The main action button (Get, Apply, Update): Minecraft green with a white label. "Remove" is a vanilla
 * button with a red label, a disabled button is the vanilla disabled button, and while a pack downloads the
 * face is a dark track that fills with green.
 */
public class ProgressButton extends ButtonWidget {
    private float progress = -1f;
    private boolean running;
    private String shown;
    private String shownSource;
    private int shownWidth = -1;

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
        String label = message == null ? "" : message;
        if (label != shownSource || width != shownWidth) {
            shownSource = label;
            shownWidth = width;
            shown = Ui.trim(label, Math.max(8, width - 8));
        }
        int textColor;
        int lift = 0;
        if (running) {
            hovered = false;
            GuiElement.fill(x, y, x + width, y + height, 0xFF000000);
            GuiElement.fill(x + 1, y + 1, x + width - 1, y + height - 1, Ui.TRACK);
            if (progress > 0f) {
                int inner = Math.max(0, width - 2);
                int fill = Math.max(Math.min(3, inner), Math.min(inner, Math.round(inner * Math.min(1f, progress))));
                GuiElement.fill(x + 1, y + 1, x + 1 + fill, y + height - 1, Ui.GREEN_FACE);
                GuiElement.fill(x + 1, y + 1, x + 1 + fill, y + 2, Ui.GREEN_LIGHT);
            }
            GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
            textColor = Ui.WHITE;
        } else if (!active || Ui.tr("packs.get.remove").equals(label)) {
            message = "";
            super.render(mc, mouseX, mouseY);
            message = label;
            textColor = !active ? Ui.GREY : hovered ? 0xFF7777 : Ui.RED;
        } else {
            hovered = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height;
            Ui.greenButton(x, y, width, height, hovered);
            textColor = Ui.WHITE;
            lift = 1;
        }
        drawCenteredString(mc.textRenderer, shown, x + width / 2, y + (height - 8) / 2 - lift, textColor);
    }
}
