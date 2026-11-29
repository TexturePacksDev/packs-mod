package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.core.qr.QrCode;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.FocusNavigationEvent;
import net.minecraft.network.chat.Component;

/**
 * A QR code drawn from the bit matrix of {@link QrCode}: black modules on white with the 4
 * module quiet zone, whole GUI pixels per module (crisp at every scale), framed in black like the
 * mod's image tiles. Horizontal runs are drawn as one fill. When hidden (streamer mode) it is a
 * flat dark tile.
 */
public final class QrView extends PacksWidget {
    private static final int QUIET = 4;
    private QrCode code;
    private boolean hidden;

    public QrView() {
        super(0, 0, 10, 10, Component.translatable("packs.link.qr"));
    }

    public void setCode(QrCode code) {
        this.code = code;
    }

    public void setHidden(boolean hidden) {
        this.hidden = hidden;
    }

    /** The largest side not over {@code max} where every module is a whole number of pixels. */
    public int sizeFor(int max) {
        if (code == null) return max;
        int modules = code.size + 2 * QUIET;
        int px = Math.max(1, max / modules);
        return px * modules;
    }

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        int x = getX();
        int y = getY();
        int side = Math.min(width, height);
        g.fill(x - 1, y - 1, x + side + 1, y + side + 1, Ui.FRAME);
        if (hidden || code == null) {
            g.fill(x, y, x + side, y + side, Ui.PLACEHOLDER);
            return;
        }
        int modules = code.size + 2 * QUIET;
        int px = Math.max(1, side / modules);
        int offset = (side - px * modules) / 2;
        g.fill(x, y, x + side, y + side, 0xFFFFFFFF);
        int ox = x + offset + QUIET * px;
        int oy = y + offset + QUIET * px;
        for (int row = 0; row < code.size; row++) {
            int run = -1;
            for (int col = 0; col <= code.size; col++) {
                boolean dark = col < code.size && code.isDark(col, row);
                if (dark && run < 0) run = col;
                if (!dark && run >= 0) {
                    g.fill(ox + run * px, oy + row * px, ox + col * px, oy + (row + 1) * px, 0xFF000000);
                    run = -1;
                }
            }
        }
    }

    @Override
    public ComponentPath nextFocusPath(FocusNavigationEvent event) {
        return null;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, getMessage());
    }
}
