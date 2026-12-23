package gg.texturepacks.mod.dev.walk;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;
*///?}
//? if >=1.21.9 {
import net.minecraft.client.input.MouseButtonEvent;
//?}

/** Base of the walk's stand-in for a custom client's screen. Development only. */
abstract class FakeScreen extends Screen {
    private final boolean draws;

    FakeScreen(boolean draws) {
        super(Component.literal("Client packs"));
        this.draws = draws;
    }

    //? if >=26.4 {
    /*@Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        if (draws) super.extractRenderState(graphics);
    }
    *///?} elif >=26.1 {
    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        if (draws) super.extractRenderState(graphics, mouseX, mouseY, delta);
    }
    //?} else {
    /*@Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        if (draws) super.render(graphics, mouseX, mouseY, delta);
    }
    *///?}

    //? if >=1.21.9 {
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return !draws || super.mouseClicked(event, doubleClick);
    }
    //?} else {
    /*@Override
    public boolean mouseClicked(double x, double y, int button) {
        return !draws || super.mouseClicked(x, y, button);
    }
    *///?}
}
