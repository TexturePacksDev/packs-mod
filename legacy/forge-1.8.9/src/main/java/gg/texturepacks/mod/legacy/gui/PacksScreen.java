package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.legacy.gui.discover.DiscoverPanel;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import org.lwjgl.input.Keyboard;

import java.io.IOException;

/**
 * The Packs screen on 1.8.9: a row of vanilla buttons at the top for Discover and Account (the
 * selected one is disabled, like the category buttons of the vanilla Statistics screen), the tab's
 * content in a vanilla list frame, and Done in the footer. The last tab is remembered for the game
 * session; Esc goes back one level inside the tab, then closes.
 */
public final class PacksScreen extends PacksGui {
    public static final int TAB_DISCOVER = 0;
    public static final int TAB_ACCOUNT = 1;
    private static final String[] TAB_KEYS = {"packs.tab.discover", "packs.tab.account"};
    private static final int TAB_COUNT = TAB_KEYS.length;
    private static final int ID_TAB = 9000;
    private static final int ID_DONE = 9010;

    private static int lastTab = TAB_DISCOVER;

    private final Panel[] panels = new Panel[TAB_COUNT];
    private int tab;
    private final GuiButton[] tabButtons = new GuiButton[TAB_COUNT];

    public PacksScreen(GuiScreen parent) {
        this(parent, lastTab);
    }

    public PacksScreen(GuiScreen parent, int tab) {
        super(parent);
        this.tab = clampTab(tab);
        ensureCore();
    }

    private static int clampTab(int t) {
        return t >= 0 && t < TAB_COUNT ? t : TAB_DISCOVER;
    }

    public static void rememberTab(int tab) {
        lastTab = clampTab(tab);
    }

    private Panel panel() {
        if (panels[tab] == null) {
            Panel p = tab == TAB_ACCOUNT ? new AccountPanel() : new DiscoverPanel();
            p.attach(this);
            panels[tab] = p;
        }
        return panels[tab];
    }

    public int tab() {
        return tab;
    }

    /** The shown tab's panel (smoke walk). */
    public Panel currentPanel() {
        return panel();
    }

    public void selectTab(int next) {
        next = clampTab(next);
        if (next == tab) return;
        panel().removed();
        tab = next;
        lastTab = next;
        initGui();
    }

    void addButton(GuiButton b) {
        buttonList.add(b);
    }

    void addListButton(GuiButton b) {
        listButtons.add(b);
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        buttonList.clear();
        listButtons.clear();
        int tw = Math.min(100, (width - 16 - (TAB_COUNT - 1) * 4) / TAB_COUNT);
        int x0 = width / 2 - (tw * TAB_COUNT + (TAB_COUNT - 1) * 4) / 2;
        for (int i = 0; i < TAB_COUNT; i++) {
            tabButtons[i] = new GuiButton(ID_TAB + i, x0 + i * (tw + 4), 6, tw, 20, I18n.format(TAB_KEYS[i]));
            tabButtons[i].enabled = i != tab;
            buttonList.add(tabButtons[i]);
        }
        Panel p = panel();
        p.width = width;
        p.height = height;
        int footer = p.footerHeight();
        buttonList.add(new GuiButton(ID_DONE, width / 2 - 100, height - footer + (footer - 20) / 2 + (footer > 32 ? 12 : 0), 200, 20, I18n.format("gui.done")));
        p.init(width, height);
    }

    @Override
    protected int listTop() {
        return panel().headerHeight();
    }

    @Override
    protected int listBottom() {
        return height - panel().footerHeight();
    }

    @Override
    protected float listScroll() {
        return panel().scroll();
    }

    public int top() {
        return listTop();
    }

    public int bottom() {
        return listBottom();
    }

    @Override
    protected void drawList(int mouseX, int mouseY, float partialTicks) {
        panel().drawList(mouseX, mouseY, partialTicks);
    }

    @Override
    protected void drawListOverlay(int mouseX, int mouseY, float partialTicks) {
        panel().drawListOverlay(mouseX, mouseY);
    }

    @Override
    protected void drawFrameContent(int mouseX, int mouseY, float partialTicks) {
        panel().drawHeader(mouseX, mouseY);
    }

    /** For panels: a tooltip drawn last. */
    public void tip(String text, int x, int y) {
        showTooltip(text, x, y);
    }

    public void tip(java.util.List<String> lines, int x, int y) {
        showTooltip(lines, x, y);
    }

    public void setTooltip(GuiButton b, String text) {
        tooltip(b, text);
    }

    @Override
    protected void actionPerformed(GuiButton button) throws IOException {
        if (button.id >= ID_TAB && button.id < ID_TAB + TAB_COUNT) {
            selectTab(button.id - ID_TAB);
            return;
        }
        if (button.id == ID_DONE) {
            mc.displayGuiScreen(parent);
            return;
        }
        panel().action(button);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        panel().mouseClickedAnywhere(mouseX, mouseY, mouseButton);
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void listClicked(int mouseX, int mouseY, int button) {
        panel().listClicked(mouseX, mouseY, button);
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
        panel().mouseDragged(mouseX, mouseY);
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        super.mouseReleased(mouseX, mouseY, state);
        panel().mouseReleased();
    }

    @Override
    protected void mouseWheel(int direction, int mouseX, int mouseY) {
        panel().wheel(direction, mouseX, mouseY);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        // Ctrl+Tab / Ctrl+Shift+Tab switch tabs.
        if (keyCode == Keyboard.KEY_TAB && isCtrlKeyDown()) {
            selectTab((tab + 1) % TAB_COUNT);
            return;
        }
        if (keyCode == Keyboard.KEY_ESCAPE) {
            if (!panel().back()) mc.displayGuiScreen(parent);
            return;
        }
        if (panel().key(typedChar, keyCode)) return;
        super.keyTyped(typedChar, keyCode);
    }

    @Override
    public void updateScreen() {
        panel().tick();
    }

    @Override
    public void onGuiClosed() {
        super.onGuiClosed();
        for (Panel p : panels) {
            if (p != null) p.removed();
        }
    }
}
