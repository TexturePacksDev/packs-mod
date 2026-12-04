package gg.texturepacks.mod.gui.pack;

import gg.texturepacks.mod.gui.Theme;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

/**
 * The small square "x" in a popup's top right corner ({@link Theme#closeButton}). Its message
 * (Back or Cancel) is what narration reads and the tooltip shows.
 */
final class CloseButton extends PacksWidget {
    static final int SIZE = 12;

    private final Runnable onPress;

    CloseButton(Component message, Runnable onPress) {
        super(0, 0, SIZE, SIZE, message);
        this.onPress = onPress;
        setTooltip(Tooltip.create(message));
    }

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        Theme.closeButton(g, getX(), getY(), SIZE, active && isHoveredOrFocused());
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
