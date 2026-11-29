package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.gui.compat.Mc;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Overlay;
import net.minecraft.client.gui.screens.Screen;

/** Thin version-neutral facade over {@link Mc} screen/overlay accessors. */
public final class Screens {
    private Screens() {
    }

    public static Screen current(Minecraft mc) {
        return Mc.currentScreen(mc);
    }

    public static void set(Minecraft mc, Screen screen) {
        Mc.setScreen(mc, screen);
    }

    public static Overlay overlay(Minecraft mc) {
        return Mc.overlay(mc);
    }

    public static void setOverlay(Minecraft mc, Overlay overlay) {
        Mc.setOverlay(mc, overlay);
    }

    public static boolean hasOverlay(Minecraft mc) {
        return Mc.hasOverlay(mc);
    }
}
