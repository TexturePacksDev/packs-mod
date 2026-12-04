package gg.texturepacks.mod.gui.pack;

import gg.texturepacks.mod.gui.Theme;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

/**
 * The page's main action (Get / Apply / Update / Remove / Get recolored). Idle it is a Packs
 * button face in its style: Minecraft green for Get, Apply and Update, a plain vanilla button with
 * a white label for Remove (and the inactive "Applied" while Undo is offered). While the pack is being fetched it is a disabled vanilla button whose inside
 * fills with Minecraft green over a dark track (a short green segment glides while the length is
 * unknown), with the stage as a white label.
 */
public final class ProgressButton extends PacksWidget {
    /** The progress fill's inset from the button sprite's edge. */
    private static final int INSET = 2;

    private final Runnable onPress;
    /** 0..1 while running, below 0 for indeterminate or idle. */
    private float progress = -1f;
    private float displayProgress;
    private boolean busy;
    private Theme.Style idleStyle = Theme.Style.PRIMARY_GREEN;
    /** The running label cut to the width, rebuilt only when the label or the width changes. */
    private String shown = "";
    private Component shownFor;
    private int shownW = -1;

    public ProgressButton(Component label, Runnable onPress) {
        super(0, 0, 120, 20, label);
        this.onPress = onPress;
    }

    /** The face when idle: {@link Theme.Style#PRIMARY_GREEN} for Get, Apply and Update, {@link Theme.Style#SECONDARY} for Remove. */
    public void setIdleStyle(Theme.Style style) {
        this.idleStyle = style == null ? Theme.Style.PRIMARY_GREEN : style;
    }

    /** A plain clickable button with this label. */
    public void idle(Component label) {
        setMessage(label);
        progress = -1f;
        displayProgress = 0f;
        busy = false;
        active = true;
    }

    /** A running state: not clickable, the inside filled to {@code fill} (below 0: indeterminate). */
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

        if (!busy) {
            boolean hot = active && isHoveredOrFocused();
            Theme.button(g, x, y, width, height, getMessage(), hot, active, idleStyle);
            return;
        }

        g.sprite(Ui.BUTTON_OFF, x, y, width, height);
        int ix = x + INSET;
        int iy = y + INSET;
        int iw = Math.max(0, width - 2 * INSET);
        int ih = Math.max(0, height - 2 * INSET);
        g.fill(ix, iy, ix + iw, iy + ih, Theme.TRACK);
        if (progress >= 0f) {
            displayProgress += (Math.min(1f, progress) - displayProgress) * (Ui.reduceMotion() ? 1f : 0.25f);
            int fillW = Math.round(iw * Math.max(0f, Math.min(1f, displayProgress)));
            if (fillW > 0) g.fill(ix, iy, ix + fillW, iy + ih, Theme.GREEN_FACE);
        } else if (!Ui.reduceMotion()) {
            // Length unknown (Preparing, Signing in): a green segment glides across the track.
            float phase = (System.currentTimeMillis() % 1100L) / 1100f;
            int segW = Math.max(16, iw / 3);
            int sx = ix - segW + Math.round((iw + segW) * phase);
            int x0 = Math.max(ix, sx);
            int x1 = Math.min(ix + iw, sx + segW);
            if (x1 > x0) g.fill(x0, iy, x1, iy + ih, Theme.GREEN_FACE);
        }
        Component label = getMessage();
        if (label != shownFor || width != shownW) {
            shownFor = label;
            shownW = width;
            shown = Ui.trim(g.font(), label.getString(), Math.max(8, width - 12));
        }
        g.text(shown, x + (width - g.font().width(shown)) / 2, y + (height - 8) / 2, Theme.TEXT_PRIMARY, true);
    }

    @Override
    protected boolean mouseDown(double x, double y, int button) {
        if (button != 0 || busy || !active) return false;
        click();
        onPress.run();
        return true;
    }

    @Override
    protected boolean key(int key, int modifiers) {
        if (busy || !active || !Keys.isActivate(key)) return false;
        click();
        onPress.run();
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
