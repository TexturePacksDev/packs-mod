package gg.texturepacks.mod.legacy.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

import java.util.ArrayList;
import java.util.List;

/** "What Packs sends" as a popup: the full list (SPEC section 2, Privacy), Privacy policy and Done. */
public final class SendsScreen extends OptionsGui {
    private static final String[] KEYS = {"packs.sends.account", "packs.sends.install", "packs.sends.game", "packs.sends.browse",
            "packs.sends.downloads", "packs.sends.presence", "packs.sends.players"};
    private final List<String> lines = new ArrayList<String>();
    private final List<Integer> colors = new ArrayList<Integer>();
    /** Lines that fit the panel (the rest is cut when the window is very short). */
    private int shown;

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
            for (Object o : fontRendererObj.listFormattedStringToWidth(Ui.tr(k), w - 8)) {
                lines.add((first ? "- " : "  ") + (String) o);
                colors.add(Ui.BODY);
                first = false;
            }
        }
        lines.add("");
        colors.add(Ui.WHITE);
        for (Object o : fontRendererObj.listFormattedStringToWidth(Ui.tr("packs.sends.never"), w)) {
            lines.add((String) o);
            colors.add(Ui.GREY);
        }
        int maxLines = Math.max(1, (maxPanelHeight() - TITLE_H - PAD - 8 - 20) / 11);
        shown = Math.min(lines.size(), maxLines);
        panel(w + 2 * PAD, shown * 11 + 8 + 20);
        int y = contentTop() + shown * 11 + 8;
        int half = (contentWidth() - 8) / 2;
        buttonList.add(new GuiButton(1, contentLeft(), y, half, 20, Ui.tr("packs.sends.privacy")));
        buttonList.add(new GuiButton(0, contentLeft() + contentWidth() - half, y, half, 20, Ui.tr("gui.done")));
    }

    @Override
    protected void drawContent(int mouseX, int mouseY) {
        int x = contentLeft();
        int y = contentTop();
        for (int i = 0; i < shown; i++) {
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
