package gg.texturepacks.mod;

import com.mojang.blaze3d.platform.InputConstants;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.core.update.UpdateChecker;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.gui.EntryPoints;
import gg.texturepacks.mod.gui.PacksScreen;
import gg.texturepacks.mod.gui.QuickSwitcher;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.UpdatePromptScreen;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.Mc;
import gg.texturepacks.mod.gui.compat.PacksBaseScreen;
import gg.texturepacks.mod.gui.tex.Textures;
import gg.texturepacks.mod.platform.LogBridge;
import gg.texturepacks.mod.safety.SafeMode;
import gg.texturepacks.mod.social.LookAtCard;
import gg.texturepacks.mod.social.PresenceClient;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

/**
 * What the loader glue (Fabric's {@code PacksMod}, NeoForge's {@code PacksNeoForge}) hands to the
 * mod: the two keys, the end of every client tick, the look-at card's HUD layer and shutdown.
 * Nothing runs at start apart from building the key objects: no thread, no file, no request. The
 * core starts on first use (Packs opened, the title screen idle, or a world joined), on a worker.
 */
public final class ClientHooks {
    public static final String MOD_ID = "packs";
    /** Ticks the title screen must sit idle before the prewarm (2 s). */
    private static final int PREWARM_IDLE_TICKS = 40;

    private static KeyMapping openKey;
    /** The quick switcher (liked packs by number): no key until the player picks one. */
    private static KeyMapping switcherKey;
    /**
     * The developer smoke walk (-Dpacks.smoke=<dir>, gg.texturepacks.mod.dev.DevSmoke), loaded by
     * name: release jars leave the dev package out.
     */
    private static final java.util.function.Consumer<Minecraft> SMOKE = smoke();
    private static int titleIdleTicks;
    private static boolean safeModeToastShown;
    private static boolean keyChecked;

    private ClientHooks() {
    }

    /** Once, from the loader's client entry point: the log bridge and the key objects (not registered yet). */
    public static void init() {
        if (openKey != null) return;
        Log.setSink(new LogBridge());
        openKey = Keys.create("key.packs.open", InputConstants.KEY_B, MOD_ID);
        switcherKey = Keys.create("key.packs.switcher", InputConstants.UNKNOWN.getValue(), MOD_ID);
        EntryPoints.setKey(openKey);
        LookAtCard.init(openKey);
    }

    /** The Packs key (B by default). */
    public static KeyMapping openKey() {
        return openKey;
    }

    /** The quick switcher key (Settings shows which key it is, or that it has none). */
    public static KeyMapping switcherKey() {
        return switcherKey;
    }

    /** The end of every client tick. */
    public static void endTick(Minecraft mc) {
        if (SMOKE != null) SMOKE.accept(mc);
        PresenceClient.tick(mc);
        LookAtCard.tick(mc);
        while (switcherKey.consumeClick()) {
            if (Screens.current(mc) == null && mc.level != null) Screens.set(mc, new QuickSwitcher(null));
        }
        if (!safeModeToastShown && Screens.current(mc) instanceof TitleScreen && !Screens.hasOverlay(mc)) {
            safeModeToastShown = true;
            // Once per start: the optional hooks are off after two crashes that named Packs.
            if (SafeMode.on()) Mc.toast(Component.translatable("packs.safe_mode.toast"), Component.translatable("packs.safe_mode.toast.detail"));
        }
        if (!keyChecked && !Screens.hasOverlay(mc)) {
            // The first start's key check, once the core (and its settings) is there.
            gg.texturepacks.mod.core.PacksCore core = PacksClient.coreOrNull();
            if (core != null) {
                keyChecked = true;
                KeyCheck.firstStart(mc, core);
            }
        }
        if (SMOKE == null && !Screens.hasOverlay(mc)) {
            gg.texturepacks.mod.core.PacksCore core = PacksClient.coreOrNull();
            net.minecraft.client.gui.screens.Screen current = Screens.current(mc);
            if (core != null && (current instanceof TitleScreen || current instanceof PacksScreen)) {
                UpdateChecker.UpdateInfo update = core.updates().shouldPrompt(core.settings());
                if (update != null) {
                    core.updates().markPrompted();
                    Screens.set(mc, new UpdatePromptScreen(current, core, update));
                }
            }
        }
        while (openKey.consumeClick()) {
            // Ctrl+B toggles the narrator in vanilla: that press is not ours. With the look-at
            // card showing, B opens that player's pack instead of the catalog.
            if (Screens.current(mc) == null && !Mc.controlDown() && !LookAtCard.openIfShowing(mc)) PacksClient.openScreen();
        }
        Textures.get().afterTick(Screens.current(mc) instanceof PacksBaseScreen);
        PackApplier.get().tick(mc);
        // The one start-up task: after the title screen has been idle for 2 s, warm the config,
        // the home lists and the first thumbnails, so the first open paints from cache.
        if (Screens.current(mc) instanceof TitleScreen && !Screens.hasOverlay(mc)) {
            if (++titleIdleTicks == PREWARM_IDLE_TICKS) PacksClient.prewarm();
        } else if (titleIdleTicks < PREWARM_IDLE_TICKS) {
            titleIdleTicks = 0;
        }
    }

    private static java.util.function.Consumer<Minecraft> smoke() {
        if (System.getProperty("packs.smoke") == null) return null;
        try {
            final java.lang.reflect.Method tick = Class.forName("gg.texturepacks.mod.dev.DevSmoke").getMethod("tick", Minecraft.class);
            return mc -> {
                try {
                    tick.invoke(null, mc);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            };
        } catch (ReflectiveOperationException e) {
            Log.warn("smoke walk not in this build: " + e);
            return null;
        }
    }

    /** The loader saw a player attack: the local player's hits keep the look-at card away. */
    public static void onAttack(net.minecraft.world.entity.player.Player player) {
        Minecraft mc = Minecraft.getInstance();
        if (player != null && player == mc.player) LookAtCard.noteAttack();
    }

    /** The look-at card, drawn right after the crosshair it sits under. */
    public static void renderHud(Gfx g) {
        LookAtCard.render(g);
    }

    /** The game is closing. */
    public static void stopping() {
        PacksClient.shutdown();
    }

    public static InputConstants.Type keyboard() {
        return Keys.keyboard();
    }
}
