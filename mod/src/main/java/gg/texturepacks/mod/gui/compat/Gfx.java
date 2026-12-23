package gg.texturepacks.mod.gui.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;
//? if >=26.4 {
/*import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
*///?} elif >=26.1 {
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

    //? if >=26.4 {
    /*private static final GuiPipeline GUI_TEXTURED = GuiPipeline.TEXTURED;
    *///?} elif >=26.3 {
    private static final com.mojang.renderpearl.api.pipeline.RenderPipeline GUI_TEXTURED = RenderPipelines.GUI_TEXTURED;
    //?} elif >=1.21.6 {
    /*private static final com.mojang.blaze3d.pipeline.RenderPipeline GUI_TEXTURED = RenderPipelines.GUI_TEXTURED;
    *///?}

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

    /** Vertical linear gradient inside [x0, y0, x1, y1). */
    public void fillGradient(int x0, int y0, int x1, int y1, int topArgb, int bottomArgb) {
        if (x1 <= x0 || y1 <= y0) return;
        g.fillGradient(x0, y0, x1, y1, topArgb, bottomArgb);
    }

    /** A 1 px frame inside the rectangle. */
    public void outline(int x, int y, int w, int h, int argb) {
        if (w <= 0 || h <= 0) return;
        g.fill(x, y, x + w, y + 1, argb);
        g.fill(x, y + h - 1, x + w, y + h, argb);
        g.fill(x, y + 1, x + 1, y + h - 1, argb);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, argb);
    }

    /**
     * Crisp pixel-aligned rounded fill (zero allocation, razor sharp at every GUI scale).
     * Radius is clamped to [0, min(w, h)/2] and uses clean chamfer/circle pixel insets.
     */
    public void roundedFill(int x, int y, int w, int h, int radius, int argb) {
        if (w <= 0 || h <= 0 || (argb >>> 24) == 0) return;
        int r = Math.max(0, Math.min(radius, Math.min(w, h) / 2));
        if (r == 0) {
            g.fill(x, y, x + w, y + h, argb);
            return;
        }
        if (r == 1) {
            g.fill(x + 1, y, x + w - 1, y + 1, argb);
            g.fill(x, y + 1, x + w, y + h - 1, argb);
            g.fill(x + 1, y + h - 1, x + w - 1, y + h, argb);
            return;
        }
        if (r == 2) {
            g.fill(x + 2, y, x + w - 2, y + 1, argb);
            g.fill(x + 1, y + 1, x + w - 1, y + 2, argb);
            g.fill(x, y + 2, x + w, y + h - 2, argb);
            g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, argb);
            g.fill(x + 2, y + h - 1, x + w - 2, y + h, argb);
            return;
        }
        // General crisp circle-stepped corners (r >= 3)
        for (int dy = 0; dy < r; dy++) {
            int inset = cornerInset(r, dy);
            g.fill(x + inset, y + dy, x + w - inset, y + dy + 1, argb);
            g.fill(x + inset, y + h - 1 - dy, x + w - inset, y + h - dy, argb);
        }
        if (h > 2 * r) g.fill(x, y + r, x + w, y + h - r, argb);
    }

    /** Crisp pixel-aligned vertical gradient inside a rounded rectangle. */
    public void roundedGradient(int x, int y, int w, int h, int radius, int topArgb, int bottomArgb) {
        if (w <= 0 || h <= 0) return;
        if (topArgb == bottomArgb) {
            roundedFill(x, y, w, h, radius, topArgb);
            return;
        }
        int r = Math.max(0, Math.min(radius, Math.min(w, h) / 2));
        if (r == 0) {
            g.fillGradient(x, y, x + w, y + h, topArgb, bottomArgb);
            return;
        }
        float invH = 1f / Math.max(1, h - 1);
        for (int dy = 0; dy < r; dy++) {
            int inset = cornerInset(r, dy);
            int topC = lerpArgb(topArgb, bottomArgb, dy * invH);
            int botC = lerpArgb(topArgb, bottomArgb, (h - 1 - dy) * invH);
            g.fill(x + inset, y + dy, x + w - inset, y + dy + 1, topC);
            g.fill(x + inset, y + h - 1 - dy, x + w - inset, y + h - dy, botC);
        }
        if (h > 2 * r) {
            int midTop = lerpArgb(topArgb, bottomArgb, r * invH);
            int midBot = lerpArgb(topArgb, bottomArgb, (h - r) * invH);
            g.fillGradient(x, y + r, x + w, y + h - r, midTop, midBot);
        }
    }

    /** Crisp 1 px rounded outline matching {@link #roundedFill}. */
    public void roundedOutline(int x, int y, int w, int h, int radius, int argb) {
        if (w <= 1 || h <= 1 || (argb >>> 24) == 0) return;
        int r = Math.max(0, Math.min(radius, Math.min(w, h) / 2));
        if (r == 0) {
            outline(x, y, w, h, argb);
            return;
        }
        int topInset = cornerInset(r, 0);
        // Top and bottom straight spans
        g.fill(x + topInset, y, x + w - topInset, y + 1, argb);
        g.fill(x + topInset, y + h - 1, x + w - topInset, y + h, argb);
        // Left and right straight spans
        if (h > 2 * r) {
            g.fill(x, y + r, x + 1, y + h - r, argb);
            g.fill(x + w - 1, y + r, x + w, y + h - r, argb);
        }
        // Corner pixels connecting consecutive insets cleanly
        int prevInset = topInset;
        for (int dy = 1; dy < r; dy++) {
            int inset = cornerInset(r, dy);
            int span = Math.max(1, prevInset - inset);
            g.fill(x + inset, y + dy, x + inset + span, y + dy + 1, argb);
            g.fill(x + w - inset - span, y + dy, x + w - inset, y + dy + 1, argb);
            g.fill(x + inset, y + h - 1 - dy, x + inset + span, y + h - dy, argb);
            g.fill(x + w - inset - span, y + h - 1 - dy, x + w - inset, y + h - dy, argb);
            prevInset = inset;
        }
    }

    /** Layered obsidian glass panel: rounded fill/gradient, hairline border, and subtle top specular edge. */
    public void roundedPanel(int x, int y, int w, int h, int radius, int topArgb, int bottomArgb,
                             int borderArgb, int topHighlightArgb) {
        roundedGradient(x, y, w, h, radius, topArgb, bottomArgb);
        if ((topHighlightArgb >>> 24) != 0 && w > 2 * radius + 2 && h > 3) {
            int inset = Math.max(1, cornerInset(Math.min(radius, Math.min(w, h) / 2), 1));
            g.fill(x + inset, y + 1, x + w - inset, y + 2, topHighlightArgb);
        }
        roundedOutline(x, y, w, h, radius, borderArgb);
    }

    private static int cornerInset(int r, int dy) {
        if (r <= 1) return dy == 0 ? 1 : 0;
        if (r == 2) return dy == 0 ? 2 : 1;
        if (r == 3) return dy == 0 ? 3 : dy == 1 ? 1 : 1;
        if (r == 4) return dy == 0 ? 3 : dy == 1 ? 2 : dy == 2 ? 1 : 1;
        double d = r - dy - 0.5;
        return Math.max(0, (int) Math.floor(r - Math.sqrt(Math.max(0.0, (double) r * r - d * d))));
    }

    private static int lerpArgb(int a, int b, float t) {
        if (t <= 0f) return a;
        if (t >= 1f) return b;
        int aa = (a >>> 24) & 0xFF, ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >>> 16) & 0xFF, bg = (b >>> 8) & 0xFF, bb = b & 0xFF;
        return (Math.round(aa + (ba - aa) * t) << 24)
                | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8)
                | Math.round(ab + (bb - ab) * t);
    }

    /** A GUI atlas sprite (nine-sliced or stretched as its .mcmeta says), so resource packs restyle it. */
    public void sprite(Identifier sprite, int x, int y, int w, int h) {
        //? if >=1.21.6 {
        g.blitSprite(GUI_TEXTURED, sprite, x, y, w, h);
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
        g.blit(GUI_TEXTURED, texture, x, y, uPx, vPx, w, h, srcW, srcH, texW, texH, color);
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
        g.blit(GUI_TEXTURED, texture, x, y, u, v, w, h, texW, texH);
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
        scaledText(text, (float) x, (float) y, (float) scale, color);
    }

    /** Text drawn at fractional scale, top left at (x, y). */
    public void scaledText(String text, float x, float y, float scale, int color) {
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

    /** Component drawn at fractional scale, top left at (x, y). */
    public void scaledText(Component text, float x, float y, float scale, int color) {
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
        scaledText(text, (float) x, (float) y, (float) scale, color);
    }

    /** A line drawn at fractional scale, top left at (x, y). */
    public void scaledText(FormattedCharSequence text, float x, float y, float scale, int color) {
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

    /** Scales subsequent draws around (cx, cy) — used for smooth modal open animations. */
    public void pushScaleAround(float cx, float cy, float scale) {
        //? if >=1.21.6 {
        g.pose().pushMatrix();
        g.pose().translate(cx, cy);
        g.pose().scale(scale, scale);
        g.pose().translate(-cx, -cy);
        //?} else {
        /*g.pose().pushPose();
        g.pose().translate(cx, cy, 0);
        g.pose().scale(scale, scale, 1);
        g.pose().translate(-cx, -cy, 0);
        *///?}
    }

    public void popScale() {
        //? if >=1.21.6 {
        g.pose().popMatrix();
        //?} else {
        /*g.pose().popPose();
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

    /** Draws above everything the screen drew so far. */
    public void above(Runnable drawing) {
        //? if >=1.21.6 {
        g.nextStratum();
        drawing.run();
        //?} else {
        /*g.pose().pushPose();
        g.pose().translate(0f, 0f, 400f);
        drawing.run();
        g.pose().popPose();
        *///?}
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
