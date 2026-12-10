package gg.texturepacks.mod.gui.compat;

import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
//? if >=26.2 {
import net.minecraft.client.gui.components.tabs.MenuTabBar;
//?}
//? if >=26.4 {
/*import net.minecraft.network.chat.Component;
*///?}
//? if >=1.21.9 {
import net.minecraft.client.input.KeyEvent;
//?}

/** The vanilla tab bar of each version (26.2+: {@code MenuTabBar}, before: {@code TabNavigationBar}). */
public final class TabBars {
    private TabBars() {
    }

    public static TabNavigationBar create(TabManager manager, int width, Tab... tabs) {
        //? if >=26.4 {
        /*MenuTabBar.Builder builder = MenuTabBar.builder(manager, width);
        for (Tab tab : tabs) {
            builder.addTab(tab instanceof PacksTab packs ? packs.getTabTitle() : Component.empty(), tab);
        }
        return builder.build();
        *///?} elif >=26.2 {
        return MenuTabBar.builder(manager, width).addTabs(tabs).build();
        //?} else {
        /*return TabNavigationBar.builder(manager, width).addTabs(tabs).build();
        *///?}
    }

    public static void arrange(TabNavigationBar bar, int width) {
        //? if >=26.2 {
        bar.arrangeElements(width);
        //?} elif >=26.1 {
        /*bar.updateWidth(width);
        bar.arrangeElements();
        *///?} else {
        /*bar.setWidth(width);
        bar.arrangeElements();
        *///?}
    }

    /** Ctrl+Tab, Ctrl+Shift+Tab and Ctrl+1..9, as vanilla tab screens handle them first. */
    public static boolean keyPressed(TabNavigationBar bar, Object rawEvent, int key) {
        //? if >=1.21.9 {
        return rawEvent instanceof KeyEvent event && bar.keyPressed(event);
        //?} else {
        /*return bar.keyPressed(key);
        *///?}
    }
}
