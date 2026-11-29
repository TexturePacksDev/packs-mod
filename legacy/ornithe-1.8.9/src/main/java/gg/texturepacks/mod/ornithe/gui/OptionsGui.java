package gg.texturepacks.mod.ornithe.gui;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import org.lwjgl.input.Keyboard;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Options-style screen base (Filters, Settings, Recolor) on Ornithe 1.8.9. */
public abstract class OptionsGui extends Screen {
    protected final Screen parent;
    protected final String title;
    private final Map<ButtonWidget, String> tooltips = new IdentityHashMap<ButtonWidget, String>();
    private ButtonWidget hoverButton;
    private long hoverSince;

    protected OptionsGui(Screen parent, String title) {
        this.parent = parent;
        this.title = title;
    }

    protected void tooltip(ButtonWidget b, String text) {
        tooltips.put(b, text);
    }

    protected int col(int i) {
        return width / 2 - 155 + (i % 2) * 160;
    }

    @Override
    public void render(int mouseX, int mouseY, float partialTicks) {
        renderBackground();
        drawCenteredString(textRenderer, title, width / 2, 15, 0xFFFFFF);
        drawContent(mouseX, mouseY);
        super.render(mouseX, mouseY, partialTicks);
        ButtonWidget over = null;
        for (ButtonWidget b : buttons) {
            if (b.visible && mouseX >= b.x && mouseY >= b.y && mouseX < b.x + b.getWidth() && mouseY < b.y + Ui.buttonHeight(b)) {
                over = b;
            }
        }
        if (over != hoverButton) {
            hoverButton = over;
            hoverSince = System.currentTimeMillis();
        }
        if (over != null && System.currentTimeMillis() - hoverSince > 500 && tooltips.containsKey(over)) {
            List<String> lines = textRenderer.split(tooltips.get(over), 200);
            renderTooltip(lines, mouseX, mouseY);
        }
    }

    protected void drawContent(int mouseX, int mouseY) {
    }

    @Override
    protected void keyPressed(char typedChar, int keyCode) {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            close();
            return;
        }
        super.keyPressed(typedChar, keyCode);
    }

    protected void close() {
        minecraft.openScreen(parent);
    }

    protected static String onOff(String label, boolean on) {
        return label + ": " + Ui.tr(on ? "options.on" : "options.off");
    }
}
