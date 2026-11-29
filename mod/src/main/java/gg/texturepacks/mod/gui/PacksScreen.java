package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksBaseScreen;
import gg.texturepacks.mod.gui.compat.TabBars;
import gg.texturepacks.mod.gui.discover.DiscoverTab;
import gg.texturepacks.mod.gui.pack.PackScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;


/**
 * The Packs screen: one screen with vanilla tabs like Create World and Statistics (Discover,
 * Library, Players, Account). The tab bar is the header, Done is the footer. Widgets are built
 * once in {@link #init()}; returning from a pack page or resizing only re-arranges them
 * ({@link #repositionElements()}), and new data updates the Discover panel in place, so focus,
 * search text and scroll are never thrown away.
 */
public class PacksScreen extends PacksBaseScreen implements DiscoverTab.Owner, AuthService.Listener {
    /** Last tab, remembered for the game session. */
    private static int rememberedTab;

    private final Screen parent;
    private HeaderAndFooterLayout layout;
    private final TabManager tabManager = new TabManager(this::addRenderableWidget, this::removeWidget);
    private TabNavigationBar tabBar;
    private Tab[] tabs = new Tab[0];
    private DiscoverTab discover;
    private AccountTab account;
    private Tab shownTab;

    public PacksScreen(Screen parent) {
        super(Component.translatable("packs.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        layout = new HeaderAndFooterLayout(this);
        discover = new DiscoverTab(font, this);
        account = new AccountTab(font, this);
        tabs = new Tab[]{
                discover,
                account,
        };
        tabBar = TabBars.create(tabManager, width, tabs);
        addRenderableWidget(tabBar);
        layout.addToFooter(Button.builder(CommonComponents.GUI_DONE, button -> onClose()).width(200).build());
        // Like vanilla tab screens: Tab walks the tab's content before the footer.
        layout.visitWidgets(widget -> {
            widget.setTabOrderGroup(1);
            addRenderableWidget(widget);
        });
        select(Math.max(0, Math.min(tabs.length - 1, rememberedTab)), false);
        repositionElements();
        PacksClient.whenReady(() -> {
            if (discover != null) discover.start(PacksClient.coreOrNull());
            PacksCore core = PacksClient.coreOrNull();
            if (core != null) {
                core.refreshConfigIfStale();
                core.updates().checkAsync();
            }
            if (core != null && Screens.current(minecraft) == this) {
                core.auth().removeListener(this); // added() may have registered it already
                core.auth().addListener(this);
                shownTab = null; // the selected tab's shown() runs again now that the core exists
            }
        });
    }

    @Override
    public void added() {
        super.added();
        PacksCore core = PacksClient.coreOrNull();
        if (core != null) {
            core.auth().removeListener(this);
            core.auth().addListener(this);
        }
        shownTab = null;
    }

    @Override
    public void removed() {
        super.removed();
        PacksCore core = PacksClient.coreOrNull();
        if (core != null) core.auth().removeListener(this);
    }

    @Override
    public void onAuthState(AuthService.State state) {
        if (account != null) account.onAuthState(state);
        if (discover != null) discover.onAuthState();
    }

    @Override
    protected void repositionElements() {
        if (tabBar == null) return;
        TabBars.arrange(tabBar, width);
        int top = tabBar.getRectangle().bottom();
        tabManager.setTabArea(new ScreenRectangle(0, top, width, height - layout.getFooterHeight() - top));
        layout.setHeaderHeight(top);
        layout.arrangeElements();
    }

    @Override
    public void tick() {
        if (discover != null) discover.tick();
        Tab current = tabManager.getCurrentTab();
        if (current != shownTab && PacksClient.coreOrNull() != null) {
            shownTab = current;
            if (current == account) account.shown();
        }
    }

    public AccountTab account() {
        return account;
    }

    /** Selects a tab by index (tests). */
    public void selectTab(int index) {
        if (tabBar != null && index >= 0 && index < tabs.length) select(index, false);
    }

    /** True once Discover shows data or a final error (tests wait for this). */
    public boolean isSettled() {
        return discover != null && discover.isSettled();
    }

    public DiscoverTab discover() {
        return discover;
    }

    /**
     * Selects a tab. Vanilla's selectTab also makes that tab button the bar's focused child, even
     * when the keyboard focus is elsewhere on the screen; up to 1.21.8 the bar then counts as
     * focused and Tab skips it for good (P3 walk on 1.21.1: after a click on See all, Tab never
     * reached the tabs again). The bar keeps a focused child only while it has the focus.
     */
    private void select(int index, boolean sound) {
        tabBar.selectTab(index, sound);
        if (getFocused() != tabBar) tabBar.setFocused((net.minecraft.client.gui.components.events.GuiEventListener) null);
    }

    /**
     * The screen's focus moved: a tab bar left behind keeps no focused child (see {@link #select}),
     * so Tab can come back to it.
     */
    @Override
    public void setFocused(net.minecraft.client.gui.components.events.GuiEventListener focused) {
        super.setFocused(focused);
        if (tabBar != null && focused != tabBar && tabBar.getFocused() != null) {
            tabBar.setFocused((net.minecraft.client.gui.components.events.GuiEventListener) null);
        }
    }

    /** Index of the selected tab (tests). */
    public int selectedTab() {
        return currentTabIndex();
    }

    private int currentTabIndex() {
        Tab current = tabManager.getCurrentTab();
        for (int i = 0; i < tabs.length; i++) {
            if (tabs[i] == current) return i;
        }
        return rememberedTab;
    }

    @Override
    protected boolean handleKey(Object rawEvent, int key, int modifiers) {
        // Ctrl+Tab, Ctrl+Shift+Tab and Ctrl+1..4 from the event's own modifiers (before 1.21.9 the
        // tab bar asks the keyboard whether Ctrl is down, which misses synthetic key events).
        if (tabBar != null && tabs.length > 0 && Keys.ctrl(modifiers)) {
            if (key == Keys.TAB) {
                int step = (modifiers & Keys.MOD_SHIFT) != 0 ? -1 : 1;
                select(Math.floorMod(selectedTab() + step, tabs.length), true);
                return true;
            }
            int digit = Keys.digit(key);
            if (digit >= 1 && digit <= tabs.length) {
                select(digit - 1, true);
                return true;
            }
        }
        if (tabBar != null && TabBars.keyPressed(tabBar, rawEvent, key)) return true;
        if (discover == null) return false;
        EditBox search = discover.searchBox();
        if (Keys.ctrl(modifiers) && key == Keys.F) {
            selectTab(0);
            setFocused(search);
            return true;
        }
        if (tabManager.getCurrentTab() != discover) return false;
        if (getFocused() == search && Keys.isConfirm(key)) {
            discover.searchNow();
            return true;
        }
        if (key == Keys.ESCAPE) {
            // Esc goes back one level: clear the search, then leave the results, then close.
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
        rememberedTab = currentTabIndex();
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
        rememberedTab = currentTabIndex();
        if (discover != null) discover.cancel();
        Screens.set(minecraft, parent);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void drawMenuBackground(Gfx g) {
        // The tab header band over the menu background, in a world too, as vanilla Statistics draws it.
        int headerH = layout == null ? 0 : layout.getHeaderHeight();
        g.tiled(Ui.TAB_HEADER_BACKGROUND, 0, 0, 0f, 0f, width, headerH, 16, 16);
        menuBackground(0, headerH, width, height);
    }

    @Override
    protected void drawAfter(Gfx g, int mouseX, int mouseY, float delta) {
        if (layout == null) return;
        // Create World draws the separator 2 px above the footer; the in-world tab screen
        // (Statistics) draws it at the footer's top edge.
        int y = minecraft.level == null ? height - layout.getFooterHeight() - 2 : height - layout.getFooterHeight();
        g.tiled(Screen.FOOTER_SEPARATOR, 0, y, 0f, 0f, width, 2, 32, 2);
    }
}
