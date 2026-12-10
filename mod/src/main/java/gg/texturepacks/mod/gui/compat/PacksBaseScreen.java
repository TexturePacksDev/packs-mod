package gg.texturepacks.mod.gui.compat;

import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.tex.Textures;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;
*///?}
//? if >=1.21.9 {
import net.minecraft.client.input.KeyEvent;
//?}

/**
 * Base of the Packs screens: vanilla {@link Screen} behaviour, with drawing and keys through
 * version-neutral hooks. Every frame starts the texture upload budget ({@link Textures#beginFrame}).
 */
public abstract class PacksBaseScreen extends Screen {
    /**
     * Flat dim over vanilla's menu background inside a world, where a bright sky behind the blur
     * would leave gray text unreadable.
     */
    private static final int IN_WORLD_DIM = 0x66000000;

    //? if >=26.1 {
    private GuiGraphicsExtractor raw;
    //?} else {
    /*private GuiGraphics raw;
    *///?}

    protected PacksBaseScreen(Component title) {
        super(title);
    }

    /**
     * Leaving the Packs screens (not moving between them) releases all but the most recent
     * textures. Vanilla calls this while this screen is still the current one (and a task queued
     * from the render thread would run inline), so the check happens on the next client tick.
     */
    @Override
    public void removed() {
        super.removed();
        Textures.get().screenClosed();
    }

    /** Pack zips dropped on any Packs screen are imported into resourcepacks/ (then identified). */
    @Override
    public void onFilesDrop(java.util.List<java.nio.file.Path> paths) {
        gg.texturepacks.mod.gui.Drops.onDrop(this, paths);
    }

    /** Drawn after the widgets (separators, overlays). */
    protected void drawAfter(Gfx g, int mouseX, int mouseY, float delta) {
    }

    /** The menu background; the default draws vanilla's for the whole screen. */
    protected void drawMenuBackground(Gfx g) {
        menuBackground(0, 0, width, height);
    }

    /**
     * Vanilla's menu background texture (in-world variant inside a world) for an area; inside a
     * world a flat {@link #IN_WORLD_DIM} goes over it so text stays readable over a bright sky.
     */
    protected final void menuBackground(int x, int y, int w, int h) {
        //? if >=26.1 {
        super.extractMenuBackground(raw, x, y, w, h);
        //?} else {
        /*super.renderMenuBackground(raw, x, y, w, h);
        *///?}
        if (Minecraft.getInstance().level != null) Gfx.wrap(raw).fill(x, y, x + w, y + h, IN_WORLD_DIM);
    }

    /**
     * A key press before vanilla handles it. {@code rawEvent} is this version's key event (or null
     * where keys are plain ints) for passing on to vanilla widgets such as the tab bar.
     */
    protected boolean handleKey(Object rawEvent, int key, int modifiers) {
        return false;
    }

    //? if >=26.4 {
    /*@Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        // A popup draws its parent screen too: only the current screen starts the frame budget.
        boolean current = Screens.current(Minecraft.getInstance()) == this;
        if (current) Textures.get().beginFrame();
        boolean probe = current && FrameProbe.on();
        long bytes = probe ? FrameProbe.allocated() : 0;
        long t0 = probe ? System.nanoTime() : 0;
        super.extractRenderState(graphics);
        drawAfter(Gfx.wrap(graphics), graphics.mouseX(), graphics.mouseY(), graphics.partialTicks());
        if (probe) FrameProbe.record(System.nanoTime() - t0, FrameProbe.allocated() - bytes);
    }

    @Override
    protected void extractMenuBackground(GuiGraphicsExtractor graphics) {
        raw = graphics;
        drawMenuBackground(Gfx.wrap(graphics));
    }
    *///?} elif >=26.1 {
    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        // A popup draws its parent screen too: only the current screen starts the frame budget.
        boolean current = Screens.current(Minecraft.getInstance()) == this;
        if (current) Textures.get().beginFrame();
        boolean probe = current && FrameProbe.on();
        long bytes = probe ? FrameProbe.allocated() : 0;
        long t0 = probe ? System.nanoTime() : 0;
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        drawAfter(Gfx.wrap(graphics), mouseX, mouseY, delta);
        if (probe) FrameProbe.record(System.nanoTime() - t0, FrameProbe.allocated() - bytes);
    }

    @Override
    protected void extractMenuBackground(GuiGraphicsExtractor graphics) {
        raw = graphics;
        drawMenuBackground(Gfx.wrap(graphics));
    }
    //?} else {
    /*@Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        boolean current = Screens.current(Minecraft.getInstance()) == this;
        if (current) Textures.get().beginFrame();
        boolean probe = current && FrameProbe.on();
        long bytes = probe ? FrameProbe.allocated() : 0;
        long t0 = probe ? System.nanoTime() : 0;
        super.render(graphics, mouseX, mouseY, delta);
        drawAfter(Gfx.wrap(graphics), mouseX, mouseY, delta);
        if (probe) FrameProbe.record(System.nanoTime() - t0, FrameProbe.allocated() - bytes);
    }

    @Override
    protected void renderMenuBackground(GuiGraphics graphics) {
        raw = graphics;
        drawMenuBackground(Gfx.wrap(graphics));
    }
    *///?}

    //? if >=1.21.9 {
    @Override
    public boolean keyPressed(KeyEvent event) {
        if (handleKey(event, event.input(), event.modifiers())) return true;
        return super.keyPressed(event);
    }
    //?} else {
    /*@Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (handleKey(null, keyCode, modifiers)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
    *///?}
}
