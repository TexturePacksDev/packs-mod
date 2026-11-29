package gg.texturepacks.mod.legacy.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;

import java.io.IOException;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * A 1.8.9 options-style screen (Filters, Settings, What Packs sends): the vanilla default
 * background (dirt on the title screen, the dimmed world in game), the title at the top, buttons
 * in the vanilla two-column grid, tooltips after a short hover. Esc goes back.
 */
public abstract class OptionsGui extends GuiScreen {
    protected final GuiScreen parent;
    protected final String title;
    private final Map<GuiButton, String> tooltips = new IdentityHashMap<GuiButton, String>();
    private GuiButton hoverButton;
    private long hoverSince;

    protected OptionsGui(GuiScreen parent, String title) {
        this.parent = parent;
        this.title = title;
    }

    protected void tooltip(GuiButton b, String text) {
        tooltips.put(b, text);
    }

    /** Left x of the vanilla two-column grid (150 wide buttons, 10 apart). */
    protected int col(int i) {
        return width / 2 - 155 + (i % 2) * 160;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawCenteredString(fontRendererObj, title, width / 2, 15, 0xFFFFFF);
        drawContent(mouseX, mouseY);
        super.drawScreen(mouseX, mouseY, partialTicks);
        GuiButton over = null;
        for (GuiButton b : buttonList) {
            if (b.visible && mouseX >= b.xPosition && mouseY >= b.yPosition && mouseX < b.xPosition + b.width && mouseY < b.yPosition + b.height) over = b;
        }
        if (over != hoverButton) {
            hoverButton = over;
            hoverSince = System.currentTimeMillis();
        }
        if (over != null && System.currentTimeMillis() - hoverSince > 500 && tooltips.containsKey(over)) {
            List<String> lines = fontRendererObj.listFormattedStringToWidth(tooltips.get(over), 200);
            drawHoveringText(lines, mouseX, mouseY);
        }
    }

    protected void drawContent(int mouseX, int mouseY) {
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            close();
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    protected void close() {
        mc.displayGuiScreen(parent);
    }

    protected static String onOff(String label, boolean on) {
        return label + ": " + Ui.tr(on ? "options.on" : "options.off");
    }
}
