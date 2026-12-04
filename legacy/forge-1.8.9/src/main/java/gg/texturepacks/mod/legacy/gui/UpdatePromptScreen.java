package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.core.update.UpdateChecker;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.input.Keyboard;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The update prompt shown once per session on 1.8.9 Forge when a newer Modrinth release exists:
 * a flat dark popup panel with the versions, a green Open (the main action), Skip and Later.
 */
public final class UpdatePromptScreen extends GuiScreen {
    private static final int ID_OPEN = 1;
    private static final int ID_SKIP = 2;
    private static final int ID_LATER = 3;
    private static final int BUTTON_GAP = 6;

    private final GuiScreen parent;
    private final PacksCore core;
    private final UpdateChecker.UpdateInfo update;
    /** Text made in initGui, not every frame. */
    private String versions = "";
    private final List<String> detail = new ArrayList<String>();
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;

    public UpdatePromptScreen(GuiScreen parent, PacksCore core, UpdateChecker.UpdateInfo update) {
        this.parent = parent;
        this.core = core;
        this.update = update;
    }

    @Override
    public void initGui() {
        buttonList.clear();
        int innerW = Math.max(200, Math.min(280, width - 48));
        versions = "v" + update.currentVersion + "  ->  v" + update.latestVersion;
        detail.clear();
        detail.addAll(fontRendererObj.listFormattedStringToWidth(Ui.tr("packs.update.detail"), innerW));
        panelW = innerW + 20;
        panelH = 10 + 22 + 14 + 14 + detail.size() * 11 + 8 + 20 + 6 + 20 + 10;
        panelX = (width - panelW) / 2;
        panelY = Math.max(4, (height - panelH) / 2);
        int left = panelX + 10;
        int halfW = (innerW - BUTTON_GAP) / 2;
        int btnY = panelY + panelH - 10 - 20 - 6 - 20;

        buttonList.add(new ProgressButton(ID_OPEN, left, btnY, innerW, 20, Ui.tr("packs.update.open")));
        buttonList.add(new GuiButton(ID_SKIP, left, btnY + 26, halfW, 20, Ui.tr("packs.update.skip")));
        buttonList.add(new GuiButton(ID_LATER, left + innerW - halfW, btnY + 26, halfW, 20, Ui.tr("packs.update.later")));
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == ID_OPEN) {
            Ui.openLink(update.url);
            close();
        } else if (button.id == ID_SKIP) {
            core.editSettings(new PacksCore.SettingsEditor() {
                @Override
                public void edit(Settings s) {
                    s.skippedUpdateVersion = update.latestVersion;
                }
            });
            close();
        } else if (button.id == ID_LATER) {
            close();
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            close();
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    private void close() {
        mc.displayGuiScreen(parent);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        Ui.modal(panelX, panelY, panelW, panelH);
        int cx = width / 2;
        int top = panelY + 10;

        // The popup's title: 1.5x, white, at the panel's top left.
        GlStateManager.pushMatrix();
        GlStateManager.translate(panelX + 10, top, 0);
        GlStateManager.scale(1.5f, 1.5f, 1f);
        Ui.text(Ui.tr("packs.update.title"), 0, 0, Ui.WHITE);
        GlStateManager.popMatrix();
        drawCenteredString(fontRendererObj, Ui.tr("packs.update.headline"), cx, top + 22, Ui.BODY);
        drawCenteredString(fontRendererObj, versions, cx, top + 36, Ui.GREEN);

        int y = top + 50;
        for (int i = 0; i < detail.size(); i++) {
            drawCenteredString(fontRendererObj, detail.get(i), cx, y, Ui.GREY);
            y += 11;
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }
}
