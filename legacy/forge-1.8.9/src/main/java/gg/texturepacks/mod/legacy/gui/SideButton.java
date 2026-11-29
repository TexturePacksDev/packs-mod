package gg.texturepacks.mod.legacy.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;

/**
 * One of the pack page's equal secondary buttons on 1.8.9: a small glyph (a paint drop for
 * Recolor, vanilla's heart for Like, a globe for the website) with the
 * label next to it when both fit the button, the glyph alone (the label then is the tooltip)
 * when they do not. 1.8.9's default font has none of these glyphs, so they are drawn as 9 x 9
 * pixel shapes with the font's own shadow.
 */
public final class SideButton extends GuiButton {
    public static final int DROP = 0;
    public static final int HEART = 1;
    public static final int GLOBE = 2;

    private static final String[][] SHAPES = {
            {
                    "....#....",
                    "...###...",
                    "..#####..",
                    ".#######.",
                    ".#######.",
                    "#########",
                    "#########",
                    ".#######.",
                    "..#####..",
            },
            null,
            {
                    "..#####..",
                    ".#..#..#.",
                    "#..#.#..#",
                    "#########",
                    "#..#.#..#",
                    "#########",
                    "#..#.#..#",
                    ".#..#..#.",
                    "..#####..",
            },
    };

    private final int glyph;
    /** Like: liked (the heart is filled). */
    public boolean on;
    private boolean labelShown;
    /** False keeps the label off (the page turns labels off for the whole row when one does not fit). */
    public boolean labels = true;

    /** Width the glyph and {@code label} need on a button. */
    public static int need(String label) {
        return 9 + 4 + Ui.width(label) + 8;
    }

    public SideButton(int id, int glyph, String label) {
        super(id, 0, 0, 20, 20, label);
        this.glyph = glyph;
    }

    /** True when the last frame drew the label next to the glyph (smoke checks). */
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
        int lw = label == null || label.isEmpty() ? 0 : Ui.width(label);
        labelShown = labels && lw > 0 && 9 + 4 + lw + 8 <= width;
        int content = labelShown ? 9 + 4 + lw : 9;
        int x0 = xPosition + (width - content) / 2;
        int y0 = yPosition + (height - 9) / 2;
        int text = !enabled ? 0xA0A0A0 : hovered ? 0xFFFFA0 : 0xE0E0E0;
        if (glyph == HEART) {
            // Vanilla's heart container, filled red when liked.
            Ui.sprite(Gui.icons, x0, y0, 9, 9, 16, 0, 9, 9, 256, 256);
            if (on) Ui.sprite(Gui.icons, x0, y0, 9, 9, 52, 0, 9, 9, 256, 256);
        } else {
            int color = !enabled ? 0xFF505050 : 0xFF000000 | text;
            int shadow = (color & 0xFCFCFC) >> 2 | 0xFF000000;
            draw(SHAPES[glyph], x0 + 1, y0 + 1, shadow);
            draw(SHAPES[glyph], x0, y0, color);
        }
        if (labelShown) mc.fontRendererObj.drawStringWithShadow(label, x0 + 13, yPosition + (height - 8) / 2, text);
    }

    private static void draw(String[] shape, int x, int y, int color) {
        for (int row = 0; row < shape.length; row++) {
            String line = shape[row];
            int start = -1;
            for (int col = 0; col <= line.length(); col++) {
                boolean lit = col < line.length() && line.charAt(col) == '#';
                if (lit && start < 0) start = col;
                if (!lit && start >= 0) {
                    Gui.drawRect(x + start, y + row, x + col, y + row + 1, color);
                    start = -1;
                }
            }
        }
    }
}
