package gg.texturepacks.mod.gui.pack;

import gg.texturepacks.mod.gui.Colors;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

/**
 * A vanilla button whose face fills from the left while something runs: the done part is drawn
 * with the highlighted button sprite, the rest with the plain one, both from the GUI atlas (so a
 * resource pack restyles it). The label stays white while it runs, grey only when disabled.
 */
public final class ProgressButton extends PacksWidget {
    private static final int FILL = 0x38FFFFFF;
    private final Runnable onPress;
    /** 0..1 while running, below 0 for a plain button. */
    private float progress = -1f;
    private boolean busy;

    public ProgressButton(Component label, Runnable onPress) {
        super(0, 0, 100, 20, label);
        this.onPress = onPress;
    }

    /** A plain clickable button with this label. */
    public void idle(Component label) {
        setMessage(label);
        progress = -1f;
        busy = false;
        active = true;
    }

    /** A running state: not clickable, the label white, the face filled to {@code fill} (below 0: none). */
    public void running(Component label, float fill) {
        setMessage(label);
        progress = fill;
        busy = true;
        active = false;
    }

    public boolean busy() {
        return busy;
    }

    /** Presses the button like a click when it can be pressed (tests). */
    public void onPressForTest() {
        if (!busy && active) onPress.run();
    }

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        int x = getX();
        int y = getY();
        boolean hot = active && isHoveredOrFocused();
        g.sprite(busy ? Ui.BUTTON : (!active ? Ui.BUTTON_OFF : (hot ? Ui.BUTTON_HOT : Ui.BUTTON)), x, y, width, height);
        if (busy && progress > 0f) {
            int fill = Math.round(width * Math.min(1f, progress));
            g.scissor(x, y, x + fill, y + height);
            g.sprite(Ui.BUTTON_HOT, x, y, width, height);
            g.endScissor();
            // The done part reads lighter, like a filling bar, not only by its outline.
            g.fill(x + 1, y + 1, x + Math.max(1, fill - 1), y + height - 1, FILL);
        }
        Component label = getMessage();
        int color = busy || active ? Colors.TEXT : Colors.SECONDARY;
        String text = Ui.trim(g.font(), label.getString(), width - 8);
        g.centeredText(Component.literal(text), x + width / 2, y + (height - 8) / 2, color);
    }

    @Override
    protected boolean mouseDown(double x, double y, int button) {
        if (button != 0 || busy) return false;
        click();
        onPress.run();
        return true;
    }

    @Override
    protected boolean key(int key, int modifiers) {
        if (busy || !Keys.isActivate(key)) return false;
        click();
        onPress.run();
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
