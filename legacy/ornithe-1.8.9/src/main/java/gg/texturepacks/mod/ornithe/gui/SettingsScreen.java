package gg.texturepacks.mod.ornithe.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.social.Sharing;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;

/** Packs settings popup: ON/OFF rows for Icons on Players, Look-at Card and Share My Pack, then Done. */
public final class SettingsScreen extends OptionsGui {
    private static final int ID_DONE = 0;
    private static final int ID_ICONS = 1;
    private static final int ID_CARD = 2;
    private static final int ID_SHARE = 4;
    private static final int MAX_ROWS = 3;

    private final String[] rowLabels = new String[MAX_ROWS];
    private final int[] rowY = new int[MAX_ROWS];
    private int rows;

    public SettingsScreen(Screen parent) {
        super(parent, Ui.tr("packs.settings.title"));
    }

    @Override
    public void init() {
        buttons.clear();
        rows = 0;
        int doneY = Math.min(height / 6 + 168, height - 28);
        PacksCore core = OrnitheClient.coreOrNull();
        if (core == null) {
            OrnitheClient.whenReady(new Runnable() {
                @Override
                public void run() {
                    if (minecraft.screen == SettingsScreen.this) init();
                }
            });
            buttons.add(new ButtonWidget(ID_DONE, width / 2 - 100, doneY, 200, 20, Ui.tr("gui.done")));
            return;
        }
        Settings s = core.settings();
        int y = Math.max(36, height / 6 - 12);
        y = row(ID_ICONS, y, "packs.settings.show_icons", s.showIconsOnOthers);
        y = row(ID_CARD, y, "packs.settings.look_card", s.lookAtCard);
        row(ID_SHARE, y, "packs.settings.share_pack", s.sharePack);
        buttons.add(new ButtonWidget(ID_DONE, width / 2 - 100, doneY, 200, 20, Ui.tr("gui.done")));
    }

    private int row(int id, int y, String key, boolean on) {
        int x = width / 2 - COLUMN_W / 2;
        ToggleButton b = new ToggleButton(id, x + COLUMN_W - ToggleButton.W, y, on);
        if (id == ID_SHARE) b.active = !Sharing.busy();
        tooltip(b, Ui.tr(key + ".tooltip"));
        buttons.add(b);
        rowLabels[rows] = Ui.trim(Ui.tr(key), COLUMN_W - ToggleButton.W - 8);
        rowY[rows] = y + 6;
        rows++;
        return y + 24;
    }

    @Override
    protected void drawContent(int mouseX, int mouseY) {
        int x = width / 2 - COLUMN_W / 2;
        for (int i = 0; i < rows; i++) Ui.text(rowLabels[i], x, rowY[i], Ui.WHITE);
    }

    @Override
    protected void buttonClicked(ButtonWidget b) {
        if (b.id == ID_DONE) {
            close();
            return;
        }
        final PacksCore core = OrnitheClient.coreOrNull();
        if (core == null) return;
        final Settings s = core.settings();
        if (b.id == ID_SHARE) {
            Sharing.set(!s.sharePack);
        } else {
            final int id = b.id;
            core.editSettings(new PacksCore.SettingsEditor() {
                @Override
                public void edit(Settings st) {
                    if (id == ID_ICONS) st.showIconsOnOthers = !st.showIconsOnOthers;
                    else if (id == ID_CARD) st.lookAtCard = !st.lookAtCard;
                }
            });
        }
        init();
    }
}
