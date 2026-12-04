package gg.texturepacks.mod.legacy.gui;

import net.minecraft.client.gui.GuiButton;

/**
 * One tab of {@link PacksScreen} (Discover, Library, Players, Account). The screen owns the header
 * row (icon, title, tabs), the footer buttons and the framing; a panel owns its header controls,
 * its list area and its row buttons.
 */
public abstract class Panel {
    protected PacksScreen screen;
    protected int width;
    protected int height;

    void attach(PacksScreen screen) {
        this.screen = screen;
    }

    /** Header height: the header row plus this panel's own controls row, if any. */
    public int headerHeight() {
        return PacksScreen.HEADER_H;
    }

    public int footerHeight() {
        return 32;
    }

    /** Adds this panel's fixed buttons (header and footer) to the screen. Called on every init. */
    public abstract void init(int width, int height);

    public abstract void drawList(int mouseX, int mouseY, float partialTicks);

    public void drawListOverlay(int mouseX, int mouseY) {
    }

    public void drawHeader(int mouseX, int mouseY) {
    }

    public float scroll() {
        return 0;
    }

    public void action(GuiButton button) {
    }

    public void listClicked(int mouseX, int mouseY, int button) {
    }

    public void mouseDragged(int mouseX, int mouseY) {
    }

    public void mouseReleased() {
    }

    /** @return true when the key was used */
    public boolean key(char c, int code) {
        return false;
    }

    public void wheel(int direction, int mouseX, int mouseY) {
    }

    public void tick() {
    }

    /** Esc inside the panel: true when it went back a level (clear search, results to home). */
    public boolean back() {
        return false;
    }

    public void removed() {
    }

    public void mouseClickedAnywhere(int mouseX, int mouseY, int button) {
    }

    protected GuiButton add(GuiButton b) {
        screen.addButton(b);
        return b;
    }

    protected GuiButton addList(GuiButton b) {
        screen.addListButton(b);
        return b;
    }
}
