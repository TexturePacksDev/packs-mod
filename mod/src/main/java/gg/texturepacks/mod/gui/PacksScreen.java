package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.PackSelectionScreens;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.Mc;
import gg.texturepacks.mod.gui.compat.PacksBaseScreen;
import gg.texturepacks.mod.gui.discover.DiscoverTab;
import gg.texturepacks.mod.gui.pack.PackScreen;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The Packs screen in vanilla's look: vanilla menu background with header and footer separators,
 * the Packs icon and title with text tabs (Discover, Account) in the header, Discover's search
 * field, Sort and Filters at the header's right, and a centred row of vanilla buttons in the
 * footer (Open Pack Folder, Resource Packs, Done). Everything aligns to one centred content column.
 */
public class PacksScreen extends PacksBaseScreen implements DiscoverTab.Owner, AuthService.Listener {
    public static final int HEADER_H = 40;
    /** Second header row holding the Discover toolbar when the header is too narrow for it. */
    public static final int SUB_HEADER_H = 28;
    public static final int FOOTER_H = 36;

    private static final float TITLE_SCALE = 1.5f;
    private static final int ICON_SIZE = 16;
    private static final int TAB_H = 20;
    private static final int TAB_PAD = 6;
    private static final int TAB_GAP = 4;
    private static final int FOOTER_GAP = 8;
    private static final int FOOTER_BUTTON_MAX = 160;
    /** Height of a capital letter in the vanilla font (rows above the descender). */
    private static final int CAP_H = 7;

    /** Last tab, remembered for the game session. */
    private static int rememberedTab;

    private final Screen parent;
    /** Packs reloads when this screen was opened: more on close means the packs changed meanwhile. */
    private final int reloadsAtOpen;
    /** The game's selected packs when this opened (the order screens inside Packs change them without Packs). */
    private final List<String> selectedAtOpen;
    private DiscoverTab discover;
    private AccountTab account;
    private int currentTab;
    private int shownTab = -1;

    private final List<AbstractWidget> tabWidgets = new ArrayList<AbstractWidget>();
    private SleekButton tabDiscover;
    private SleekButton tabAccount;
    private SleekButton folderBtn;
    private SleekButton resourcePacksBtn;
    private SleekButton doneBtn;
    private final Runnable onApplied = this::refreshActivePack;

    // Layout geometry, computed in repositionElements so drawing allocates nothing
    private int contentLeft;
    private int contentW;
    private boolean compactHeader;
    private String titleText = "";
    private int titleX;
    private int titleY;
    /** Label x and width of each tab (Discover, Account), and the label row's y. */
    private final int[] tabTextX = new int[2];
    private final int[] tabTextW = new int[2];
    private int tabTextY;

    private String activePackName = "";
    private boolean hasCustomActivePack;
    private int activeReloads = -1;

    public PacksScreen(Screen parent) {
        super(Component.translatable("packs.title"));
        this.parent = parent;
        this.reloadsAtOpen = PackApplier.get().reloads();
        PackSelectionScreens.keepOrder(parent);
        this.selectedAtOpen = new java.util.ArrayList<String>(net.minecraft.client.Minecraft.getInstance().getResourcePackRepository().getSelectedIds());
    }

    @Override
    protected void init() {
        discover = new DiscoverTab(font, this);
        account = new AccountTab(font, this);
        titleText = getTitle().getString();

        tabDiscover = new SleekButton(64, TAB_H, Component.translatable("packs.tab.discover"), Theme.Style.GHOST,
                () -> select(0, true));
        tabAccount = new SleekButton(64, TAB_H, Component.translatable("packs.tab.account"), Theme.Style.GHOST,
                () -> select(1, true));

        folderBtn = new SleekButton(150, 20, Component.translatable("packs.library.folder_button"),
                Theme.Style.SECONDARY, this::openPackFolder);
        resourcePacksBtn = new SleekButton(150, 20,
                Component.translatableWithFallback("packs.footer.resource_packs", "Resource Packs"),
                Theme.Style.SECONDARY, this::openVanillaPackOrder);
        doneBtn = new SleekButton(150, 20, CommonComponents.GUI_DONE, Theme.Style.SECONDARY, this::onClose);
        folderBtn.setTabOrderGroup(1);
        resourcePacksBtn.setTabOrderGroup(1);
        doneBtn.setTabOrderGroup(1);

        addRenderableWidget(tabDiscover);
        addRenderableWidget(tabAccount);
        addRenderableWidget(folderBtn);
        addRenderableWidget(resourcePacksBtn);
        addRenderableWidget(doneBtn);

        select(Math.max(0, Math.min(1, rememberedTab)), false);
        refreshActivePack();
        updateResourcePacksTooltip();

        PacksClient.whenReady(() -> {
            if (discover != null) discover.start(PacksClient.coreOrNull());
            PacksCore core = PacksClient.coreOrNull();
            if (core != null) {
                core.refreshConfigIfStale();
                core.auth().restoreOrRenew();
                core.updates().checkAsync();
            }
            if (core != null && Screens.current(minecraft) == this) {
                core.auth().removeListener(this);
                core.auth().addListener(this);
                shownTab = -1;
            }
        });
    }

    @Override
    public void added() {
        super.added();
        PackApplier.get().addListener(onApplied);
        PacksCore core = PacksClient.coreOrNull();
        if (core != null) {
            core.auth().removeListener(this);
            core.auth().addListener(this);
        }
        shownTab = -1;
        refreshActivePack();
    }

    @Override
    public void removed() {
        super.removed();
        PackApplier.get().removeListener(onApplied);
        PacksCore core = PacksClient.coreOrNull();
        if (core != null) core.auth().removeListener(this);
    }

    @Override
    public void onAuthState(AuthService.State state) {
        if (account != null) account.onAuthState(state);
        if (discover != null) discover.onAuthState();
    }

    private void select(int index, boolean sound) {
        int clamped = Math.max(0, Math.min(1, index));
        currentTab = clamped;
        rememberedTab = clamped;
        if (tabDiscover != null) tabDiscover.setStyle(currentTab == 0 ? Theme.Style.NAV_ACTIVE : Theme.Style.GHOST);
        if (tabAccount != null) tabAccount.setStyle(currentTab == 1 ? Theme.Style.NAV_ACTIVE : Theme.Style.GHOST);
        for (AbstractWidget w : tabWidgets) removeWidget(w);
        tabWidgets.clear();
        if (currentTab == 0 && discover != null) {
            discover.visitChildren(w -> {
                tabWidgets.add(w);
                addRenderableWidget(w);
            });
        } else if (currentTab == 1 && account != null) {
            account.visitChildren(w -> {
                tabWidgets.add(w);
                addRenderableWidget(w);
            });
        }
        repositionElements();
    }

    @Override
    protected void repositionElements() {
        if (tabDiscover == null || discover == null || account == null) return;
        // Discover's grid first: header, sections and footer all align to its column
        discover.doLayout(new ScreenRectangle(0, HEADER_H, width, Math.max(40, height - FOOTER_H - HEADER_H)));
        if (discover.panel().gridWidth() > 0) {
            contentLeft = discover.panel().gridLeft();
            contentW = discover.panel().gridWidth();
        } else {
            contentW = Math.max(Math.min(width, 100), Math.min(820, width - 2 * Math.max(26, width / 14)));
            contentLeft = (width - contentW) / 2;
        }
        int contentRight = contentLeft + contentW;

        // Brand: icon and the title at 1.5x, its capitals centred in the header (whole pixels so
        // the scaled glyphs stay sharp)
        int titleW = Math.round(font.width(titleText) * TITLE_SCALE);
        titleX = contentLeft + ICON_SIZE + 5;
        titleY = Math.round((HEADER_H - CAP_H * TITLE_SCALE) / 2f);

        // Text tabs after the title, their baseline on the title's (a link draws its label
        // (TAB_H - 8) / 2 below the widget's top)
        tabTextY = (int) (titleY + CAP_H * TITLE_SCALE) - CAP_H;
        int tabY = tabTextY - (TAB_H - 8) / 2;
        int x = titleX + titleW + 14 - TAB_PAD;
        x = placeTab(0, tabDiscover, x, tabY) + TAB_GAP;
        int navEnd = placeTab(1, tabAccount, x, tabY);

        // Discover toolbar at the header's right, or on its own row when it does not fit
        int toolbarX = navEnd + 16;
        compactHeader = currentTab == 0 && contentRight - toolbarX < discover.toolbarMinWidth();
        int bodyTop = headerBottom();
        int bodyH = Math.max(40, height - FOOTER_H - bodyTop);

        if (currentTab == 0) {
            if (compactHeader) {
                discover.layoutToolbar(contentLeft, HEADER_H + (SUB_HEADER_H - 20) / 2, contentW);
                discover.doLayout(new ScreenRectangle(0, bodyTop, width, bodyH));
            } else {
                discover.layoutToolbar(toolbarX, (HEADER_H - 20) / 2, contentRight - toolbarX);
            }
        } else {
            account.doLayout(new ScreenRectangle(0, HEADER_H, width, height - FOOTER_H - HEADER_H));
        }

        // Footer: a centred row of three equal vanilla buttons
        int bw = Math.max(20, Math.min(FOOTER_BUTTON_MAX, (contentW - 2 * FOOTER_GAP) / 3));
        int rowW = 3 * bw + 2 * FOOTER_GAP;
        int fx = contentLeft + (contentW - rowW) / 2;
        int fy = height - FOOTER_H + (FOOTER_H - 20) / 2;
        folderBtn.setWidth(bw);
        folderBtn.setPosition(fx, fy);
        resourcePacksBtn.setWidth(bw);
        resourcePacksBtn.setPosition(fx + bw + FOOTER_GAP, fy);
        doneBtn.setWidth(bw);
        doneBtn.setPosition(fx + 2 * (bw + FOOTER_GAP), fy);
    }

    /** Sizes and places a text tab; returns its right edge. */
    private int placeTab(int index, SleekButton tab, int x, int y) {
        int tw = font.width(tab.getMessage());
        int w = tw + 2 * TAB_PAD;
        tab.setPosition(x, y);
        tab.setWidth(w);
        tabTextW[index] = tw;
        tabTextX[index] = x + (w - tw) / 2;
        return x + w;
    }

    private int headerBottom() {
        return HEADER_H + (compactHeader ? SUB_HEADER_H : 0);
    }

    /** Finds the top pack the player has on, for the Resource Packs button's tooltip. */
    private void refreshActivePack() {
        if (minecraft == null) return;
        activeReloads = PackApplier.get().reloads();
        PackRepository repo = minecraft.getResourcePackRepository();
        PacksCore core = PacksClient.coreOrNull();
        String found = null;
        if (repo != null) {
            List<Pack> selected = new ArrayList<Pack>(repo.getSelectedPacks());
            for (int i = selected.size() - 1; i >= 0; i--) {
                Pack p = selected.get(i);
                if (p.isFixedPosition() || p.isRequired()) continue;
                String file = PackStack.fileName(p.getId());
                if (file != null && core != null) {
                    Library.Entry e = core.library().byFile(file);
                    if (e != null && e.title != null && !e.title.isEmpty()) {
                        found = e.title;
                        break;
                    }
                }
                String title = p.getTitle().getString();
                if (title != null && !title.isEmpty()) {
                    found = title;
                    break;
                }
            }
        }
        String name = found != null ? found : "";
        boolean changed = (found != null) != hasCustomActivePack || !activePackName.equals(name);
        hasCustomActivePack = found != null;
        activePackName = name;
        if (changed) updateResourcePacksTooltip();
    }

    private void updateResourcePacksTooltip() {
        if (resourcePacksBtn == null) return;
        Component text = hasCustomActivePack
                ? Component.translatableWithFallback("packs.footer.active", "Active: %s", activePackName)
                : Component.translatableWithFallback("packs.footer.no_active", "No pack active");
        resourcePacksBtn.setTooltip(Tooltip.create(text));
    }

    private void openPackFolder() {
        PacksCore core = PacksClient.coreOrNull();
        File dir = core != null ? core.game().resourcePacksDir() : minecraft.getResourcePackDirectory().toFile();
        Mc.openFolder(dir.toPath());
    }

    private void openVanillaPackOrder() {
        Screens.set(minecraft, new PackSelectionScreen(minecraft.getResourcePackRepository(), repo -> {
            minecraft.options.updateResourcePacks(repo);
            Screens.set(minecraft, this);
        }, minecraft.getResourcePackDirectory(), Component.translatable("resourcePack.title")));
    }

    private int tickCounter;

    @Override
    public void tick() {
        if (discover != null) discover.tick();
        if (tickCounter++ % 15 == 0) refreshActivePack();
        if (currentTab != shownTab && PacksClient.coreOrNull() != null) {
            shownTab = currentTab;
            if (currentTab == 1 && account != null) account.shown();
        }
    }

    public AccountTab account() {
        return account;
    }

    /** Selects a tab by index (tests). */
    public void selectTab(int index) {
        if (index >= 0 && index <= 1) select(index, false);
    }

    /** True once Discover shows data or a final error (tests wait for this). */
    public boolean isSettled() {
        return discover != null && discover.isSettled();
    }

    public DiscoverTab discover() {
        return discover;
    }

    /** Index of the selected tab (tests). */
    public int selectedTab() {
        return currentTab;
    }

    @Override
    protected boolean handleKey(Object rawEvent, int key, int modifiers) {
        if (Keys.ctrl(modifiers)) {
            if (key == Keys.TAB) {
                int step = (modifiers & Keys.MOD_SHIFT) != 0 ? -1 : 1;
                select(Math.floorMod(currentTab + step, 2), true);
                return true;
            }
            int digit = Keys.digit(key);
            if (digit == 1 || digit == 2) {
                select(digit - 1, true);
                return true;
            }
            if (key == Keys.F && discover != null) {
                selectTab(0);
                setFocused(discover.searchBox());
                return true;
            }
        }
        if (discover == null || currentTab != 0) return false;
        EditBox search = discover.searchBox();
        if (key == Keys.SLASH && getFocused() != search) {
            setFocused(search);
            return true;
        }
        if (getFocused() == search && Keys.isConfirm(key)) {
            discover.searchNow();
            return true;
        }
        if (key == Keys.ESCAPE) {
            if (getFocused() == search && !search.getValue().isEmpty()) {
                search.setValue("");
                discover.searchNow();
                return true;
            }
            return discover.back();
        }
        return false;
    }

    // ------------------------------------------------------------------ DiscoverTab.Owner

    @Override
    public void openPack(ModCard card) {
        rememberedTab = currentTab;
        Screens.set(minecraft, new PackScreen(this, card));
    }

    @Override
    public void openFilters() {
        Screens.set(minecraft, new FiltersScreen(this));
    }

    @Override
    public void openInBrowser(String url) {
        Links.confirm(this, url);
    }

    /** The filters popup closed: show what they select. */
    public void filtersChanged() {
        if (discover != null) discover.refresh();
    }

    // ------------------------------------------------------------------ closing

    @Override
    public void onClose() {
        closeAll();
    }

    /** Leaves the Packs screens for the screen they were opened from. */
    public void closeAll() {
        rememberedTab = currentTab;
        if (discover != null) discover.cancel();
        // Opened from vanilla's Resource Packs screen: that screen still holds the packs from before
        // and would write them back on Done. After a change, a new one shows the packs selected now.
        // A change still on its way refreshes that screen again when it finishes (PackApplier).
        boolean changed = PackApplier.get().reloads() != reloadsAtOpen
                || !selectedAtOpen.equals(new java.util.ArrayList<String>(minecraft.getResourcePackRepository().getSelectedIds()));
        if (changed) PackSelectionScreens.setRefreshed(minecraft, parent);
        else Screens.set(minecraft, parent);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void drawMenuBackground(Gfx g) {
        menuBackground(0, 0, width, height);
        Theme.headerSeparator(g, 0, headerBottom(), width);
        Theme.footerSeparator(g, 0, height - FOOTER_H, width);

        // Packs icon and title
        g.sprite(Ui.PACKS_ICON, contentLeft, (HEADER_H - ICON_SIZE) / 2, ICON_SIZE, ICON_SIZE);
        g.scaledText(titleText, (float) titleX, (float) titleY, TITLE_SCALE, Theme.TEXT_PRIMARY);
    }

    @Override
    protected void drawAfter(Gfx g, int mouseX, int mouseY, float delta) {
        if (activeReloads != PackApplier.get().reloads()) {
            refreshActivePack();
        }
        // 1 px yellow underline 2 px below the active tab's label
        int ux = tabTextX[currentTab];
        g.fill(ux, tabTextY + 9, ux + tabTextW[currentTab], tabTextY + 10, Theme.YELLOW);
    }
}
