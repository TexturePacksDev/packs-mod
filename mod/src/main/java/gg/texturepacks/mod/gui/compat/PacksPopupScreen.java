package gg.texturepacks.mod.gui.compat;

import gg.texturepacks.mod.gui.Theme;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
//? if >=1.21.9 {
import net.minecraft.client.input.MouseButtonEvent;
//?}

/**
 * Base class for modal popup screens drawn over a parent screen (Pack Detail, Filters, Recolor,
 * Settings): the parent is drawn as it is, a flat {@link Theme#MODAL_SCRIM} dims it, and the panel
 * is a flat {@link Theme#modalSurface} with square corners. Also isolates multi-version parent
 * init/resize, the stratum/depth-clear between parent and popup, and click-outside-to-close.
 */
public abstract class PacksPopupScreen extends PacksBaseScreen {
    private boolean pressedOutside;

    protected PacksPopupScreen(Component title) {
        super(title);
    }

    /** The underlying screen drawn behind the darkened popup backdrop (may be null for standalone modals). */
    protected abstract Screen popupParent();

    /** The centered popup content layout whose bounds determine the panel frame (null when screen draws its own panel). */
    protected abstract Layout popupLayout();

    /** Horizontal and vertical padding around {@link #popupLayout()} when drawn automatically. */
    protected int popupPadding() {
        return 16;
    }

    /** Draws the popup panel (flat, 1 px border, square); override for custom modal bounds. */
    protected void drawPopupChrome(Gfx g) {
        Layout layout = popupLayout();
        if (layout == null) return;
        int pad = popupPadding();
        Theme.modalSurface(g, layout.getX() - pad, layout.getY() - pad,
                layout.getWidth() + 2 * pad, layout.getHeight() + 2 * pad, 0);
    }

    /**
     * Bounds {@code {x, y, w, h}} of the modal panel for click-outside-to-close, or {@code null}
     * to disable outside dismissal. Default derives bounds from {@link #popupLayout()} + padding.
     */
    protected int[] modalBounds() {
        Layout layout = popupLayout();
        if (layout == null) return null;
        int pad = popupPadding();
        return new int[]{layout.getX() - pad, layout.getY() - pad, layout.getWidth() + 2 * pad, layout.getHeight() + 2 * pad};
    }

    private boolean isOutsideModal(double mx, double my) {
        int[] b = modalBounds();
        if (b == null || b.length < 4 || b[2] <= 0 || b[3] <= 0) return false;
        return mx < b[0] || mx >= b[0] + b[2] || my < b[1] || my >= b[1] + b[3];
    }

    //? if >=1.21.9 {
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            pressedOutside = false;
            return true;
        }
        if (PacksWidget.button(event.button()) == 0 && isOutsideModal(event.x(), event.y())) {
            pressedOutside = true;
            return true;
        }
        pressedOutside = false;
        return false;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (pressedOutside && PacksWidget.button(event.button()) == 0) {
            pressedOutside = false;
            if (isOutsideModal(event.x(), event.y())) {
                onClose();
                return true;
            }
        }
        return super.mouseReleased(event);
    }
    //?} else {
    /*@Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) {
            pressedOutside = false;
            return true;
        }
        if (PacksWidget.button(button) == 0 && isOutsideModal(x, y)) {
            pressedOutside = true;
            return true;
        }
        pressedOutside = false;
        return false;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (pressedOutside && PacksWidget.button(button) == 0) {
            pressedOutside = false;
            if (isOutsideModal(x, y)) {
                onClose();
                return true;
            }
        }
        return super.mouseReleased(x, y, button);
    }
    *///?}

    /** Initializes the parent screen at the current viewport dimensions (version-neutral). */
    protected final void initParent() {
        Screen parent = popupParent();
        if (parent == null) return;
        //? if >=1.21.11 {
        parent.init(width, height);
        //?} else {
        /*parent.init(minecraft, width, height);
        *///?}
    }

    /** Resizes the parent screen at the current viewport dimensions (version-neutral). */
    protected final void resizeParent() {
        Screen parent = popupParent();
        if (parent == null) return;
        //? if >=1.21.11 {
        parent.resize(width, height);
        //?} else {
        /*parent.resize(minecraft, width, height);
        *///?}
    }

    @Override
    protected void drawMenuBackground(Gfx g) {
        // With a parent, extractBackground/renderBackground draws the parent and the scrim instead;
        // a standalone popup sits on vanilla's own menu background.
        if (popupParent() == null) super.drawMenuBackground(g);
    }

    //? if >=26.4 {
    /*@Override
    public void extractBackground(net.minecraft.client.gui.GuiGraphicsExtractor graphics) {
        Screen parent = popupParent();
        if (parent != null) {
            // Vanilla's own way to draw a screen behind another: no hover or tooltips in it.
            extractBackgroundScreen(graphics, parent);
            graphics.nextStratum();
            Gfx g = Gfx.wrap(graphics);
            g.fill(0, 0, width, height, Theme.MODAL_SCRIM);
            drawPopupChrome(g);
        } else {
            super.extractBackground(graphics);
            drawPopupChrome(Gfx.wrap(graphics));
        }
    }
    *///?} elif >=26.1 {
    @Override
    public void extractBackground(net.minecraft.client.gui.GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        Screen parent = popupParent();
        if (parent != null) {
            parent.extractBackground(graphics, mouseX, mouseY, delta);
            graphics.nextStratum();
            parent.extractRenderState(graphics, -1, -1, delta);
            graphics.nextStratum();
            Gfx g = Gfx.wrap(graphics);
            g.fill(0, 0, width, height, Theme.MODAL_SCRIM);
            drawPopupChrome(g);
        } else {
            super.extractBackground(graphics, mouseX, mouseY, delta);
            drawPopupChrome(Gfx.wrap(graphics));
        }
    }
    //?} elif >=1.21.6 {
    /*@Override
    public void renderBackground(net.minecraft.client.gui.GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        Screen parent = popupParent();
        if (parent != null) {
            parent.renderBackground(graphics, mouseX, mouseY, delta);
            graphics.nextStratum();
            parent.render(graphics, -1, -1, delta);
            graphics.nextStratum();
            Gfx g = Gfx.wrap(graphics);
            g.fill(0, 0, width, height, Theme.MODAL_SCRIM);
            drawPopupChrome(g);
        } else {
            super.renderBackground(graphics, mouseX, mouseY, delta);
            drawPopupChrome(Gfx.wrap(graphics));
        }
    }
    *///?} elif >=1.21.5 {
    /*@Override
    public void renderBackground(net.minecraft.client.gui.GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        Screen parent = popupParent();
        if (parent != null) {
            parent.render(graphics, -1, -1, delta);
            graphics.flush();
            com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder()
                    .clearDepthTexture(net.minecraft.client.Minecraft.getInstance().getMainRenderTarget().getDepthTexture(), 1.0);
            Gfx g = Gfx.wrap(graphics);
            g.fill(0, 0, width, height, Theme.MODAL_SCRIM);
            drawPopupChrome(g);
        } else {
            super.renderBackground(graphics, mouseX, mouseY, delta);
            drawPopupChrome(Gfx.wrap(graphics));
        }
    }
    *///?} elif >=1.21.2 {
    /*@Override
    public void renderBackground(net.minecraft.client.gui.GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        Screen parent = popupParent();
        if (parent != null) {
            parent.render(graphics, -1, -1, delta);
            graphics.flush();
            com.mojang.blaze3d.systems.RenderSystem.clear(256);
            Gfx g = Gfx.wrap(graphics);
            g.fill(0, 0, width, height, Theme.MODAL_SCRIM);
            drawPopupChrome(g);
        } else {
            super.renderBackground(graphics, mouseX, mouseY, delta);
            drawPopupChrome(Gfx.wrap(graphics));
        }
    }
    *///?} else {
    /*@Override
    public void renderBackground(net.minecraft.client.gui.GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        Screen parent = popupParent();
        if (parent != null) {
            parent.render(graphics, -1, -1, delta);
            graphics.flush();
            com.mojang.blaze3d.systems.RenderSystem.clear(256, net.minecraft.client.Minecraft.ON_OSX);
            Gfx g = Gfx.wrap(graphics);
            g.fill(0, 0, width, height, Theme.MODAL_SCRIM);
            drawPopupChrome(g);
        } else {
            super.renderBackground(graphics, mouseX, mouseY, delta);
            drawPopupChrome(Gfx.wrap(graphics));
        }
    }
    *///?}
}
