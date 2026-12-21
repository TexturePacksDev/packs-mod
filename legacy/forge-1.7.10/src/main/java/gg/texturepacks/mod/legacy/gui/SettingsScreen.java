package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.social.Sharing;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

/**
 * Packs settings as a popup: toggle rows (the label, then a vanilla ON or OFF button with a
 * tooltip) for Icons on Players, Look-at Card and Share My Pack, and Done.
 */
public final class SettingsScreen extends OptionsGui {
    private static final int ID_DONE = 0;
    private static final int ID_ICONS = 1;
    private static final int ID_CARD = 2;
    private static final int ID_SHARE = 4;
    private static final int WIDTH = 280;
    private static final int[] IDS = {ID_ICONS, ID_CARD, ID_SHARE};
    private static final String[] KEYS = {"packs.settings.show_icons", "packs.settings.look_card", "packs.settings.share_pack"};

    private final String[] labels = new String[KEYS.length];
    private final int[] rowY = new int[KEYS.length];
    private int rows;

    public SettingsScreen(GuiScreen parent) {
        super(parent, Ui.tr("packs.settings.title"));
    }

    @Override
    public void initGui() {
        buttonList.clear();
        PacksCore core = LegacyClient.coreOrNull();
        rows = core == null ? 0 : KEYS.length;
        panel(WIDTH, rows * 24 + 8 + 20);
        int y = contentTop();
        if (core == null) {
            LegacyClient.whenReady(new Runnable() {
                @Override
                public void run() {
                    if (mc.currentScreen == SettingsScreen.this) initGui();
                }
            });
        } else {
            Settings s = core.settings();
            boolean[] on = {s.showIconsOnOthers, s.lookAtCard, s.sharePack};
            for (int i = 0; i < rows; i++) {
                labels[i] = Ui.trim(Ui.tr(KEYS[i]), contentWidth() - TOGGLE_W - 8);
                rowY[i] = y;
                GuiButton b = toggleButton(IDS[i], y, on[i]);
                tooltip(b, Ui.tr(KEYS[i] + ".tooltip"));
                buttonList.add(b);
                y += 24;
            }
        }
        y += 8;
        buttonList.add(new GuiButton(ID_DONE, width / 2 - 75, y, 150, 20, Ui.tr("gui.done")));
    }

    @Override
    protected void drawContent(int mouseX, int mouseY) {
        for (int i = 0; i < rows; i++) rowLabel(labels[i], rowY[i]);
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
