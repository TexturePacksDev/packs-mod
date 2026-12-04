package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

/**
 * A preference row in vanilla's look: the label (white) and an optional subtitle (gray) on the
 * left, and on the right a vanilla sprite button reading "ON" in green or "OFF" in white. The whole
 * row is the click target; hovering or focusing it highlights the button sprite.
 */
public final class SleekToggle extends PacksWidget {
    private static final int BUTTON_W = 44;
    private static final int BUTTON_H = 20;
    /** Gap between the text and the ON/OFF button. */
    private static final int GAP = 8;

    private boolean value;
    private final Consumer<Boolean> onChange;
    private final Component subtitle;

    // Text trimmed to the row, rebuilt only when the width or label changes (no per-frame allocation)
    private int cachedW = -1;
    private Component cachedMessage;
    private String labelText = "";
    private String subtitleText;

    public SleekToggle(int width, int height, Component label, Component subtitle, boolean initial, Consumer<Boolean> onChange) {
        super(0, 0, width, height, label);
        this.subtitle = subtitle;
        this.value = initial;
        this.onChange = onChange;
    }

    public SleekToggle(int width, Component label, boolean initial, Consumer<Boolean> onChange) {
        this(width, 26, label, null, initial, onChange);
    }

    public boolean value() {
        return value;
    }

    public void setValue(boolean v) {
        this.value = v;
    }

    private void toggle() {
        value = !value;
        if (onChange != null) onChange.accept(value);
    }

    private void layoutText(Gfx g) {
        if (cachedW == width && cachedMessage == getMessage()) return;
        cachedW = width;
        cachedMessage = getMessage();
        int room = Math.max(20, width - BUTTON_W - GAP);
        labelText = Ui.trim(g.font(), getMessage().getString(), room);
        subtitleText = subtitle == null ? null : Ui.trim(g.font(), subtitle.getString(), room);
    }

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        layoutText(g);
        int x = getX();
        int y = getY();
        boolean hot = active && isHoveredOrFocused();

        // Label, with the subtitle under it when the row is tall enough
        int labelColor = active ? Theme.TEXT_PRIMARY : Theme.TEXT_MUTED;
        if (subtitleText != null && height >= 30) {
            int top = y + (height - 20) / 2;
            g.text(labelText, x, top + 1, labelColor, true);
            g.text(subtitleText, x, top + 12, Theme.TEXT_SECONDARY, true);
        } else {
            g.text(labelText, x, y + (height - 8) / 2, labelColor, true);
        }

        // Vanilla ON / OFF button on the right
        int bh = Math.min(BUTTON_H, height);
        int bx = x + width - BUTTON_W;
        int by = y + (height - bh) / 2;
        Theme.vanillaButton(g, bx, by, BUTTON_W, bh,
                value ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF,
                hot, active, value ? Theme.GREEN : Theme.TEXT_PRIMARY);
    }

    @Override
    protected boolean mouseDown(double x, double y, int button) {
        if (button != 0 || !active) return false;
        click();
        toggle();
        return true;
    }

    @Override
    protected boolean key(int key, int modifiers) {
        if (!active || !Keys.isActivate(key)) return false;
        click();
        toggle();
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE,
                CommonComponents.optionStatus(getMessage(), value));
    }
}
