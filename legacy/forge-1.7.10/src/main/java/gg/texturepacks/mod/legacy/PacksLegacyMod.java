package gg.texturepacks.mod.legacy;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.legacy.apply.LegacyApplier;
import gg.texturepacks.mod.legacy.gui.EntryPoints;
import gg.texturepacks.mod.legacy.gui.Ui;
import gg.texturepacks.mod.legacy.platform.Log4jSink;
import gg.texturepacks.mod.legacy.social.LookAtCard;
import gg.texturepacks.mod.legacy.social.NameTags;
import gg.texturepacks.mod.legacy.social.TabIcons;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.IResourceManagerReloadListener;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.common.MinecraftForge;
import org.lwjgl.input.Keyboard;

/**
 * Packs for Minecraft 1.7.10 (Forge). At start it only installs the log sink, registers the B key
 * and its event handlers: no thread, no file, no request. The core starts on first use (Packs
 * opened, the title screen idle for 2 s, or a world joined) on a worker thread.
 * <p>
 * On Forge 10.13 (1.7.10), {@code FMLCommonHandler.instance().bus()} and
 * {@code MinecraftForge.EVENT_BUS} are separate buses: {@code TickEvent} fires only on the FML bus
 * and {@code RenderGameOverlayEvent} fires only on the Forge bus, so {@link ClientEvents} is
 * registered on both inside the client-side branch only.
 */
@Mod(modid = PacksLegacyMod.MOD_ID, name = "Packs", version = PacksLegacyMod.VERSION,
        acceptedMinecraftVersions = "[1.7.10]", acceptableRemoteVersions = "*")
public final class PacksLegacyMod {
    public static final String MOD_ID = "packs";
    public static final String VERSION = "1.1.1";

    private static KeyBinding openKey;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        if (!event.getSide().isClient()) return;
        Log.setSink(new Log4jSink());
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        if (!event.getSide().isClient()) return;
        openKey = new KeyBinding("key.packs.open", Keyboard.KEY_B, "key.category.packs.main");
        ClientRegistry.registerKeyBinding(openKey);
        LookAtCard.init(openKey);
        EntryPoints entryPoints = new EntryPoints(openKey);
        DevHooks dev = DevHooks.Loader.load();
        if (dev != null) dev.init(openKey);
        ClientEvents clientEvents = new ClientEvents(openKey, entryPoints, dev);
        FMLCommonHandler.instance().bus().register(clientEvents);
        MinecraftForge.EVENT_BUS.register(clientEvents);
        MinecraftForge.EVENT_BUS.register(entryPoints);
        MinecraftForge.EVENT_BUS.register(new NameTags());
        MinecraftForge.EVENT_BUS.register(new TabIcons());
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
    }

    public static KeyBinding openKey() {
        return openKey;
    }
}
