package gg.texturepacks.mod.ornithe.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.widget.ButtonWidget;

/** Vanilla 1.8.9 button whose label has its own colour (red for Sign out, gold for Pack Enthusiasts). */
public class ColorButton extends ButtonWidget {
    public int color;
    public int hotColor;

    public ColorButton(int id, int x, int y, int w, int h, String label, int color, int hotColor) {
        super(id, x, y, w, h, label);
        this.color = color;
        this.hotColor = hotColor;
    }

    @Override
    public void render(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        String label = message;
        message = "";
        super.render(mc, mouseX, mouseY);
        message = label;
        int c = !active ? Ui.GREY : hovered ? hotColor : color;
        drawCenteredString(mc.textRenderer, label, x + width / 2, y + (height - 8) / 2, c);
    }
}
