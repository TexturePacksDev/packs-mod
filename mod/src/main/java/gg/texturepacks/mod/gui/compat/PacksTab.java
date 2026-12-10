package gg.texturepacks.mod.gui.compat;

import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.network.chat.Component;
//? if >=26.2 {
import net.minecraft.client.gui.layouts.FrameLayout;
import net.minecraft.client.gui.layouts.Layout;
//?}

/** A vanilla {@link Tab} with the methods each version requires. Subclasses place their widgets in doLayout. */
public abstract class PacksTab implements Tab {
    private final Component title;
    //? if >=26.2 {
    private final FrameLayout emptyLayout = new FrameLayout();
    //?}

    protected PacksTab(Component title) {
        this.title = title;
    }

    /** Optional extra narration spoken when the tab is selected (1.21.6+). */
    protected Component extraNarration() {
        return Component.empty();
    }

    /** Part of vanilla's {@link Tab} before 26.4, where the tab bar takes the title itself. */
    public Component getTabTitle() {
        return title;
    }

    //? if >=1.21.6 {
    @Override
    public Component getTabExtraNarration() {
        return extraNarration();
    }
    //?}

    //? if >=26.2 {
    @Override
    public Layout getLayout() {
        return emptyLayout;
    }
    //?}
}
