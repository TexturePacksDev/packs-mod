package gg.texturepacks.mod.ornithe.gui;

import gg.texturepacks.mod.ornithe.OrnitheClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.resource.skin.DefaultSkinUtils;
import net.minecraft.resource.Identifier;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Base of scrolling Packs screens on Ornithe 1.8.9: vanilla menu background, a list clipped between the
 * header and footer separators, list buttons, and delayed button tooltips.
 */
public abstract class PacksGui extends Screen {
    protected final Screen parent;
    protected final List<ButtonWidget> listButtons = new ArrayList<ButtonWidget>();
    private final Map<ButtonWidget, String> tooltips = new IdentityHashMap<ButtonWidget, String>();
    private ButtonWidget hoverButton;
    private long hoverSince;
    private List<String> pendingTooltip;
    private int tipX;
    private int tipY;
    private ButtonWidget pressedListButton;

    protected PacksGui(Screen parent) {
        this.parent = parent;
    }

    protected int listTop() {
        return Ui.HEADER_H;
    }

    protected int listBottom() {
        return height - Ui.FOOTER_H;
    }

    protected void tooltip(ButtonWidget b, String text) {
        if (text == null) tooltips.remove(b);
        else tooltips.put(b, text);
    }

    protected void showTooltip(String text, int x, int y) {
        if (text == null || text.isEmpty()) return;
        pendingTooltip = textRenderer.split(text, Math.max(120, Math.min(220, width / 2)));
        tipX = x;
        tipY = y;
    }

    protected void showTooltip(List<String> lines, int x, int y) {
        pendingTooltip = lines;
        tipX = x;
        tipY = y;
    }

    @Override
    public void render(int mouseX, int mouseY, float partialTicks) {
        pendingTooltip = null;
        int top = listTop();
        int bottom = listBottom();
        GlStateManager.disableLighting();
        GlStateManager.disableFog();
        Ui.menuBackground(width, height, top, bottom);
        boolean inList = mouseY >= top && mouseY < bottom;
        Ui.scissor(width, height, top, bottom);
        drawList(mouseX, mouseY, partialTicks);
        Ui.resetColor();
        for (ButtonWidget b : listButtons) {
            if (!b.visible) continue;
            b.render(minecraft, inList ? mouseX : -1, inList ? mouseY : -1);
        }
        drawListOverlay(mouseX, mouseY, partialTicks);
        Ui.endScissor();
        if (top >= 24) Ui.headerSeparator(0, top, width);
        if (bottom < height) Ui.footerSeparator(0, bottom, width);
        drawFrameContent(mouseX, mouseY, partialTicks);
        Ui.resetColor();
        super.render(mouseX, mouseY, partialTicks);
        drawAfter(mouseX, mouseY, partialTicks);
        buttonTooltips(mouseX, mouseY, inList);
        if (pendingTooltip != null && !pendingTooltip.isEmpty()) {
            renderTooltip(pendingTooltip, tipX, tipY);
            GlStateManager.disableLighting();
        }
    }

    protected abstract void drawList(int mouseX, int mouseY, float partialTicks);

    protected void drawListOverlay(int mouseX, int mouseY, float partialTicks) {
    }

    protected void drawFrameContent(int mouseX, int mouseY, float partialTicks) {
    }

    protected void drawAfter(int mouseX, int mouseY, float partialTicks) {
    }

    private void buttonTooltips(int mouseX, int mouseY, boolean inList) {
        ButtonWidget over = null;
        for (ButtonWidget b : buttons) {
            if (b.visible && hit(b, mouseX, mouseY)) over = b;
        }
        if (over == null && inList) {
            for (ButtonWidget b : listButtons) {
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

    protected static boolean hit(ButtonWidget b, int x, int y) {
        return x >= b.x && y >= b.y && x < b.x + b.getWidth() && y < b.y + Ui.buttonHeight(b);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        if (mouseButton == 0 && mouseY >= listTop() && mouseY < listBottom()) {
            for (ButtonWidget b : new ArrayList<ButtonWidget>(listButtons)) {
                if (b.visible && b.mouseClicked(minecraft, mouseX, mouseY)) {
                    pressedListButton = b;
                    b.playClickSound(minecraft.getSoundManager());
                    buttonClicked(b);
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

    protected void listClicked(int mouseX, int mouseY, int button) {
    }

    @Override
    public void handleMouse() {
        super.handleMouse();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            int mx = Mouse.getEventX() * width / minecraft.width;
            int my = height - Mouse.getEventY() * height / minecraft.height - 1;
            mouseWheel(wheel > 0 ? 1 : -1, mx, my);
        }
    }

    protected void mouseWheel(int direction, int mouseX, int mouseY) {
    }

    @Override
    protected void keyPressed(char typedChar, int keyCode) {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            back();
            return;
        }
        super.keyPressed(typedChar, keyCode);
    }

    protected void back() {
        minecraft.openScreen(parent);
    }

    @Override
    public void removed() {
        Keyboard.enableRepeatEvents(false);
    }

    public static void face(UUID id, int x, int y, int size) {
        Minecraft mc = Minecraft.getInstance();
        Identifier skin = null;
        if (mc.getNetworkHandler() != null && id != null) {
            PlayerInfo info = mc.getNetworkHandler().getOnlinePlayer(id);
            if (info != null) skin = info.getSkinTexture();
        }
        if (skin == null) skin = id == null ? DefaultSkinUtils.getDefaultSkin() : DefaultSkinUtils.getDefaultSkin(id);
        Ui.sprite(skin, x, y, size, size, 8, 8, 8, 8, 64, 64);
        Ui.sprite(skin, x, y, size, size, 40, 8, 8, 8, 64, 64);
    }

    public static boolean isPacks(Screen s) {
        return s instanceof PacksGui || s instanceof OptionsGui || s instanceof LinkScreen;
    }

    protected static void ensureCore() {
        if (OrnitheClient.coreOrNull() == null) OrnitheClient.startNow();
    }
}
