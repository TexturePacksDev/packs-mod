package gg.texturepacks.mod.gui.pack;

import gg.texturepacks.mod.gui.Colors;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.FocusNavigationEvent;
import net.minecraft.network.chat.Component;

/** One centred line of quiet text in a layout (a status under the controls). Not focusable. */
public final class TextLine extends PacksWidget {
    private Component text = Component.empty();
    private Component shown;
    private int color = Colors.SECONDARY;

    public TextLine(int width) {
        super(0, 0, width, 9, Component.empty());
    }

    public void set(Component text, int color) {
        this.text = text;
        this.color = color;
        this.shown = null;
        setMessage(text);
    }

    @Override
    protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
        if (shown == null) shown = Component.literal(Ui.trim(g.font(), text.getString(), width));
        g.centeredText(shown, getX() + width / 2, getY(), color);
    }

    @Override
    public ComponentPath nextFocusPath(FocusNavigationEvent event) {
        return null;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, text);
    }
}
