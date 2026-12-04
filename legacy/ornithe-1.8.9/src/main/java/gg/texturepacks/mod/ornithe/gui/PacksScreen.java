package gg.texturepacks.mod.ornithe.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.apply.OrnitheApplier;
import gg.texturepacks.mod.ornithe.gui.discover.DiscoverPanel;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.resourcepacks.ResourcePacksScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.resource.language.I18n;
import org.lwjgl.input.Keyboard;

import java.io.File;
import java.util.List;

/**
 * Top-level Packs screen on Ornithe 1.8.9. Header: Packs icon and title, then the Discover and Account text tabs
 * (the panel adds its own controls on the right). Footer: Open Pack Folder, Resource Packs and Done.
 */
public final class PacksScreen extends PacksGui {
    public static final int TAB_DISCOVER = 0;
    public static final int TAB_ACCOUNT = 1;
    private static final String[] TAB_KEYS = {"packs.tab.discover", "packs.tab.account"};
    private static final int TAB_COUNT = TAB_KEYS.length;
    private static final int ID_TAB = 9000;
    private static final int ID_DONE = 9010;
    private static final int ID_FOLDER = 9011;
    private static final int ID_RESOURCE_PACKS = 9012;
    private static final int TAB_GAP = 6;
    private static final int TITLE_Y = 14;

    private static int lastTab = TAB_DISCOVER;

    private final Panel[] panels = new Panel[TAB_COUNT];
    private int tab;
    private final LinkButton[] tabButtons = new LinkButton[TAB_COUNT];
    private ButtonWidget resourcePacks;
    private String title = "";
    private int titleX;
    private int tabsRight;
    private int activeGeneration = Integer.MIN_VALUE;
    private int activeLibrary = Integer.MIN_VALUE;

    public PacksScreen(Screen parent) {
        this(parent, lastTab);
    }

    public PacksScreen(Screen parent, int tab) {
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

    public Panel currentPanel() {
        return panel();
    }

    public void selectTab(int next) {
        next = clampTab(next);
        if (next == tab) return;
        panel().removed();
        tab = next;
        lastTab = next;
        init();
    }

    void addButton(ButtonWidget b) {
        buttons.add(b);
    }

    void addListButton(ButtonWidget b) {
        listButtons.add(b);
    }

    /** Right edge of the title and tabs: panels place their header controls after it. */
    public int tabsRight() {
        return tabsRight;
    }

    @Override
    public void init() {
        Keyboard.enableRepeatEvents(true);
        buttons.clear();
        listButtons.clear();
        int contentW = Ui.contentWidth(width);
        int left = Ui.contentLeft(width);
        title = Ui.tr("packs.title");
        titleX = left + 20;
        int x = titleX + Ui.width(title) * 3 / 2 + 14;
        for (int i = 0; i < TAB_COUNT; i++) {
            LinkButton b = new LinkButton(ID_TAB + i, x, 10, I18n.translate(TAB_KEYS[i]));
            b.selected = i == tab;
            tabButtons[i] = b;
            buttons.add(b);
            x += b.getWidth() + TAB_GAP;
        }
        LinkButton account = tabButtons[TAB_ACCOUNT];
        tabsRight = account.x + account.getWidth();

        int fw = Math.min(150, (contentW - 16) / 3);
        int fx = (width - (fw * 3 + 16)) / 2;
        int fy = height - Ui.FOOTER_H + (Ui.FOOTER_H - 20) / 2 + 1;
        buttons.add(new ButtonWidget(ID_FOLDER, fx, fy, fw, 20, Ui.trim(Ui.tr("packs.library.folder_button"), fw - 8)));
        resourcePacks = new ButtonWidget(ID_RESOURCE_PACKS, fx + fw + 8, fy, fw, 20, Ui.trim(resourcePacksLabel(), fw - 8));
        buttons.add(resourcePacks);
        buttons.add(new ButtonWidget(ID_DONE, fx + 2 * (fw + 8), fy, fw, 20, Ui.trim(I18n.translate("gui.done"), fw - 8)));
        activeGeneration = Integer.MIN_VALUE;
        refreshActive();

        Panel p = panel();
        p.width = width;
        p.height = height;
        p.init(width, height);
    }

    private static String resourcePacksLabel() {
        String s = I18n.translate("options.resourcepack");
        return s.endsWith("...") ? s.substring(0, s.length() - 3) : s;
    }

    /** Resource Packs tooltip: the pack on top of the stack, refreshed when the stack or the library changes. */
    private void refreshActive() {
        if (resourcePacks == null) return;
        PacksCore core = OrnitheClient.coreOrNull();
        int gen = OrnitheApplier.get().generation();
        int lib = core == null ? -1 : core.library().version();
        if (gen == activeGeneration && lib == activeLibrary) return;
        activeGeneration = gen;
        activeLibrary = lib;
        String name = null;
        List<String> stack = OrnitheApplier.liveStack();
        for (int i = stack.size() - 1; i >= 0 && name == null; i--) {
            String file = PackStack.fileName(stack.get(i));
            if (file == null) continue;
            Library.Entry e = core == null ? null : core.library().byFile(file);
            name = e != null && e.title != null && !e.title.isEmpty() ? e.title
                    : file.endsWith(".zip") ? file.substring(0, file.length() - 4) : file;
        }
        tooltip(resourcePacks, name == null ? Ui.trOr("packs.footer.no_active", "No pack active")
                : Ui.trOr("packs.footer.active", "Active: %s").replace("%s", name));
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
        Ui.image(Ui.PACKS_ICON, titleX - 20, TITLE_Y - 2, 16, 16, 16, 16, 1f);
        Ui.textScaled(title, titleX, TITLE_Y, 1.5f, Ui.WHITE);
        panel().drawHeader(mouseX, mouseY);
        Ui.resetColor();
    }

    public void tip(String text, int x, int y) {
        showTooltip(text, x, y);
    }

    public void tip(List<String> lines, int x, int y) {
        showTooltip(lines, x, y);
    }

    public void setTooltip(ButtonWidget b, String text) {
        tooltip(b, text);
    }

    @Override
    protected void buttonClicked(ButtonWidget button) {
        if (button.id >= ID_TAB && button.id < ID_TAB + TAB_COUNT) {
            selectTab(button.id - ID_TAB);
            return;
        }
        if (button.id == ID_DONE) {
            minecraft.openScreen(parent);
            return;
        }
        if (button.id == ID_FOLDER) {
            PacksCore core = OrnitheClient.coreOrNull();
            File dir = core != null ? core.game().resourcePacksDir() : minecraft.getResourcePacks().getDirectory();
            Ui.openFolder(dir);
            return;
        }
        if (button.id == ID_RESOURCE_PACKS) {
            minecraft.openScreen(new ResourcePacksScreen(this));
            return;
        }
        panel().action(button);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        panel().mouseClickedAnywhere(mouseX, mouseY, mouseButton);
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void listClicked(int mouseX, int mouseY, int button) {
        panel().listClicked(mouseX, mouseY, button);
    }

    @Override
    protected void mouseDragged(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        super.mouseDragged(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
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
    protected void keyPressed(char typedChar, int keyCode) {
        if (keyCode == Keyboard.KEY_TAB && isControlDown()) {
            selectTab((tab + 1) % TAB_COUNT);
            return;
        }
        if (keyCode == Keyboard.KEY_ESCAPE) {
            if (!panel().back()) minecraft.openScreen(parent);
            return;
        }
        if (panel().key(typedChar, keyCode)) return;
        super.keyPressed(typedChar, keyCode);
    }

    @Override
    public void tick() {
        refreshActive();
        panel().tick();
    }

    @Override
    public void removed() {
        super.removed();
        for (Panel p : panels) {
            if (p != null) p.removed();
        }
    }
}
