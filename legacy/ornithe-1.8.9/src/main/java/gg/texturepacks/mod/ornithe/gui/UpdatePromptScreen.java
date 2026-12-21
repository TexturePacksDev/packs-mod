package gg.texturepacks.mod.ornithe.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.core.update.UpdateChecker;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.List;

/**
 * Update prompt shown once per session on Ornithe 1.8.9 when a newer Modrinth release exists: a flat dark panel
 * over the dimmed background, a green Open button and vanilla Skip and Later buttons.
 */
public final class UpdatePromptScreen extends Screen {
    private static final int ID_OPEN = 1;
    private static final int ID_SKIP = 2;
    private static final int ID_LATER = 3;
    private static final int BUTTON_GAP = 6;

    private final Screen parent;
    private final PacksCore core;
    private final UpdateChecker.UpdateInfo update;
    private final List<String> detail = new ArrayList<String>();
    private String versions = "";
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;

    public UpdatePromptScreen(Screen parent, PacksCore core, UpdateChecker.UpdateInfo update) {
        this.parent = parent;
        this.core = core;
        this.update = update;
    }

    @Override
    public void init() {
        buttons.clear();
        int rowW = Math.max(220, Math.min(280, width - 48));
        int left = (width - rowW) / 2;
        int halfW = (rowW - BUTTON_GAP) / 2;
        int btnY = height / 2 + 12;

        buttons.add(new ProgressButton(ID_OPEN, left, btnY, rowW, 20, Ui.tr("packs.update.open")));
        buttons.add(new ButtonWidget(ID_SKIP, left, btnY + 26, halfW, 20, Ui.tr("packs.update.skip")));
        buttons.add(new ButtonWidget(ID_LATER, left + halfW + BUTTON_GAP, btnY + 26, halfW, 20, Ui.tr("packs.update.later")));
        versions = Ui.tr("packs.update.versions", update.currentVersion, update.latestVersion);
        detail.clear();
        detail.addAll(textRenderer.split(Ui.tr("packs.update.detail"), Math.max(200, Math.min(300, width - 48))));
        int top = height / 2 - 58;
        int textW = 0;
        for (String line : detail) textW = Math.max(textW, Ui.width(line));
        panelW = Math.max(rowW, textW) + 24;
        panelX = (width - panelW) / 2;
        panelY = top - 10;
        panelH = btnY + 46 + 10 - panelY;
    }

    @Override
    protected void buttonClicked(ButtonWidget button) {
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
    protected void keyPressed(char chr, int key) {
        if (key == Keyboard.KEY_ESCAPE) {
            close();
            return;
        }
        super.keyPressed(chr, key);
    }

    private void close() {
        minecraft.openScreen(parent);
    }

    @Override
    public void render(int mouseX, int mouseY, float tickDelta) {
        renderBackground();
        Ui.scrim(width, height);
        Ui.modal(panelX, panelY, panelW, panelH);
        int cx = width / 2;
        int top = height / 2 - 58;

        Ui.modalTitle(Ui.tr("packs.update.title"), panelX, panelY);
        drawCenteredString(textRenderer, Ui.tr("packs.update.headline"), cx, top + 16, Ui.WHITE);
        drawCenteredString(textRenderer, versions, cx, top + 30, Ui.GREEN);
        int y = top + 46;
        for (int i = 0; i < detail.size(); i++) {
            drawCenteredString(textRenderer, detail.get(i), cx, y, Ui.GREY);
            y += 11;
        }
        Ui.resetColor();
        super.render(mouseX, mouseY, tickDelta);
    }
}
