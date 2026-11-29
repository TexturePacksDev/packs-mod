package gg.texturepacks.mod.ornithe.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.gui.widget.ButtonWidget;

/** Secondary button with a 9x9 pixel glyph (Recolor drop, vanilla heart, globe) and optional label. */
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
    private boolean labelShown;
    public boolean labels = true;

    public static int need(String label) {
        return 9 + 4 + Ui.width(label) + 8;
    }

    public SideButton(int id, int glyph, String label) {
        super(id, 0, 0, 20, 20, label);
        this.glyph = glyph;
    }

    public boolean labelShown() {
        return labelShown;
    }

    @Override
    public void render(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        String label = message;
        message = "";
        super.render(mc, mouseX, mouseY);
        message = label;
        int lw = label == null || label.isEmpty() ? 0 : Ui.width(label);
        labelShown = labels && lw > 0 && 9 + 4 + lw + 8 <= width;
        int content = labelShown ? 9 + 4 + lw : 9;
        int x0 = x + (width - content) / 2;
        int y0 = y + (height - 9) / 2;
        int text = !active ? 0xA0A0A0 : hovered ? 0xFFFFA0 : 0xE0E0E0;
        if (glyph == HEART) {
            Ui.sprite(GuiElement.ICONS_LOCATION, x0, y0, 9, 9, 16, 0, 9, 9, 256, 256);
            if (on) Ui.sprite(GuiElement.ICONS_LOCATION, x0, y0, 9, 9, 52, 0, 9, 9, 256, 256);
        } else {
            int color = !active ? 0xFF505050 : 0xFF000000 | text;
            int shadow = (color & 0xFCFCFC) >> 2 | 0xFF000000;
            draw(SHAPES[glyph], x0 + 1, y0 + 1, shadow);
            draw(SHAPES[glyph], x0, y0, color);
        }
        if (labelShown) mc.textRenderer.drawWithShadow(label, x0 + 13, y + (height - 8) / 2, text);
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
