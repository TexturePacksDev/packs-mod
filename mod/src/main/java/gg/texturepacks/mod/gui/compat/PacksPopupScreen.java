package gg.texturepacks.mod.gui.compat;

import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Base class for modal popup screens drawn over a parent screen (Filters, Recolor), isolating the
 * multi-version parent init/resize and backdrop stratum/depth-clear differences in one place.
 */
public abstract class PacksPopupScreen extends PacksBaseScreen {
    private static final Identifier POPUP = Identifier.withDefaultNamespace("popup/background");

    protected PacksPopupScreen(Component title) {
        super(title);
    }

    /** The underlying screen drawn behind the darkened popup backdrop. */
    protected abstract Screen popupParent();

    /** The centered popup content layout whose bounds determine the panel frame. */
    protected abstract Layout popupLayout();

    /** Initializes the parent screen at the current viewport dimensions (version-neutral). */
    protected final void initParent() {
        Screen parent = popupParent();
        //? if >=1.21.11 {
        parent.init(width, height);
        //?} else {
        /*parent.init(minecraft, width, height);
        *///?}
    }

    /** Resizes the parent screen at the current viewport dimensions (version-neutral). */
    protected final void resizeParent() {
        Screen parent = popupParent();
        //? if >=1.21.11 {
        parent.resize(width, height);
        //?} else {
        /*parent.resize(minecraft, width, height);
        *///?}
    }

    @Override
    protected void drawMenuBackground(Gfx g) {
        // The parent screen stays visible behind the popup; extractBackground/renderBackground draws it.
    }

    //? if >=26.1 {
    @Override
    public void extractBackground(net.minecraft.client.gui.GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        Screen parent = popupParent();
        Layout layout = popupLayout();
        parent.extractBackground(graphics, mouseX, mouseY, delta);
        graphics.nextStratum();
        parent.extractRenderState(graphics, -1, -1, delta);
        graphics.nextStratum();
        extractTransparentBackground(graphics);
        Gfx.wrap(graphics).sprite(POPUP, layout.getX() - 18, layout.getY() - 18, layout.getWidth() + 36, layout.getHeight() + 36);
    }
    //?} elif >=1.21.6 {
    /*@Override
    public void renderBackground(net.minecraft.client.gui.GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        Screen parent = popupParent();
        Layout layout = popupLayout();
        parent.renderBackground(graphics, mouseX, mouseY, delta);
        graphics.nextStratum();
        parent.render(graphics, -1, -1, delta);
        graphics.nextStratum();
        renderTransparentBackground(graphics);
        Gfx.wrap(graphics).sprite(POPUP, layout.getX() - 18, layout.getY() - 18, layout.getWidth() + 36, layout.getHeight() + 36);
    }
    *///?} elif >=1.21.5 {
    /*@Override
    public void renderBackground(net.minecraft.client.gui.GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        Screen parent = popupParent();
        Layout layout = popupLayout();
        parent.render(graphics, -1, -1, delta);
        graphics.flush();
        com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder()
                .clearDepthTexture(net.minecraft.client.Minecraft.getInstance().getMainRenderTarget().getDepthTexture(), 1.0);
        renderTransparentBackground(graphics);
        Gfx.wrap(graphics).sprite(POPUP, layout.getX() - 18, layout.getY() - 18, layout.getWidth() + 36, layout.getHeight() + 36);
    }
    *///?} elif >=1.21.2 {
    /*@Override
    public void renderBackground(net.minecraft.client.gui.GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        Screen parent = popupParent();
        Layout layout = popupLayout();
        parent.render(graphics, -1, -1, delta);
        graphics.flush();
        com.mojang.blaze3d.systems.RenderSystem.clear(256);
        renderTransparentBackground(graphics);
        Gfx.wrap(graphics).sprite(POPUP, layout.getX() - 18, layout.getY() - 18, layout.getWidth() + 36, layout.getHeight() + 36);
    }
    *///?} else {
    /*@Override
    public void renderBackground(net.minecraft.client.gui.GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        Screen parent = popupParent();
        Layout layout = popupLayout();
        parent.render(graphics, -1, -1, delta);
        graphics.flush();
        com.mojang.blaze3d.systems.RenderSystem.clear(256, net.minecraft.client.Minecraft.ON_OSX);
        renderTransparentBackground(graphics);
        Gfx.wrap(graphics).sprite(POPUP, layout.getX() - 18, layout.getY() - 18, layout.getWidth() + 36, layout.getHeight() + 36);
    }
    *///?}
}
