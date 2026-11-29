package gg.texturepacks.mod.legacy.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

import java.util.ArrayList;
import java.util.List;

/** "What Packs sends": the full list (SPEC section 2, Privacy), Privacy policy and Done. */
public final class SendsScreen extends OptionsGui {
    private static final String[] KEYS = {"packs.sends.account", "packs.sends.install", "packs.sends.game", "packs.sends.browse",
            "packs.sends.downloads", "packs.sends.presence", "packs.sends.players"};
    private final List<String> lines = new ArrayList<String>();
    private final List<Integer> colors = new ArrayList<Integer>();

    public SendsScreen(GuiScreen parent) {
        super(parent, Ui.tr("packs.sends.title"));
    }

    @Override
    public void initGui() {
        buttonList.clear();
        lines.clear();
        colors.clear();
        int w = Math.min(320, width - 40);
        for (String k : KEYS) {
            boolean first = true;
            for (String l : fontRendererObj.listFormattedStringToWidth(Ui.tr(k), w - 8)) {
                lines.add((first ? "- " : "  ") + l);
                colors.add(Ui.WHITE);
                first = false;
            }
        }
        lines.add("");
        colors.add(Ui.WHITE);
        for (String l : fontRendererObj.listFormattedStringToWidth(Ui.tr("packs.sends.never"), w)) {
            lines.add(l);
            colors.add(Ui.GREY);
        }
        buttonList.add(new GuiButton(1, width / 2 - 155, height - 28, 150, 20, Ui.tr("packs.sends.privacy")));
        buttonList.add(new GuiButton(0, width / 2 + 5, height - 28, 150, 20, Ui.tr("gui.done")));
    }

    @Override
    protected void drawContent(int mouseX, int mouseY) {
        int w = Math.min(320, width - 40);
        int x = width / 2 - w / 2;
        int y = 36;
        for (int i = 0; i < lines.size() && y < height - 40; i++) {
            Ui.text(lines.get(i), x, y, colors.get(i));
            y += 11;
        }
    }

    @Override
    protected void actionPerformed(GuiButton b) {
        if (b.id == 1) Links.confirm(this, Ui.privacyLink());
        else close();
    }
}
