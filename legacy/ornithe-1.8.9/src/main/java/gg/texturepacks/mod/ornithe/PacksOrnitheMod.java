package gg.texturepacks.mod.ornithe;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.update.UpdateChecker;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.ornithe.apply.OrnitheApplier;
import gg.texturepacks.mod.ornithe.gui.EntryPoints;
import gg.texturepacks.mod.ornithe.gui.PacksGui;
import gg.texturepacks.mod.ornithe.gui.PacksScreen;
import gg.texturepacks.mod.ornithe.gui.Tex;
import gg.texturepacks.mod.ornithe.gui.Ui;
import gg.texturepacks.mod.ornithe.gui.UpdatePromptScreen;
import gg.texturepacks.mod.ornithe.platform.Log4jSink;
import gg.texturepacks.mod.ornithe.social.LookAtCard;
import gg.texturepacks.mod.ornithe.social.Presence;
import gg.texturepacks.mod.ornithe.social.TabIcons;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.ConfirmScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.client.resource.manager.ReloadableResourceManager;
import net.minecraft.client.resource.manager.ResourceManager;
import net.minecraft.client.resource.manager.ResourceReloadListener;
import net.ornithemc.osl.entrypoints.api.client.ClientModInitializer;
import net.ornithemc.osl.keybinds.api.KeyBindingEvents;
import net.ornithemc.osl.keybinds.api.KeyBindingRegistry;
import net.ornithemc.osl.lifecycle.api.client.MinecraftClientEvents;
import org.lwjgl.input.Keyboard;

import java.util.function.Consumer;

/**
 * Packs for Minecraft 1.8.9 on Ornithe (Fabric Loader + OSL). At startup it only installs the
 * log sink and registers the keybind and OSL lifecycle callbacks: no thread, no file, no request.
 * The core starts lazily on first use on a worker thread.
 */
public final class PacksOrnitheMod implements ClientModInitializer {
    public static final String MOD_ID = "packs";
    public static final String VERSION = "1.2.0";
    private static final int PREWARM_IDLE_TICKS = 40;

    private static KeyBinding openKey;
    private static DevHooks dev;
    private static int titleIdleTicks;
    private static boolean packsOpen;

    @Override
    public void initClient() {
        Log.setSink(new Log4jSink());
        dev = DevHooks.Loader.load();

        KeyBindingEvents.REGISTER_KEYBINDS.register(new Consumer<KeyBindingRegistry>() {
            @Override
            public void accept(KeyBindingRegistry registry) {
                openKey = registry.register("key.packs.open", Keyboard.KEY_B, "key.category.packs.main");
                EntryPoints.init(openKey);
                LookAtCard.init(openKey);
                if (dev != null) dev.init(openKey);
            }
        });

        MinecraftClientEvents.READY.register(new Consumer<Minecraft>() {
            @Override
            public void accept(Minecraft mc) {
                if (mc.getResourceManager() instanceof ReloadableResourceManager) {
                    ((ReloadableResourceManager) mc.getResourceManager()).addListener(new ResourceReloadListener() {
                        @Override
                        public void reload(ResourceManager manager) {
                            OrnitheApplier.get().onResourcesReloaded();
                            Ui.clearCache();
                        }
                    });
                }
            }
        });

        MinecraftClientEvents.TICK_START.register(new Consumer<Minecraft>() {
            @Override
            public void accept(Minecraft mc) {
                OrnitheApplier.get().tickStart();
            }
        });

        MinecraftClientEvents.TICK_END.register(new Consumer<Minecraft>() {
            @Override
            public void accept(Minecraft mc) {
                onClientTickEnd(mc);
            }
        });

        MinecraftClientEvents.STOP.register(new Consumer<Minecraft>() {
            @Override
            public void accept(Minecraft mc) {
                OrnitheClient.shutdown();
            }
        });
    }

    public static KeyBinding openKey() {
        return openKey;
    }

    /** Hook for frame-end cleanup and diagnostics. */
    public static void afterFrame() {
        TabIcons.endFrame();
        if (dev != null) dev.afterFrame();
    }

    private static void onClientTickEnd(Minecraft mc) {
        Later.drain();
        KeyCheck.tick(openKey);
        Presence.tick(mc);
        LookAtCard.tick(mc);
        if (openKey != null) {
            while (openKey.consumeClick()) {
                if (mc.screen == null && !Screen.isControlDown() && !LookAtCard.openIfShowing(mc)) {
                    OrnitheClient.openScreen();
                }
            }
        }
        OrnitheApplier.get().tick();
        boolean open = PacksGui.isPacks(mc.screen) || (packsOpen && mc.screen instanceof ConfirmScreen);
        if (packsOpen && !open) Tex.get().trim(Tex.KEEP_ON_CLOSE);
        packsOpen = open;
        if (EntryPoints.isTitle(mc.screen)) {
            if (++titleIdleTicks == PREWARM_IDLE_TICKS) OrnitheClient.prewarm();
        } else if (titleIdleTicks < PREWARM_IDLE_TICKS) {
            titleIdleTicks = 0;
        }
        if (dev == null && (EntryPoints.isTitle(mc.screen) || mc.screen instanceof PacksScreen)) {
            PacksCore core = OrnitheClient.coreOrNull();
            if (core != null) {
                core.updates().checkAsync();
                UpdateChecker.UpdateInfo update = core.updates().shouldPrompt(core.settings());
                if (update != null) {
                    core.updates().markPrompted();
                    mc.openScreen(new UpdatePromptScreen(mc.screen, core, update));
                }
            }
        }
        if (dev != null) dev.tick(mc);
    }
}
