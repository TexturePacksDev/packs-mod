package gg.texturepacks.mod;

import gg.texturepacks.mod.gui.EntryPoints;
import gg.texturepacks.mod.gui.compat.Gfx;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.world.InteractionResult;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.AbstractWidget;

import java.util.ArrayList;
import java.util.List;
//? if >=26.1 {
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
//?} else {
/*import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
*///?}
//? if >=1.21.6 {
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.resources.Identifier;
//?} else {
/*import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
*///?}

/**
 * Fabric glue: registers the keys, the screen hooks of {@link EntryPoints}, the tick hook and the
 * look-at card's HUD layer through Fabric API, and hands everything else to {@link ClientHooks}.
 */
public final class PacksMod implements ClientModInitializer {
    public static final String MOD_ID = ClientHooks.MOD_ID;

    @Override
    public void onInitializeClient() {
        ClientHooks.init();
        registerKey(ClientHooks.openKey());
        registerKey(ClientHooks.switcherKey());
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            List<AbstractWidget> live = widgets(screen);
            EntryPoints.afterInit(screen, width, new ArrayList<AbstractWidget>(live), live::add);
            if (EntryPoints.acceptsKey(screen)) {
                //? if >=1.21.9 {
                ScreenKeyboardEvents.afterKeyPress(screen).register((s, event) -> EntryPoints.onKey(s, event, 0, 0));
                //?} else {
                /*ScreenKeyboardEvents.afterKeyPress(screen).register((s, keyCode, scancode, modifiers) -> EntryPoints.onKey(s, null, keyCode, scancode));
                *///?}
            }
            if (EntryPoints.hasButton(screen)) {
                //? if >=1.21.9 {
                ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> !EntryPoints.takeClick(s, event.x(), event.y(), event.button()));
                //?} else {
                /*ScreenMouseEvents.allowMouseClick(screen).register((s, x, y, button) -> !EntryPoints.takeClick(s, x, y, button));
                *///?}
                //? if >=26.4 {
                /*ScreenEvents.afterExtract(screen).register((s, graphics) -> EntryPoints.afterRender(s, Gfx.wrap(graphics), (int) graphics.mouseX(), (int) graphics.mouseY()));
                *///?} elif >=26.1 {
                ScreenEvents.afterExtract(screen).register((s, graphics, x, y, delta) -> EntryPoints.afterRender(s, Gfx.wrap(graphics), x, y));
                //?} else {
                /*ScreenEvents.afterRender(screen).register((s, graphics, x, y, delta) -> EntryPoints.afterRender(s, Gfx.wrap(graphics), x, y));
                *///?}
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(ClientHooks::endTick);
        // A hit keeps the look-at card away for a moment (fired on the client for the local player).
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            ClientHooks.onAttack(player);
            return InteractionResult.PASS;
        });
        // The look-at card draws right after the crosshair it sits under.
        //? if >=26.4 {
        /*HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, Identifier.fromNamespaceAndPath(MOD_ID, "look_at_card"),
                graphics -> ClientHooks.renderHud(Gfx.wrap(graphics)));
        *///?} elif >=1.21.6 {
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, Identifier.fromNamespaceAndPath(MOD_ID, "look_at_card"),
                (graphics, delta) -> ClientHooks.renderHud(Gfx.wrap(graphics)));
        //?} else {
        /*HudRenderCallback.EVENT.register((graphics, delta) -> ClientHooks.renderHud(Gfx.wrap(graphics)));
        *///?}
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> ClientHooks.stopping());
    }

    /** The quick switcher key (Settings). */
    public static KeyMapping switcherKey() {
        return ClientHooks.switcherKey();
    }

    private static KeyMapping registerKey(KeyMapping key) {
        //? if >=26.1 {
        return KeyMappingHelper.registerKeyMapping(key);
        //?} else {
        /*return KeyBindingHelper.registerKeyBinding(key);
        *///?}
    }

    /** The screen's widget list through Fabric (adding to it adds a widget to the screen). */
    private static List<AbstractWidget> widgets(net.minecraft.client.gui.screens.Screen screen) {
        //? if >=26.1 {
        return net.fabricmc.fabric.api.client.screen.v1.Screens.getWidgets(screen);
        //?} else {
        /*return net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(screen);
        *///?}
    }
}
