package gg.texturepacks.mod.neoforge;

import gg.texturepacks.mod.ClientHooks;
import gg.texturepacks.mod.gui.EntryPoints;
import gg.texturepacks.mod.gui.PacksSettingsScreen;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
//? if >=26.4 {
/*import net.neoforged.neoforge.client.event.RegisterHudLayersEvent;
*///?} else {
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
//?}
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
//? if >=26.4 {
/*import net.neoforged.neoforge.client.gui.VanillaHudLayers;
*///?} else {
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
//?}
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * NeoForge glue: registers the keys, the screen hooks of {@link EntryPoints}, the tick hook, the
 * look-at card's HUD layer and the config screen through NeoForge's events, and hands everything
 * else to {@link ClientHooks}. The mixins (name tag, tab list, pack repository) come from
 * {@code packs.mixins.json}, listed in {@code neoforge.mods.toml}.
 */
@Mod(value = ClientHooks.MOD_ID, dist = Dist.CLIENT)
public final class PacksNeoForge {
    public PacksNeoForge(IEventBus modBus, ModContainer container) {
        ClientHooks.init();
        modBus.addListener(RegisterKeyMappingsEvent.class, PacksNeoForge::onKeys);
        //? if >=26.4 {
        /*modBus.addListener(RegisterHudLayersEvent.class, PacksNeoForge::onGuiLayers);
        *///?} else {
        modBus.addListener(RegisterGuiLayersEvent.class, PacksNeoForge::onGuiLayers);
        //?}
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> ClientHooks.endTick(Minecraft.getInstance()));
        NeoForge.EVENT_BUS.addListener(ScreenEvent.Init.Post.class, PacksNeoForge::onScreenInit);
        NeoForge.EVENT_BUS.addListener(ScreenEvent.KeyPressed.Post.class, PacksNeoForge::onScreenKey);
        NeoForge.EVENT_BUS.addListener(ScreenEvent.Render.Post.class, PacksNeoForge::onScreenRendered);
        NeoForge.EVENT_BUS.addListener(ScreenEvent.MouseButtonPressed.Pre.class, PacksNeoForge::onScreenClick);
        NeoForge.EVENT_BUS.addListener(GameShuttingDownEvent.class, event -> ClientHooks.stopping());
        // A hit keeps the look-at card away for a moment (fired on both sides; only the local player counts).
        NeoForge.EVENT_BUS.addListener(AttackEntityEvent.class, event -> ClientHooks.onAttack(event.getEntity()));
        // The Mods list's Config button opens the Packs settings.
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) -> new PacksSettingsScreen(parent));
    }

    private static void onKeys(RegisterKeyMappingsEvent event) {
        //? if >=1.21.9 {
        event.registerCategory(Keys.category(ClientHooks.MOD_ID));
        //?}
        event.register(ClientHooks.openKey());
        event.register(ClientHooks.switcherKey());
    }

    //? if >=26.4 {
    /*private static void onGuiLayers(RegisterHudLayersEvent event) {
        // The look-at card draws right after the crosshair it sits under.
        event.registerAbove(VanillaHudLayers.CROSSHAIR, Identifier.fromNamespaceAndPath(ClientHooks.MOD_ID, "look_at_card"),
                graphics -> ClientHooks.renderHud(Gfx.wrap(graphics)));
    }
    *///?} else {
    private static void onGuiLayers(RegisterGuiLayersEvent event) {
        // The look-at card draws right after the crosshair it sits under.
        event.registerAbove(VanillaGuiLayers.CROSSHAIR, Identifier.fromNamespaceAndPath(ClientHooks.MOD_ID, "look_at_card"),
                (graphics, delta) -> ClientHooks.renderHud(Gfx.wrap(graphics)));
    }
    //?}

    private static void onScreenInit(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        List<AbstractWidget> widgets = new ArrayList<AbstractWidget>();
        for (GuiEventListener l : event.getListenersList()) {
            if (l instanceof AbstractWidget w) widgets.add(w);
        }
        EntryPoints.afterInit(screen, screen.width, widgets, event::addListener);
    }

    private static void onScreenRendered(ScreenEvent.Render.Post event) {
        if (!EntryPoints.hasButton(event.getScreen())) return;
        //? if >=26.4 {
        /*EntryPoints.afterRender(event.getScreen(), Gfx.wrap(event.getGuiGraphics()),
                (int) event.getGuiGraphics().mouseX(), (int) event.getGuiGraphics().mouseY());
        *///?} else {
        EntryPoints.afterRender(event.getScreen(), Gfx.wrap(event.getGuiGraphics()), event.getMouseX(), event.getMouseY());
        //?}
    }

    private static void onScreenClick(ScreenEvent.MouseButtonPressed.Pre event) {
        if (EntryPoints.takeClick(event.getScreen(), event.getMouseX(), event.getMouseY(), event.getButton())) event.setCanceled(true);
    }

    private static void onScreenKey(ScreenEvent.KeyPressed.Post event) {
        if (!EntryPoints.acceptsKey(event.getScreen())) return;
        //? if >=1.21.9 {
        EntryPoints.onKey(event.getScreen(), event.getKeyEvent(), 0, 0);
        //?} else {
        /*EntryPoints.onKey(event.getScreen(), null, event.getKeyCode(), event.getScanCode());
        *///?}
    }
}
