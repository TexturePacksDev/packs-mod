package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.gui.compat.Widgets;
import gg.texturepacks.mod.safety.SafeMode;
import gg.texturepacks.mod.social.Badges;
import gg.texturepacks.mod.social.Sharing;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Packs settings (also Mod Menu's configure button), built like vanilla's option screens:
 * Icons on Players, Look-at Card, Share My Pack, and in safe mode the switch that turns the
 * hooks back on. Changes save in the background at once.
 */
public final class PacksSettingsScreen extends OptionsSubScreen {
    private static final int BUTTON_W = 150;

    public PacksSettingsScreen(Screen parent) {
        super(parent, Minecraft.getInstance().options, Component.translatable("packs.settings.title"));
    }

    @Override
    protected void addOptions() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) {
            list.addSmall(new StringWidget(BUTTON_W, 20, Component.translatable("packs.discover.loading").withColor(Colors.SECONDARY), font), null);
            PacksClient.whenReady(() -> {
                if (Screens.current(minecraft) == this) rebuildWidgets();
            });
            return;
        }
        List<AbstractWidget> w = new ArrayList<AbstractWidget>();
        Settings s = core.settings();
        w.add(toggle(core, "show_icons", s.showIconsOnOthers, (st, v) -> {
            st.showIconsOnOthers = v;
            Badges.clear();
        }));
        w.add(toggle(core, "look_card", s.lookAtCard, (st, v) -> st.lookAtCard = v));
        // Saved locally and, when signed in, on the server.
        w.add(Widgets.toggle(Component.translatable("packs.settings.share_pack"), s.sharePack,
                Component.translatable("packs.settings.share_pack.tooltip"), BUTTON_W,
                (b, v) -> Sharing.set(v)));
        if (SafeMode.on() || SafeMode.restartNeeded()) {
            final Button safe = Button.builder(Component.translatable(SafeMode.on() ? "packs.settings.safe_mode.leave" : "packs.settings.safe_mode.restart"), b -> {
                SafeMode.clear();
                b.setMessage(Component.translatable("packs.settings.safe_mode.restart"));
                b.active = false;
                Narration.say(Component.translatable("packs.settings.safe_mode.restart"));
            }).width(BUTTON_W).tooltip(Tooltip.create(Component.translatable("packs.settings.safe_mode.tooltip"))).build();
            safe.active = SafeMode.on();
            w.add(safe);
        }
        for (int i = 0; i < w.size(); i += 2) list.addSmall(w.get(i), i + 1 < w.size() ? w.get(i + 1) : null);
    }

    private interface Setter {
        void set(Settings settings, boolean value);
    }

    private static AbstractWidget toggle(PacksCore core, String key, boolean value, Setter setter) {
        return Widgets.toggle(Component.translatable("packs.settings." + key), value,
                Component.translatable("packs.settings." + key + ".tooltip"), BUTTON_W,
                (button, v) -> core.editSettings(st -> setter.set(st, v)));
    }

    /** Pack zips dropped here are imported like on the other Packs screens. */
    @Override
    public void onFilesDrop(List<Path> paths) {
        Drops.onDrop(this, paths);
    }

    /** The option widgets in list order (tests: narration and layout checks). */
    public List<AbstractWidget> optionWidgets() {
        List<AbstractWidget> out = new ArrayList<AbstractWidget>();
        for (net.minecraft.client.gui.components.events.GuiEventListener child : children()) {
            if (child instanceof AbstractWidget) out.add((AbstractWidget) child);
        }
        return out;
    }
}
