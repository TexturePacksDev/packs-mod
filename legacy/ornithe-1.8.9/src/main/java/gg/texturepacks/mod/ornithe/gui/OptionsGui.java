package gg.texturepacks.mod.ornithe.gui;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import org.lwjgl.input.Keyboard;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Popup-style screen base (Filters, Settings, Recolor) on Ornithe 1.8.9: the vanilla background dimmed by a scrim,
 * then a flat dark panel with a 1 px gray border around the title (1.5x white at the panel's x + 10, y + 10)
 * and the buttons.
 */
public abstract class OptionsGui extends Screen {
    protected static final int COLUMN_W = 310;
    private static final int PANEL_TOP = 6;
    private static final int PANEL_PAD = 10;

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

    /** Lowest y the panel must cover besides the buttons (drawn content below the last button). */
    protected int contentBottom() {
        return 0;
    }

    @Override
    public void render(int mouseX, int mouseY, float partialTicks) {
        renderBackground();
        Ui.scrim(width, height);
        int left = width / 2 - COLUMN_W / 2;
        int right = width / 2 + COLUMN_W / 2;
        int bottom = Math.max(contentBottom(), PANEL_TOP + 30);
        for (int i = 0; i < buttons.size(); i++) {
            ButtonWidget b = buttons.get(i);
            if (!b.visible) continue;
            left = Math.min(left, b.x);
            right = Math.max(right, b.x + b.getWidth());
            bottom = Math.max(bottom, b.y + Ui.buttonHeight(b));
        }
        left -= PANEL_PAD;
        right += PANEL_PAD;
        Ui.modal(left, PANEL_TOP, right - left, Math.min(height - PANEL_TOP, bottom + PANEL_PAD) - PANEL_TOP);
        Ui.modalTitle(title, left, PANEL_TOP);
        drawContent(mouseX, mouseY);
        Ui.resetColor();
        super.render(mouseX, mouseY, partialTicks);
        ButtonWidget over = null;
        for (int i = 0; i < buttons.size(); i++) {
            ButtonWidget b = buttons.get(i);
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
}
