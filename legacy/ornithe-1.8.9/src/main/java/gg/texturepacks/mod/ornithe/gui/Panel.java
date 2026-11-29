package gg.texturepacks.mod.ornithe.gui;

import net.minecraft.client.gui.widget.ButtonWidget;

/** One tab of {@link PacksScreen} (Discover or Account). */
public abstract class Panel {
    protected PacksScreen screen;
    protected int width;
    protected int height;

    void attach(PacksScreen screen) {
        this.screen = screen;
    }

    public int headerHeight() {
        return 32;
    }

    public int footerHeight() {
        return 32;
    }

    public abstract void init(int width, int height);

    public abstract void drawList(int mouseX, int mouseY, float partialTicks);

    public void drawListOverlay(int mouseX, int mouseY) {
    }

    public void drawHeader(int mouseX, int mouseY) {
    }

    public float scroll() {
        return 0;
    }

    public void action(ButtonWidget button) {
    }

    public void listClicked(int mouseX, int mouseY, int button) {
    }

    public void mouseDragged(int mouseX, int mouseY) {
    }

    public void mouseReleased() {
    }

    public boolean key(char c, int code) {
        return false;
    }

    public void wheel(int direction, int mouseX, int mouseY) {
    }

    public void tick() {
    }

    public boolean back() {
        return false;
    }

    public void removed() {
    }

    public void mouseClickedAnywhere(int mouseX, int mouseY, int button) {
    }

    protected ButtonWidget add(ButtonWidget b) {
        screen.addButton(b);
        return b;
    }

    protected ButtonWidget addList(ButtonWidget b) {
        screen.addListButton(b);
        return b;
    }
}
