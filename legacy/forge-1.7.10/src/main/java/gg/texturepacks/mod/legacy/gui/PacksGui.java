package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.legacy.LegacyClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Base of every Packs screen on 1.7.10: the vanilla default background (dirt on the title screen,
 * the dimmed world in game) with thin header and footer separators, a scrolling list area clipped
 * between them, button tooltips after a short hover, buttons that live inside the scrolling area
 * (clipped with it, clicked only inside the list), and Esc goes back one level.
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

    /** Top of the scrolling area (the header separator ends here). */
    protected int listTop() {
        return 32;
    }

    /** Bottom of the scrolling area (the footer separator starts here). */
    protected int listBottom() {
        return height - 32;
    }

    // ------------------------------------------------------------------ tooltips

    protected void tooltip(GuiButton b, String text) {
        if (text == null) tooltips.remove(b);
        else tooltips.put(b, text);
    }

    /** Shows a tooltip at the mouse this frame (drawn last). */
    @SuppressWarnings("unchecked")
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
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_FOG);
        drawDefaultBackground();
        Ui.beginClip(top, bottom);
        drawList(mouseX, mouseY, partialTicks);
        boolean inList = mouseY >= top && mouseY < bottom;
        // Buttons draw their texture with the current colour: never with a fill's tint.
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        for (GuiButton b : listButtons) {
            if (!b.visible) continue;
            // Hover only inside the visible list (a button scrolled out of it is not hovered).
            b.drawButton(mc, inList ? mouseX : -1, inList ? mouseY : -1);
        }
        drawListOverlay(mouseX, mouseY, partialTicks);
        Ui.endClip();
        // A screen without a header (the pack page) has no header separator.
        if (top >= 20) Ui.headerSeparator(0, top, width);
        if (bottom < height) Ui.footerSeparator(0, bottom, width);
        drawFrameContent(mouseX, mouseY, partialTicks);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        super.drawScreen(mouseX, mouseY, partialTicks);
        drawAfter(mouseX, mouseY, partialTicks);
        buttonTooltips(mouseX, mouseY, inList);
        if (pendingTooltip != null && !pendingTooltip.isEmpty()) {
            drawHoveringText(pendingTooltip, tipX, tipY, fontRendererObj);
            GL11.glDisable(GL11.GL_LIGHTING);
        }
    }

    /** The scrolling content, clipped to the list area. */
    protected abstract void drawList(int mouseX, int mouseY, float partialTicks);

    /** Drawn over the list, clipped with it (scrollbars). */
    protected void drawListOverlay(int mouseX, int mouseY, float partialTicks) {
    }

    /** Header and footer content (titles), drawn outside the list and under the buttons. */
    protected void drawFrameContent(int mouseX, int mouseY, float partialTicks) {
    }

    /** Drawn over everything except tooltips. */
    protected void drawAfter(int mouseX, int mouseY, float partialTicks) {
    }

    private void buttonTooltips(int mouseX, int mouseY, boolean inList) {
        GuiButton over = null;
        for (Object o : buttonList) {
            GuiButton b = (GuiButton) o;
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
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton == 0 && mouseY >= listTop() && mouseY < listBottom()) {
            for (GuiButton b : new ArrayList<GuiButton>(listButtons)) {
                if (b.visible && b.mousePressed(mc, mouseX, mouseY)) {
                    pressedListButton = b;
                    b.func_146113_a(mc.getSoundHandler());
                    actionPerformed(b);
                    return;
                }
            }
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
        if (mouseY >= listTop() && mouseY < listBottom()) listClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void mouseMovedOrUp(int mouseX, int mouseY, int state) {
        if (state >= 0 && pressedListButton != null && state == 0) {
            pressedListButton.mouseReleased(mouseX, mouseY);
            pressedListButton = null;
        }
        super.mouseMovedOrUp(mouseX, mouseY, state);
    }

    /** A click inside the list area that no button took. */
    protected void listClicked(int mouseX, int mouseY, int button) {
    }

    @Override
    public void handleMouseInput() {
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
    protected void keyTyped(char typedChar, int keyCode) {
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

    /** A player's face (skin face plus hat layer) at x, y in size px. 1.7.10 skins are 64x32. */
    public static void face(UUID id, int x, int y, int size) {
        Minecraft mc = Minecraft.getMinecraft();
        ResourceLocation skin = null;
        if (id != null) {
            if (mc.thePlayer != null && id.equals(mc.thePlayer.getUniqueID())) {
                skin = mc.thePlayer.getLocationSkin();
            } else if (mc.theWorld != null) {
                for (Object obj : mc.theWorld.playerEntities) {
                    if (obj instanceof AbstractClientPlayer) {
                        AbstractClientPlayer player = (AbstractClientPlayer) obj;
                        if (id.equals(player.getUniqueID())) {
                            skin = player.getLocationSkin();
                            break;
                        }
                    }
                }
            }
        }
        if (skin == null) skin = AbstractClientPlayer.locationStevePng;
        mc.getTextureManager().bindTexture(skin);
        GL11.glEnable(GL11.GL_BLEND);
        OpenGlHelper.glBlendFunc(770, 771, 1, 0);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        Ui.drawScaledCustomSizeModalRect(x, y, 8.0F, 8.0F, 8, 8, size, size, 64.0F, 32.0F);
        Ui.drawScaledCustomSizeModalRect(x, y, 40.0F, 8.0F, 8, 8, size, size, 64.0F, 32.0F);
        GL11.glDisable(GL11.GL_BLEND);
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
