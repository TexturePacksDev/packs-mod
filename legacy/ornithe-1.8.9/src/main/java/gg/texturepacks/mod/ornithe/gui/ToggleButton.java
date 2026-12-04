package gg.texturepacks.mod.ornithe.gui;

/** Vanilla 44 x 20 button reading ON (green) or OFF (gray), on the right of a labelled settings row. */
public final class ToggleButton extends ColorButton {
    public static final int W = 44;

    private boolean on;

    public ToggleButton(int id, int x, int y, boolean on) {
        super(id, x, y, W, 20, "", Ui.GREY, Ui.WHITE);
        set(on);
    }

    public boolean on() {
        return on;
    }

    public void set(boolean on) {
        this.on = on;
        message = Ui.tr(on ? "options.on" : "options.off");
        color = on ? Ui.GREEN : Ui.GREY;
        hotColor = on ? Ui.GREEN : Ui.WHITE;
    }
}
