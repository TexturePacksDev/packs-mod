package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.gui.discover.DiscoverPanel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiScreenResourcePacks;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.input.Keyboard;

import java.io.IOException;

/**
 * The Packs screen on 1.8.9: a header with the Packs icon and title and the text tabs Discover and
 * Account (the shown one white with a yellow underline, nothing else next to the labels), the
 * tab's content in a centred column, and a footer of
 * equal vanilla buttons: Open pack folder, Resource Packs, Done. The last tab is remembered for
 * the game session; Esc goes back one level inside the tab, then closes.
 */
public final class PacksScreen extends PacksGui {
    public static final int TAB_DISCOVER = 0;
    public static final int TAB_ACCOUNT = 1;
    /** Height of the header row (icon, title, tabs). */
    public static final int HEADER_H = 36;
    /** The header's controls sit on this row (20 px buttons). */
    public static final int HEADER_ROW_Y = 8;
    private static final String[] TAB_KEYS = {"packs.tab.discover", "packs.tab.account"};
    private static final int TAB_COUNT = TAB_KEYS.length;
    private static final int ID_TAB = 9000;
    private static final int ID_DONE = 9010;
    private static final int ID_FOLDER = 9011;
    private static final int ID_RESOURCE_PACKS = 9012;
    private static final float TITLE_SCALE = 1.5f;

    private static int lastTab = TAB_DISCOVER;

    private final Panel[] panels = new Panel[TAB_COUNT];
    private int tab;
    private final TabButton[] tabButtons = new TabButton[TAB_COUNT];
    private String title = "";
    private int contentLeft;
    private int contentW;
    private int tabsRight;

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

    /** Width of the centred content column for a screen this wide. */
    public static int columnWidth(int width) {
        return Math.max(0, Math.min(820, width - 2 * Math.max(26, width / 14)));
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

    /** Left edge of the content column (header, sections and footer align to it). */
    public int contentLeft() {
        return contentLeft;
    }

    public int contentWidth() {
        return contentW;
    }

    /** Where the header row is free after the tabs (a panel's header controls may start here). */
    public int tabsRight() {
        return tabsRight;
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        buttonList.clear();
        listButtons.clear();
        contentW = columnWidth(width);
        contentLeft = (width - contentW) / 2;
        title = Ui.tr("packs.title.button");
        int x = contentLeft + 20 + (int) Math.ceil(Ui.width(title) * TITLE_SCALE) + 14;
        for (int i = 0; i < TAB_COUNT; i++) {
            TabButton b = new TabButton(ID_TAB + i, x - TabButton.PAD, HEADER_ROW_Y, Ui.tr(TAB_KEYS[i]));
            b.enabled = i != tab;
            tabButtons[i] = b;
            buttonList.add(b);
            x += b.width + 6;
        }
        tabsRight = x + 6;
        Panel p = panel();
        p.width = width;
        p.height = height;
        int footer = p.footerHeight();
        int bw = Math.min(150, (contentW - 16) / 3);
        int bx = width / 2 - (3 * bw + 16) / 2;
        int by = height - footer + (footer - 20) / 2;
        buttonList.add(new GuiButton(ID_FOLDER, bx, by, bw, 20, Ui.tr("packs.library.folder_button")));
        GuiButton packs = new GuiButton(ID_RESOURCE_PACKS, bx + bw + 8, by, bw, 20, Ui.tr("options.resourcepack"));
        tooltip(packs, Ui.tr("packs.library.order.tooltip"));
        buttonList.add(packs);
        buttonList.add(new GuiButton(ID_DONE, bx + 2 * (bw + 8), by, bw, 20, Ui.tr("gui.done")));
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
        Ui.image(Ui.PACKS_ICON, contentLeft, HEADER_ROW_Y + 2, 16, 16, 16, 16, 1f);
        GlStateManager.pushMatrix();
        GlStateManager.translate(contentLeft + 20, HEADER_ROW_Y + 4, 0);
        GlStateManager.scale(TITLE_SCALE, TITLE_SCALE, 1f);
        Ui.text(title, 0, 0, Ui.WHITE);
        GlStateManager.popMatrix();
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
        if (button.id == ID_FOLDER) {
            PacksCore core = LegacyClient.coreOrNull();
            if (core != null) Ui.openFolder(core.game().resourcePacksDir());
            return;
        }
        if (button.id == ID_RESOURCE_PACKS) {
            mc.displayGuiScreen(new GuiScreenResourcePacks(this));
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
        Keyboard.enableRepeatEvents(false);
        super.onGuiClosed();
        for (Panel p : panels) {
            if (p != null) p.removed();
        }
    }

    /**
     * A header tab as text: gray, white when hovered, white with a 1 px yellow underline when shown
     * (the shown tab is disabled, so it cannot be pressed again). A vanilla button underneath for
     * clicks and the smoke walk.
     */
    static final class TabButton extends GuiButton {
        static final int PAD = 3;
        private final int labelW;

        TabButton(int id, int x, int y, String label) {
            super(id, x, y, Ui.width(label) + 2 * PAD, 20, label);
            labelW = Ui.width(label);
        }

        @Override
        public void drawButton(Minecraft mc, int mouseX, int mouseY) {
            if (!visible) return;
            hovered = mouseX >= xPosition && mouseY >= yPosition && mouseX < xPosition + width && mouseY < yPosition + height;
            boolean selected = !enabled;
            int tx = xPosition + PAD;
            int ty = yPosition + 6;
            mc.fontRendererObj.drawStringWithShadow(displayString, tx, ty, selected || hovered ? Ui.WHITE : Ui.GREY);
            if (selected) Gui.drawRect(tx, ty + 10, tx + labelW, ty + 11, Ui.UNDERLINE);
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }
}
