package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.legacy.LegacyClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Base of every Packs screen on 1.8.9: the vanilla GuiSlot screen language (dirt header and
 * footer bands over a darker scrolling list background), button tooltips after a short hover,
 * buttons that live inside the scrolling area (drawn under the bands, clicked only inside the
 * list), Esc goes back one level, and the texture budget per frame.
 */
public abstract class PacksGui extends GuiScreen {
    protected final GuiScreen parent;
    /** Buttons inside the scrolling area (vanilla GuiKeyBindingList draws its row buttons the same way). */
    protected final List<GuiButton> listButtons = new ArrayList<GuiButton>();
    private final Map<GuiButton, String> tooltips = new IdentityHashMap<GuiButton, String>();
    private GuiButton hoverButton;
    private long hoverSince;
    private List<String> pendingTooltip;
    private int tipX;
    private int tipY;
    private GuiButton pressedListButton;

    protected PacksGui(GuiScreen parent) {
        this.parent = parent;
    }

    // ------------------------------------------------------------------ layout hooks

    /** Top of the scrolling area (the header band ends here). */
    protected int listTop() {
        return 32;
    }

    /** Bottom of the scrolling area (the footer band starts here). */
    protected int listBottom() {
        return height - 32;
    }

    /** Current scroll of the list area (for the background texture offset). */
    protected float listScroll() {
        return 0;
    }

    // ------------------------------------------------------------------ tooltips

    protected void tooltip(GuiButton b, String text) {
        if (text == null) tooltips.remove(b);
        else tooltips.put(b, text);
    }

    /** Shows a tooltip at the mouse this frame (drawn last). */
    protected void showTooltip(String text, int x, int y) {
        if (text == null || text.isEmpty()) return;
        pendingTooltip = fontRendererObj.listFormattedStringToWidth(text, Math.max(120, Math.min(220, width / 2)));
        tipX = x;
        tipY = y;
    }

    protected void showTooltip(List<String> lines, int x, int y) {
        pendingTooltip = lines;
        tipX = x;
        tipY = y;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        pendingTooltip = null;
        int top = listTop();
        int bottom = listBottom();
        GlStateManager.disableLighting();
        GlStateManager.disableFog();
        Ui.dirt(0, top, width, bottom, 32, listScroll());
        drawList(mouseX, mouseY, partialTicks);
        boolean inList = mouseY >= top && mouseY < bottom;
        for (GuiButton b : listButtons) {
            if (!b.visible) continue;
            // Hover only inside the visible list (a button under a band is not hovered).
            b.drawButton(mc, inList ? mouseX : -1, inList ? mouseY : -1);
        }
        drawListOverlay(mouseX, mouseY, partialTicks);
        Ui.bands(width, height, top, bottom);
        drawFrameContent(mouseX, mouseY, partialTicks);
        super.drawScreen(mouseX, mouseY, partialTicks);
        drawAfter(mouseX, mouseY, partialTicks);
        buttonTooltips(mouseX, mouseY, inList);
        if (pendingTooltip != null && !pendingTooltip.isEmpty()) {
            drawHoveringText(pendingTooltip, tipX, tipY);
            GlStateManager.disableLighting();
        }
    }

    /** The scrolling content, drawn before the bands (which clip it like vanilla). */
    protected abstract void drawList(int mouseX, int mouseY, float partialTicks);

    /** Drawn over the list but under the bands (scrollbars). */
    protected void drawListOverlay(int mouseX, int mouseY, float partialTicks) {
    }

    /** Header and footer content (titles), drawn over the bands and under the buttons. */
    protected void drawFrameContent(int mouseX, int mouseY, float partialTicks) {
    }

    /** Drawn over everything except tooltips. */
    protected void drawAfter(int mouseX, int mouseY, float partialTicks) {
    }

    private void buttonTooltips(int mouseX, int mouseY, boolean inList) {
        GuiButton over = null;
        for (GuiButton b : buttonList) {
            if (b.visible && hit(b, mouseX, mouseY)) over = b;
        }
        if (over == null && inList) {
            for (GuiButton b : listButtons) {
                if (b.visible && hit(b, mouseX, mouseY)) over = b;
            }
        }
        if (over != hoverButton) {
            hoverButton = over;
            hoverSince = System.currentTimeMillis();
        }
        if (over != null && pendingTooltip == null && System.currentTimeMillis() - hoverSince > 500) {
            String t = tooltips.get(over);
            if (t != null) showTooltip(t, mouseX, mouseY);
        }
    }

    protected static boolean hit(GuiButton b, int x, int y) {
        return x >= b.xPosition && y >= b.yPosition && x < b.xPosition + b.width && y < b.yPosition + b.height;
    }

    // ------------------------------------------------------------------ input

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (mouseButton == 0 && mouseY >= listTop() && mouseY < listBottom()) {
            for (GuiButton b : new ArrayList<GuiButton>(listButtons)) {
                if (b.visible && b.mousePressed(mc, mouseX, mouseY)) {
                    pressedListButton = b;
                    b.playPressSound(mc.getSoundHandler());
                    actionPerformed(b);
                    return;
                }
            }
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
        if (mouseY >= listTop() && mouseY < listBottom()) listClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        if (pressedListButton != null && state == 0) {
            pressedListButton.mouseReleased(mouseX, mouseY);
            pressedListButton = null;
        }
        super.mouseReleased(mouseX, mouseY, state);
    }

    /** A click inside the list area that no button took. */
    protected void listClicked(int mouseX, int mouseY, int button) {
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            int mx = Mouse.getEventX() * width / mc.displayWidth;
            int my = height - Mouse.getEventY() * height / mc.displayHeight - 1;
            mouseWheel(wheel > 0 ? 1 : -1, mx, my);
        }
    }

    /** Wheel: +1 up, -1 down. */
    protected void mouseWheel(int direction, int mouseX, int mouseY) {
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            back();
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    /** Esc: one level back. */
    protected void back() {
        mc.displayGuiScreen(parent);
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
    }

    // ------------------------------------------------------------------ faces

    /** A player's face (skin face plus hat layer) at x, y in size px. */
    public static void face(UUID id, int x, int y, int size) {
        Minecraft mc = Minecraft.getMinecraft();
        ResourceLocation skin = null;
        if (mc.getNetHandler() != null && id != null) {
            NetworkPlayerInfo info = mc.getNetHandler().getPlayerInfo(id);
            if (info != null) skin = info.getLocationSkin();
        }
        if (skin == null) skin = id == null ? DefaultPlayerSkin.getDefaultSkinLegacy() : DefaultPlayerSkin.getDefaultSkin(id);
        Ui.sprite(skin, x, y, size, size, 8, 8, 8, 8, 64, 64);
        Ui.sprite(skin, x, y, size, size, 40, 8, 8, 8, 64, 64);
    }

    /** True for every Packs screen (the texture trim waits until none is open). */
    public static boolean isPacks(GuiScreen s) {
        return s instanceof PacksGui || s instanceof OptionsGui || s instanceof LinkScreen;
    }

    /** Core not ready yet: starts it (screens paint their loading state until then). */
    protected static void ensureCore() {
        if (LegacyClient.coreOrNull() == null) LegacyClient.startNow();
    }
}
