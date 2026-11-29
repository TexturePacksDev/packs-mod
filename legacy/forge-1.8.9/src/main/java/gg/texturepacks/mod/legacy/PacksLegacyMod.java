package gg.texturepacks.mod.legacy;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.update.UpdateChecker;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.legacy.apply.LegacyApplier;
import gg.texturepacks.mod.legacy.gui.EntryPoints;
import gg.texturepacks.mod.legacy.gui.PacksGui;
import gg.texturepacks.mod.legacy.gui.PacksScreen;
import gg.texturepacks.mod.legacy.gui.Tex;
import gg.texturepacks.mod.legacy.gui.Toasts;
import gg.texturepacks.mod.legacy.gui.Ui;
import gg.texturepacks.mod.legacy.gui.UpdatePromptScreen;
import gg.texturepacks.mod.legacy.platform.Log4jSink;
import gg.texturepacks.mod.legacy.social.LookAtCard;
import gg.texturepacks.mod.legacy.social.NameTags;
import gg.texturepacks.mod.legacy.social.Presence;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiYesNo;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.IResourceManagerReloadListener;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Keyboard;

/**
 * Packs for Minecraft 1.8.9 (Forge). At start it only installs the log sink, registers the B key
 * and its event handlers: no thread, no file, no request. The core starts on first use (Packs
 * opened, the title screen idle for 2 s, or a world joined) on a worker thread.
 * <p>
 * Forge 11.15's FML bus is the same object as {@code MinecraftForge.EVENT_BUS}, so handlers are
 * registered once (registering on both would deliver every event twice).
 */
@Mod(modid = PacksLegacyMod.MOD_ID, name = "Packs", version = PacksLegacyMod.VERSION, clientSideOnly = true,
        acceptedMinecraftVersions = "[1.8.9]")
public final class PacksLegacyMod {
    public static final String MOD_ID = "packs";
    public static final String VERSION = "1.0.0";
    private static final int PREWARM_IDLE_TICKS = 40;

    private static KeyBinding openKey;
    /** The development smoke walk (null in a normal game; release jars do not contain it). */
    private static DevHooks dev;
    private int titleIdleTicks;
    private boolean packsOpen;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        Log.setSink(new Log4jSink());
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        openKey = new KeyBinding("key.packs.open", Keyboard.KEY_B, "key.category.packs.main");
        ClientRegistry.registerKeyBinding(openKey);
        LookAtCard.init(openKey);
        MinecraftForge.EVENT_BUS.register(this);
        MinecraftForge.EVENT_BUS.register(new EntryPoints(openKey));
        MinecraftForge.EVENT_BUS.register(new NameTags());
        // Every resource reload (ours, vanilla's Resource Packs screen, a language change) refreshes
        // the screens' cached selection and translated labels.
        if (Minecraft.getMinecraft().getResourceManager() instanceof IReloadableResourceManager) {
            ((IReloadableResourceManager) Minecraft.getMinecraft().getResourceManager()).registerReloadListener(new IResourceManagerReloadListener() {
                @Override
                public void onResourceManagerReload(IResourceManager manager) {
                    LegacyApplier.get().onResourcesReloaded();
                    Ui.clearCache();
                }
            });
        }
        Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
            @Override
            public void run() {
                LegacyClient.shutdown();
            }
        }, "Packs-Shutdown"));
        dev = DevHooks.Loader.load();
        if (dev != null) dev.init(openKey);
    }

    public static KeyBinding openKey() {
        return openKey;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            // A reload armed last tick (its Applying frame has been shown) runs here, before input.
            LegacyApplier.get().tickStart();
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        Later.drain();
        KeyCheck.tick(openKey);
        Presence.tick(mc);
        LookAtCard.tick(mc);
        while (openKey.isPressed()) {
            // With the look-at card showing, B opens that player's pack instead of the catalog.
            if (mc.currentScreen == null && !GuiScreen.isCtrlKeyDown() && !LookAtCard.openIfShowing(mc)) LegacyClient.openScreen();
        }
        LegacyApplier.get().tick();
        // A vanilla question asked from Packs (open a link, delete, an old pack) keeps Packs open.
        boolean open = PacksGui.isPacks(mc.currentScreen) || (packsOpen && mc.currentScreen instanceof GuiYesNo);
        if (packsOpen && !open) Tex.get().trim(Tex.KEEP_ON_CLOSE);
        packsOpen = open;
        // The one start-up task: after the title screen has been idle for 2 s, warm the config, the
        // home lists and the first thumbnails, so the first open paints from cache.
        if (mc.currentScreen instanceof GuiMainMenu) {
            if (++titleIdleTicks == PREWARM_IDLE_TICKS) LegacyClient.prewarm();
        } else if (titleIdleTicks < PREWARM_IDLE_TICKS) {
            titleIdleTicks = 0;
        }
        if (dev == null && (mc.currentScreen instanceof GuiMainMenu || mc.currentScreen instanceof PacksScreen)) {
            PacksCore core = LegacyClient.coreOrNull();
            if (core != null) {
                core.updates().checkAsync();
                UpdateChecker.UpdateInfo update = core.updates().shouldPrompt(core.settings());
                if (update != null) {
                    core.updates().markPrompted();
                    mc.displayGuiScreen(new UpdatePromptScreen(mc.currentScreen, core, update));
                }
            }
        }
        if (dev != null) dev.tick(mc);
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            Tex.get().beginFrame();
        } else {
            LegacyApplier.get().renderOverlay();
            Toasts.render();
            if (dev != null) dev.afterFrame();
        }
    }

    @SubscribeEvent
    public void onOverlay(RenderGameOverlayEvent.Post event) {
        if (event.type == RenderGameOverlayEvent.ElementType.ALL) LookAtCard.render(event.resolution);
    }
}
