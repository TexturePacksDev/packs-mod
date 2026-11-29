package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.social.Sharing;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

/**
 * Packs settings as a vanilla 1.8.9 options screen (two columns of 150 px buttons, ON/OFF labels,
 * a tooltip on every option): Icons on Players, Look-at Card, Share My Pack, and Done.
 */
public final class SettingsScreen extends OptionsGui {
    private static final int ID_DONE = 0;
    private static final int ID_ICONS = 1;
    private static final int ID_CARD = 2;
    private static final int ID_SHARE = 4;

    public SettingsScreen(GuiScreen parent) {
        super(parent, Ui.tr("packs.settings.title"));
    }

    @Override
    public void initGui() {
        buttonList.clear();
        PacksCore core = LegacyClient.coreOrNull();
        if (core == null) {
            LegacyClient.whenReady(new Runnable() {
                @Override
                public void run() {
                    if (mc.currentScreen == SettingsScreen.this) initGui();
                }
            });
            buttonList.add(new GuiButton(ID_DONE, width / 2 - 100, height / 6 + 168, 200, 20, Ui.tr("gui.done")));
            return;
        }
        Settings s = core.settings();
        int y = height / 6 - 12;
        add(ID_ICONS, 0, y, onOff(Ui.tr("packs.settings.show_icons"), s.showIconsOnOthers), "packs.settings.show_icons.tooltip");
        add(ID_CARD, 1, y, onOff(Ui.tr("packs.settings.look_card"), s.lookAtCard), "packs.settings.look_card.tooltip");
        y += 24;
        add(ID_SHARE, 0, y, onOff(Ui.tr("packs.settings.share_pack"), s.sharePack), "packs.settings.share_pack.tooltip");
        buttonList.add(new GuiButton(ID_DONE, width / 2 - 100, height / 6 + 168, 200, 20, Ui.tr("gui.done")));
    }

    private void add(int id, int column, int y, String label, String tooltipKey) {
        GuiButton b = new GuiButton(id, col(column), y, 150, 20, label);
        tooltip(b, Ui.tr(tooltipKey));
        buttonList.add(b);
    }

    @Override
    protected void actionPerformed(GuiButton b) {
        if (b.id == ID_DONE) {
            close();
            return;
        }
        final PacksCore core = LegacyClient.coreOrNull();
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
        initGui();
    }
}
