package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.core.update.UpdateChecker;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;

import java.io.IOException;
import java.util.List;

/** Clean modal update prompt shown once per session on 1.8.9 Forge when a newer Modrinth release exists. */
public final class UpdatePromptScreen extends GuiScreen {
    private static final int ID_OPEN = 1;
    private static final int ID_SKIP = 2;
    private static final int ID_LATER = 3;
    private static final int BUTTON_GAP = 6;

    private final GuiScreen parent;
    private final PacksCore core;
    private final UpdateChecker.UpdateInfo update;

    public UpdatePromptScreen(GuiScreen parent, PacksCore core, UpdateChecker.UpdateInfo update) {
        this.parent = parent;
        this.core = core;
        this.update = update;
    }

    @Override
    public void initGui() {
        buttonList.clear();
        int panelW = Math.max(220, Math.min(280, width - 48));
        int left = (width - panelW) / 2;
        int halfW = (panelW - BUTTON_GAP) / 2;
        int btnY = height / 2 + 12;

        buttonList.add(new GuiButton(ID_OPEN, left, btnY, panelW, 20, Ui.tr("packs.update.open")));
        buttonList.add(new GuiButton(ID_SKIP, left, btnY + 26, halfW, 20, Ui.tr("packs.update.skip")));
        buttonList.add(new GuiButton(ID_LATER, left + halfW + BUTTON_GAP, btnY + 26, halfW, 20, Ui.tr("packs.update.later")));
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
        int cx = width / 2;
        int top = height / 2 - 58;

        drawCenteredString(fontRendererObj, Ui.tr("packs.update.title"), cx, top, Ui.WHITE);
        drawCenteredString(fontRendererObj, Ui.tr("packs.update.headline"), cx, top + 16, Ui.WHITE);

        String verText = "v" + update.currentVersion + "  ->  v" + update.latestVersion;
        drawCenteredString(fontRendererObj, verText, cx, top + 30, Ui.GREEN);

        List<String> lines = fontRendererObj.listFormattedStringToWidth(Ui.tr("packs.update.detail"), Math.max(200, Math.min(300, width - 48)));
        int y = top + 46;
        for (String line : lines) {
            drawCenteredString(fontRendererObj, line, cx, y, Ui.GREY);
            y += 11;
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }
}
