package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

/**
 * The Packs button: a vanilla sprite button (or green primary, or text link) drawn by
 * {@link Theme#button}, with keyboard focus, narration and test targets. A button labelled with
 * the close glyph (U+2715) draws the square close face ({@link Theme#closeButton}) instead.
 */
public final class SleekButton extends PacksWidget {
    /** The close glyph other screens label their close buttons with. */
    private static final String CLOSE_GLYPH = "\u2715";
    /** Visible size of the square close face (the widget box stays the click area). */
    private static final int CLOSE_SIZE = 12;

    private final Runnable onPress;
    private Theme.Style style;
    private boolean closeFace;

    public SleekButton(int width, int height, Component label, Theme.Style style, Runnable onPress) {
        super(0, 0, width, height, label);
        this.style = style == null ? Theme.Style.SECONDARY : style;
        this.onPress = onPress;
        this.closeFace = isCloseLabel(label);
    }

    public SleekButton(int width, Component label, Theme.Style style, Runnable onPress) {
        this(width, 20, label, style, onPress);
    }

    public SleekButton(int width, Component label, Runnable onPress) {
        this(width, 20, label, Theme.Style.SECONDARY, onPress);
    }

    public void setStyle(Theme.Style style) {
        this.style = style == null ? Theme.Style.SECONDARY : style;
    }

    /** Draws the square "x" close face instead of a labelled button (set on its own for the close glyph). */
    public void setCloseFace(boolean closeFace) {
        this.closeFace = closeFace;
    }

    @Override
    public void setMessage(Component message) {
        super.setMessage(message);
        closeFace = isCloseLabel(message);
    }

    private static boolean isCloseLabel(Component label) {
        return label != null && CLOSE_GLYPH.equals(label.getString());
    }

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        boolean hot = active && isHoveredOrFocused();
        if (closeFace) {
            int size = Math.min(CLOSE_SIZE, Math.min(width, height));
            Theme.closeButton(g, getX() + (width - size) / 2, getY() + (height - size) / 2, size, hot);
            return;
        }
        Theme.button(g, getX(), getY(), width, height, getMessage(), hot, active, style);
    }

    @Override
    protected boolean mouseDown(double x, double y, int button) {
        if (button != 0 || !active) return false;
        click();
        onPress.run();
        return true;
    }

    @Override
    protected boolean key(int key, int modifiers) {
        if (!active || !Keys.isActivate(key)) return false;
        click();
        onPress.run();
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
