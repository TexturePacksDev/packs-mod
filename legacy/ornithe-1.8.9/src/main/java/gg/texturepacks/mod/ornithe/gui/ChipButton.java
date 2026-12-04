package gg.texturepacks.mod.ornithe.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.widget.ButtonWidget;

/** Filter choice: a vanilla button; unselected label gray, selected label yellow with a 1 px white frame outside. */
public final class ChipButton extends ButtonWidget {
    public boolean selected;

    public ChipButton(int id, int x, int y, int w, int h, String label, boolean selected) {
        super(id, x, y, w, h, label);
        this.selected = selected;
    }

    @Override
    public void render(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        String label = message;
        message = "";
        super.render(mc, mouseX, mouseY);
        message = label;
        if (selected) Ui.hoverFrame(x, y, width, height);
        int c = selected ? Ui.YELLOW : hovered ? Ui.WHITE : Ui.GREY;
        drawCenteredString(mc.textRenderer, label, x + width / 2, y + (height - 8) / 2, c);
    }
}
