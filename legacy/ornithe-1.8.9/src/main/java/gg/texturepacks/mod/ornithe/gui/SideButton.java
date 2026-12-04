package gg.texturepacks.mod.ornithe.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.gui.widget.ButtonWidget;

/**
 * Secondary vanilla button with a text label (Recolor, Like, Website) that is always shown, and a 9x9 pixel
 * glyph (drop, vanilla heart, globe) before it when there is room.
 */
public final class SideButton extends ButtonWidget {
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
    public boolean on;
    private String fitSource;
    private int fitWidth = -1;
    private String fitLabel = "";
    private int fitLabelW;
    private boolean fitGlyph;

    public SideButton(int id, int glyph, String label) {
        super(id, 0, 0, 20, 20, label);
        this.glyph = glyph;
    }

    /** Fits the label (always shown) and the glyph (only when there is room beside the label) to the width. */
    private void fit(String label) {
        fitSource = label;
        fitWidth = width;
        String text = label == null ? "" : label;
        int full = Ui.width(text);
        fitGlyph = 9 + 4 + full + 8 <= width;
        fitLabel = fitGlyph || full + 8 <= width ? text : Ui.trim(text, Math.max(8, width - 8));
        fitLabelW = Ui.width(fitLabel);
    }

    @Override
    public void render(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        String label = message;
        message = "";
        super.render(mc, mouseX, mouseY);
        message = label;
        if (label != fitSource || width != fitWidth) fit(label);
        int content = fitGlyph ? 9 + 4 + fitLabelW : fitLabelW;
        int x0 = x + (width - content) / 2;
        int y0 = y + (height - 9) / 2;
        int text = !active ? 0xA0A0A0 : hovered ? 0xFFFFA0 : 0xE0E0E0;
        if (fitGlyph) {
            if (glyph == HEART) {
                Ui.sprite(GuiElement.ICONS_LOCATION, x0, y0, 9, 9, 16, 0, 9, 9, 256, 256);
                if (on) Ui.sprite(GuiElement.ICONS_LOCATION, x0, y0, 9, 9, 52, 0, 9, 9, 256, 256);
            } else {
                int color = !active ? 0xFF505050 : 0xFF000000 | text;
                int shadow = (color & 0xFCFCFC) >> 2 | 0xFF000000;
                draw(SHAPES[glyph], x0 + 1, y0 + 1, shadow);
                draw(SHAPES[glyph], x0, y0, color);
            }
            x0 += 13;
        }
        mc.textRenderer.drawWithShadow(fitLabel, x0, y + (height - 8) / 2, text);
        Ui.resetColor();
    }

    private static void draw(String[] shape, int x, int y, int color) {
        for (int row = 0; row < shape.length; row++) {
            String line = shape[row];
            int start = -1;
            for (int col = 0; col <= line.length(); col++) {
                boolean lit = col < line.length() && line.charAt(col) == '#';
                if (lit && start < 0) start = col;
                if (!lit && start >= 0) {
                    GuiElement.fill(x + start, y + row, x + col, y + row + 1, color);
                    start = -1;
                }
            }
        }
    }
}
