package gg.texturepacks.mod.legacy.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;

/**
 * One of the pack page's equal secondary buttons on 1.7.10, as on modern: a vanilla button with
 * its label (Recolor, Website), or vanilla's heart (filled red when liked) with the label next to
 * it for Like. A label that does not fit is cut with "..." (the tooltip says it in full); the
 * heart alone shows only when not even a short label fits. The cut label is made when the width or
 * the label changes, not every frame.
 */
public final class SideButton extends GuiButton {
    public static final int TEXT = 0;
    public static final int HEART = 1;
    private static final int HEART_W = 9;
    private static final int HEART_GAP = 4;
    /** A cut label narrower than this is left out (a cut "L..." says nothing); a whole one always shows. */
    private static final int MIN_LABEL_W = 20;

    private final int kind;
    /** Like: liked (the heart is filled). */
    public boolean on;
    private boolean labelShown;
    private String fitSource;
    private int fitWidth = -1;
    private String fitted = "";

    public SideButton(int id, int kind, String label) {
        super(id, 0, 0, 20, 20, label);
        this.kind = kind;
    }

    /** True when the last frame drew the label (smoke checks). */
    public boolean labelShown() {
        return labelShown;
    }

    @Override
    public void drawButton(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        String label = displayString;
        displayString = "";
        super.drawButton(mc, mouseX, mouseY);
        displayString = label;
        if (label != fitSource || width != fitWidth) {
            fitSource = label;
            fitWidth = width;
            int room = width - 8 - (kind == HEART ? HEART_W + HEART_GAP : 0);
            fitted = label == null ? "" : Ui.trim(label, room);
            // A heart with "..." alone says nothing: the heart alone then.
            if (kind == HEART && !fitted.equals(label) && Ui.width(fitted) < MIN_LABEL_W) fitted = "";
        }
        int lw = fitted.isEmpty() ? 0 : Ui.width(fitted);
        labelShown = lw > 0;
        int text = !enabled ? 0xA0A0A0 : field_146123_n ? 0xFFFFA0 : 0xE0E0E0;
        int ty = yPosition + (height - 8) / 2;
        if (kind == HEART) {
            int content = labelShown ? HEART_W + HEART_GAP + lw : HEART_W;
            int x0 = xPosition + (width - content) / 2;
            int y0 = yPosition + (height - 9) / 2;
            // Vanilla's heart container, filled red when liked.
            Ui.sprite(Gui.icons, x0, y0, 9, 9, 16, 0, 9, 9, 256, 256);
            if (on) Ui.sprite(Gui.icons, x0, y0, 9, 9, 52, 0, 9, 9, 256, 256);
            if (labelShown) mc.fontRenderer.drawStringWithShadow(fitted, x0 + HEART_W + HEART_GAP, ty, text);
        } else if (labelShown) {
            mc.fontRenderer.drawStringWithShadow(fitted, xPosition + (width - lw) / 2, ty, text);
        }
    }
}
