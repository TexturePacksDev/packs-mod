package gg.texturepacks.mod.legacy.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.input.Keyboard;

import java.io.IOException;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * A Packs popup on 1.8.9 (Filters, Settings, Recolor, What Packs sends): the Packs page it came
 * from stays drawn behind a dark scrim, the popup is a flat dark gray panel with a 1 px gray border
 * and square corners, its title at 1.5x in white at the top left, vanilla buttons inside, tooltips
 * after a short hover. Over a Packs page the popup stays between that page's header and footer and
 * no wider than its column plus 40 px (when the content fits). Esc goes back. A subclass sizes the
 * panel with {@link #panel} in its initGui and lays its content out from {@link #contentTop()}.
 */
public abstract class OptionsGui extends GuiScreen {
    /** Inner padding of the panel, and the room the title takes at its top (12 px of 1.5x text). */
    protected static final int PAD = 10;
    protected static final int TITLE_H = 30;
    private static final float TITLE_SCALE = 1.5f;
    /** Space kept between a popup and the page's header and footer. */
    private static final int FRAME_GAP = 6;
    /** A toggle row's ON / OFF button. */
    protected static final int TOGGLE_W = 44;

    protected final GuiScreen parent;
    protected final String title;
    private final Map<GuiButton, String> tooltips = new IdentityHashMap<GuiButton, String>();
    private GuiButton hoverButton;
    private long hoverSince;
    protected int panelX;
    protected int panelY;
    protected int panelW;
    protected int panelH;

    protected OptionsGui(GuiScreen parent, String title) {
        this.parent = parent;
        this.title = title;
    }

    protected void tooltip(GuiButton b, String text) {
        tooltips.put(b, text);
    }

    /** The Packs page behind, sized to this screen, or null. */
    private PacksScreen page() {
        if (!(parent instanceof PacksScreen)) return null;
        if (parent.width != width || parent.height != height) parent.setWorldAndResolution(mc, width, height);
        return (PacksScreen) parent;
    }

    /** The tallest panel that stays between the page's header and footer (the whole screen elsewhere). */
    protected int maxPanelHeight() {
        PacksScreen page = page();
        return page == null ? height - 8 : Math.max(0, page.bottom() - page.top() - 2 * FRAME_GAP);
    }

    /**
     * Sizes the panel ({@code innerH} is the content under the title) and centres it: between the
     * page's header and footer when it fits there, else on the whole screen.
     */
    protected void panel(int w, int innerH) {
        PacksScreen page = page();
        int want = TITLE_H + innerH + PAD;
        if (page != null && want <= maxPanelHeight()) {
            panelW = Math.min(w, Math.min(width - 8, page.contentWidth() + 40));
            panelH = want;
            int top = page.top() + FRAME_GAP;
            panelY = top + (page.bottom() - FRAME_GAP - top - panelH) / 2;
        } else {
            panelW = Math.min(w, width - 8);
            panelH = Math.min(want, height - 8);
            panelY = Math.max(4, (height - panelH) / 2);
        }
        panelX = (width - panelW) / 2;
    }

    /** Top of the content area, under the title. */
    protected int contentTop() {
        return panelY + TITLE_H;
    }

    /** Left and width of the content area, inside the padding. */
    protected int contentLeft() {
        return panelX + PAD;
    }

    protected int contentWidth() {
        return panelW - 2 * PAD;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawBehind(partialTicks);
        Ui.modal(panelX, panelY, panelW, panelH);
        GlStateManager.pushMatrix();
        GlStateManager.translate(panelX + PAD, panelY + PAD, 0);
        GlStateManager.scale(TITLE_SCALE, TITLE_SCALE, 1f);
        Ui.text(title, 0, 0, Ui.WHITE);
        GlStateManager.popMatrix();
        drawContent(mouseX, mouseY);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        super.drawScreen(mouseX, mouseY, partialTicks);
        GuiButton over = null;
        for (GuiButton b : buttonList) {
            if (b.visible && mouseX >= b.xPosition && mouseY >= b.yPosition && mouseX < b.xPosition + b.width && mouseY < b.yPosition + b.height) over = b;
        }
        if (over != hoverButton) {
            hoverButton = over;
            hoverSince = System.currentTimeMillis();
        }
        if (over != null && System.currentTimeMillis() - hoverSince > 500 && tooltips.containsKey(over)) {
            List<String> lines = fontRendererObj.listFormattedStringToWidth(tooltips.get(over), 200);
            drawHoveringText(lines, mouseX, mouseY);
        }
    }

    /**
     * The Packs page this popup came from, under a scrim (a page that was never shown, or a screen
     * that is not a Packs page, gets the vanilla background instead).
     */
    private void drawBehind(float partialTicks) {
        if (parent instanceof PacksGui || parent instanceof OptionsGui) {
            if (parent.width != width || parent.height != height) parent.setWorldAndResolution(mc, width, height);
            parent.drawScreen(-1, -1, partialTicks);
            // The popup draws over whatever depth the page left behind.
            GlStateManager.clear(256);
            GlStateManager.disableLighting();
            Ui.scrim(width, height);
        } else {
            drawDefaultBackground();
        }
    }

    protected void drawContent(int mouseX, int mouseY) {
    }

    /** A toggle row's label, vertically centred on the 20 px button row at {@code y}. */
    protected void rowLabel(String label, int y) {
        Ui.text(label, contentLeft(), y + 6, Ui.WHITE);
    }

    /** A toggle row's ON / OFF button at the right of the content area. */
    protected GuiButton toggleButton(int id, int y, boolean on) {
        GuiButton b = new GuiButton(id, contentLeft() + contentWidth() - TOGGLE_W, y, TOGGLE_W, 20, "");
        Ui.toggle(b, on);
        return b;
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            close();
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    protected void close() {
        mc.displayGuiScreen(parent);
    }
}
