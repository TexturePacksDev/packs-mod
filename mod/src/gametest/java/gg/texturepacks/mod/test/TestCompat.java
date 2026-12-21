package gg.texturepacks.mod.test;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.Entity;
import gg.texturepacks.mod.gui.Screens;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
//? if >=1.21.9 {
import net.minecraft.client.input.KeyEvent;
//?}

/** Game calls the gametests make whose names differ between the tested versions (1.21.4 to 26.x). */
final class TestCompat {
    private TestCompat() {
    }

    /** Puts an entity at a position and rotation (moveTo before 1.21.5, snapTo after). */
    static void snap(Entity e, double x, double y, double z, float yRot, float xRot) {
        //? if >=1.21.5 {
        e.snapTo(x, y, z, yRot, xRot);
        //?} else {
        /*e.moveTo(x, y, z, yRot, xRot);
        *///?}
    }

    /** Ctrl+Tab (or Ctrl+Shift+Tab) straight to the screen's keyPressed, modifiers in the event. */
    static void ctrlTab(ClientGameTestContext context, boolean shift) {
        //? if >=26.4 {
        /*context.runOnClient(client -> Screens.current(client).keyPressed(
                new KeyEvent(InputConstants.KEY_TAB, 9, InputConstants.MOD_CONTROL | (shift ? InputConstants.MOD_SHIFT : 0), false)));
        *///?} elif >=1.21.9 {
        context.runOnClient(client -> Screens.current(client).keyPressed(
                new KeyEvent(InputConstants.KEY_TAB, 9, InputConstants.MOD_CONTROL | (shift ? InputConstants.MOD_SHIFT : 0))));
        //?} else {
        /*context.runOnClient(client -> Screens.current(client).keyPressed(InputConstants.KEY_TAB, 9,
                InputConstants.MOD_CONTROL | (shift ? org.lwjgl.glfw.GLFW.GLFW_MOD_SHIFT : 0)));
        *///?}
    }

    /** Lays the screen out again at the current window size. */
    static void resize(Minecraft client, Screen screen) {
        //? if >=1.21.11 {
        screen.resize(client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight());
        //?} else {
        /*screen.resize(client, client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight());
        *///?}
    }
}
