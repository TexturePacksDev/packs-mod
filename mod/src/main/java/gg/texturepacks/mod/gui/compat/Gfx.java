package gg.texturepacks.mod.gui.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;
//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
//?} elif >=1.21.6 {
/*import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
*///?} elif >=1.21.2 {
/*import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import gg.texturepacks.mod.gui.Screens;
*///?} else {
/*import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import gg.texturepacks.mod.gui.Screens;
*///?}

/**
 * The few drawing calls the Packs UI makes, over this version's GUI graphics object. One shared
 * instance re-pointed every frame ({@link #wrap}), so drawing allocates nothing. Render thread only.
 * Colours are ARGB; text colours without alpha get full alpha (1.21.6+ skips text with alpha 0).
 */
public final class Gfx {
    private static final Gfx SHARED = new Gfx();

    //? if >=26.1 {
    private GuiGraphicsExtractor g;
    //?} else {
    /*private GuiGraphics g;
    *///?}
    private Font font;

    private Gfx() {
    }

    //? if >=26.1 {
    public static Gfx wrap(GuiGraphicsExtractor graphics) {
    //?} else {
    /*public static Gfx wrap(GuiGraphics graphics) {
    *///?}
        SHARED.g = graphics;
        SHARED.font = Minecraft.getInstance().font;
        return SHARED;
    }

    public Font font() {
        return font;
    }

    private static int opaque(int color) {
        return (color & 0xFF000000) == 0 ? color | 0xFF000000 : color;
    }

    public void fill(int x0, int y0, int x1, int y1, int argb) {
        g.fill(x0, y0, x1, y1, argb);
    }

    /** A 1 px frame inside the rectangle. */
    public void outline(int x, int y, int w, int h, int argb) {
        g.fill(x, y, x + w, y + 1, argb);
        g.fill(x, y + h - 1, x + w, y + h, argb);
        g.fill(x, y + 1, x + 1, y + h - 1, argb);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, argb);
    }

    /** A GUI atlas sprite (nine-sliced or stretched as its .mcmeta says), so resource packs restyle it. */
    public void sprite(Identifier sprite, int x, int y, int w, int h) {
        //? if >=1.21.6 {
        g.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x, y, w, h);
        //?} elif >=1.21.2 {
        /*g.blitSprite(RenderType::guiTextured, sprite, x, y, w, h);
        *///?} else {
        /*RenderSystem.enableBlend();
        g.blitSprite(sprite, x, y, w, h);
        *///?}
    }

    /**
     * A whole texture or a region of it, scaled into the rectangle. {@code u0..v1} are 0..1
     * fractions of the texture; {@code alpha} fades it (1 = opaque).
     */
    public void texture(Identifier texture, int x, int y, int w, int h, float u0, float v0, float u1, float v1,
                        int texW, int texH, float alpha) {
        float uPx = u0 * texW;
        float vPx = v0 * texH;
        int srcW = Math.max(1, Math.round((u1 - u0) * texW));
        int srcH = Math.max(1, Math.round((v1 - v0) * texH));
        //? if >=1.21.6 {
        int color = (Math.round(Math.max(0f, Math.min(1f, alpha)) * 255f) << 24) | 0xFFFFFF;
        g.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, uPx, vPx, w, h, srcW, srcH, texW, texH, color);
        //?} elif >=1.21.2 {
        /*int color = (Math.round(Math.max(0f, Math.min(1f, alpha)) * 255f) << 24) | 0xFFFFFF;
        g.blit(RenderType::guiTextured, texture, x, y, uPx, vPx, w, h, srcW, srcH, texW, texH, color);
        *///?} else {
        /*RenderSystem.enableBlend();
        if (alpha < 1f) g.setColor(1f, 1f, 1f, alpha);
        g.blit(texture, x, y, w, h, uPx, vPx, srcW, srcH, texW, texH);
        if (alpha < 1f) g.setColor(1f, 1f, 1f, 1f);
        *///?}
    }

    /** A tiled texture region (menu backgrounds, separators), like vanilla's own blits of them. */
    public void tiled(Identifier texture, int x, int y, float u, float v, int w, int h, int texW, int texH) {
        //? if >=1.21.6 {
        g.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, w, h, texW, texH);
        //?} elif >=1.21.2 {
        /*g.blit(RenderType::guiTextured, texture, x, y, u, v, w, h, texW, texH);
        *///?} else {
        /*RenderSystem.enableBlend();
        g.blit(texture, x, y, u, v, w, h, texW, texH);
        RenderSystem.disableBlend();
        *///?}
    }

    public void text(Component text, int x, int y, int color, boolean shadow) {
        //? if >=26.1 {
        g.text(font, text, x, y, opaque(color), shadow);
        //?} else {
        /*g.drawString(font, text, x, y, opaque(color), shadow);
        *///?}
    }

    public void text(FormattedCharSequence text, int x, int y, int color, boolean shadow) {
        //? if >=26.1 {
        g.text(font, text, x, y, opaque(color), shadow);
        //?} else {
        /*g.drawString(font, text, x, y, opaque(color), shadow);
        *///?}
    }

    public void text(String text, int x, int y, int color, boolean shadow) {
        //? if >=26.1 {
        g.text(font, text, x, y, opaque(color), shadow);
        //?} else {
        /*g.drawString(font, text, x, y, opaque(color), shadow);
        *///?}
    }

    public void centeredText(Component text, int centerX, int y, int color) {
        //? if >=26.1 {
        g.centeredText(font, text, centerX, y, opaque(color));
        //?} else {
        /*g.drawCenteredString(font, text, centerX, y, opaque(color));
        *///?}
    }

    public void centeredText(FormattedCharSequence text, int centerX, int y, int color) {
        //? if >=26.1 {
        g.centeredText(font, text, centerX, y, opaque(color));
        //?} else {
        /*g.drawCenteredString(font, text, centerX, y, opaque(color));
        *///?}
    }

    /** Text drawn {@code scale} times larger (the link code), top left at (x, y). */
    public void scaledText(String text, int x, int y, int scale, int color) {
        //? if >=1.21.6 {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        text(text, 0, 0, color, true);
        g.pose().popMatrix();
        //?} else {
        /*g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        text(text, 0, 0, color, true);
        g.pose().popPose();
        *///?}
    }

    /** A line drawn {@code scale} times larger (the pack page title), top left at (x, y). */
    public void scaledText(FormattedCharSequence text, int x, int y, int scale, int color) {
        //? if >=1.21.6 {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        text(text, 0, 0, color, true);
        g.pose().popMatrix();
        //?} else {
        /*g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        text(text, 0, 0, color, true);
        g.pose().popPose();
        *///?}
    }

    /** The version's graphics object, for vanilla helpers that take it (player faces). */
    //? if >=26.1 {
    public GuiGraphicsExtractor raw() {
    //?} else {
    /*public GuiGraphics raw() {
    *///?}
        return g;
    }

    /** Vanilla's tooltip panel around a content box (the look-at card). */
    public void tooltipBackground(int x, int y, int w, int h) {
        //? if >=26.1 {
        net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil.extractTooltipBackground(g, x, y, w, h, null);
        //?} elif >=1.21.6 {
        /*net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil.renderTooltipBackground(g, x, y, w, h, null);
        *///?} elif >=1.21.2 {
        /*net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil.renderTooltipBackground(g, x, y, w, h, 0, null);
        *///?} else {
        /*net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil.renderTooltipBackground(g, x, y, w, h, 0);
        *///?}
    }

    public void scissor(int x0, int y0, int x1, int y1) {
        g.enableScissor(x0, y0, x1, y1);
    }

    public void endScissor() {
        g.disableScissor();
    }

    /** A vanilla tooltip at the mouse, drawn above everything after the screen. */
    public void tooltip(List<FormattedCharSequence> lines, int mouseX, int mouseY) {
        if (lines == null || lines.isEmpty()) return;
        //? if >=1.21.6 {
        g.setTooltipForNextFrame(font, lines, mouseX, mouseY);
        //?} else {
        /*net.minecraft.client.gui.screens.Screen screen = Screens.current(Minecraft.getInstance());
        if (screen != null) screen.setTooltipForNextRenderPass(lines);
        *///?}
    }
}
