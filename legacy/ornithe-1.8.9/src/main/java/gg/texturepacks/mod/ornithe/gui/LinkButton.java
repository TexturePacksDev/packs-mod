package gg.texturepacks.mod.ornithe.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.gui.widget.ButtonWidget;

/**
 * Text-only button: a gray label that turns white with a 1 px underline on hover ("See all", "Clear").
 * As a header tab, {@link #selected} draws it white with a 1 px yellow underline 2 px below the text.
 */
public final class LinkButton extends ButtonWidget {
    public boolean selected;
    private int textW = -1;
    private String measured;

    public LinkButton(int id, int x, int y, String label) {
        super(id, x, y, Ui.width(label) + 4, 20, label);
    }

    /** Changes the label and fits the width to it. */
    public void label(String label) {
        message = label;
        setWidth(Ui.width(label) + 4);
    }

    @Override
    public void render(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        hovered = mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height;
        if (measured != message) {
            measured = message;
            textW = message == null ? 0 : mc.textRenderer.getWidth(message);
        }
        int tx = x + (width - textW) / 2;
        int ty = y + (height - 8) / 2;
        boolean hot = hovered && active;
        int color = selected || hot ? Ui.WHITE : active ? Ui.GREY : Ui.DARK_GREY;
        mc.textRenderer.drawWithShadow(message, tx, ty, color);
        if (selected) GuiElement.fill(tx, ty + 10, tx + textW, ty + 11, 0xFF000000 | Ui.YELLOW);
        else if (hot) GuiElement.fill(tx, ty + 9, tx + textW, ty + 10, Ui.TEXT_PRIMARY);
        Ui.resetColor();
    }
}
