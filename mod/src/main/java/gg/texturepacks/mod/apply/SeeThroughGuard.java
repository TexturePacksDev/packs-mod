package gg.texturepacks.mod.apply;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.install.SeeThrough;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.compat.Mc;
import gg.texturepacks.mod.gui.compat.PacksBaseScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.io.File;
import java.util.function.Consumer;

/**
 * Before a pack is applied: does it make normally solid blocks see-through? The check runs on an
 * install worker ({@link SeeThrough}: the zip's directory and a few small decodes); when it finds
 * such textures the game's own confirm screen asks once ("Some servers ban packs that make blocks
 * see-through", Apply anyway or Cancel). An Apply anyway is remembered for that file. Main thread.
 * <p>
 * The question only opens over a Packs screen (or over the game right after the quick switcher's
 * key, which the player just pressed). A Get that finishes while the player is playing or in any
 * other screen is installed but not applied, with a toast, so no dialog ever pops up mid-fight and
 * an inventory or chat screen is never closed and re-opened behind the player's back.
 */
public final class SeeThroughGuard {
    /**
     * The game picks a block's render layer from its texture (26.1 and newer:
     * {@code ChunkSectionLayer.byTransparency}), so a clear solid texture is see-through. Older
     * versions draw solid blocks in the solid layer whatever the alpha: only models count there.
     */
    private static final boolean TEXTURE_ALPHA = Mc.textureAlphaRenderLayer();
    private static long lastCheckMs = -1;
    /** Checks running now: an apply is on its way (PackApplier counts as busy meanwhile). */
    private static int checking;

    private SeeThroughGuard() {
    }

    /** True while a check runs before an apply (main thread). */
    public static boolean checking() {
        return checking > 0;
    }

    /** True where the game draws a clear solid block texture see-through (26.1 and newer). */
    public static boolean textureAlpha() {
        return TEXTURE_ALPHA;
    }

    /** How long the last check took on its worker, in ms (tests, STATE.md). */
    public static long lastCheckMs() {
        return lastCheckMs;
    }

    /**
     * Calls {@code then} with true to go ahead (nothing found, or the player chose Apply anyway)
     * or false (Cancel). Always on the main thread, never inline from a worker.
     */
    public static void beforeApply(final PacksCore core, final String fileName, final String title, final Consumer<Boolean> then) {
        beforeApply(core, fileName, title, false, then);
    }

    /**
     * Uses a report already computed during install verification (same ZipFile open, zero extra
     * worker round-trip), falling back to {@link #beforeApply(PacksCore, String, String, Consumer)}
     * when {@code precomputed} is null.
     */
    public static void beforeApply(final PacksCore core, final String fileName, final String title,
                                   final SeeThrough.Report precomputed, final long precomputedMs,
                                   final Consumer<Boolean> then) {
        if (core.settings().seeThroughAllowed.contains(fileName)) {
            then.accept(true);
            return;
        }
        if (precomputed != null) {
            lastCheckMs = precomputedMs;
            Log.debug("see-through check of " + Log.safe(fileName) + ": " + precomputed.checked + " textures, " + precomputedMs + " ms (inline)");
            decide(core, fileName, title, precomputed, false, then);
            return;
        }
        beforeApply(core, fileName, title, false, then);
    }

    /**
     * @param overGame the player just asked from a popup that closed itself (the quick switcher):
     *                 the question may open over the game when no screen is open
     */
    public static void beforeApply(final PacksCore core, final String fileName, final String title, final boolean overGame,
                                   final Consumer<Boolean> then) {
        if (core.settings().seeThroughAllowed.contains(fileName)) {
            then.accept(true);
            return;
        }
        final File file = new File(core.game().resourcePacksDir(), fileName);
        checking++;
        // Not the install workers: an Apply must not wait for a download that runs there.
        core.executors().decode(PacksExecutors.PRIORITY_API, () -> {
            long t0 = System.nanoTime();
            SeeThrough.Report found;
            try {
                found = SeeThrough.check(file, TEXTURE_ALPHA);
            } catch (RuntimeException e) {
                found = null;
            }
            final SeeThrough.Report report = found;
            lastCheckMs = (System.nanoTime() - t0) / 1_000_000L;
            if (report != null) Log.debug("see-through check of " + Log.safe(fileName) + ": " + report.checked + " textures, " + lastCheckMs + " ms");
            Minecraft.getInstance().execute(() -> {
                checking--;
                if (report == null) then.accept(true);
                else decide(core, fileName, title, report, overGame, then);
            });
            return null;
        });
    }

    private static void decide(PacksCore core, String fileName, String title, SeeThrough.Report report, boolean overGame,
                               Consumer<Boolean> then) {
        if (!report.flagged()) {
            then.accept(true);
            return;
        }
        final Minecraft mc = Minecraft.getInstance();
        final Screen back = Screens.current(mc);
        if (!(back instanceof PacksBaseScreen) && !(back == null && overGame)) {
            // Not where the player is looking at Packs: never a dialog over the game or someone
            // else's screen. Installed, not applied; the pack's button offers Apply (which asks).
            Log.info("Packs: " + Log.safe(fileName) + " makes solid blocks see-through (" + report.seeThrough + "), not applied outside Packs");
            Mc.toast(Component.translatable("packs.seethrough.skipped.title", title), Component.translatable("packs.seethrough.skipped"));
            then.accept(false);
            return;
        }
        Log.info("Packs: " + Log.safe(fileName) + " makes solid blocks see-through (" + report.seeThrough + "), asking first");
        Screens.set(mc, new ConfirmScreen(yes -> {
            Screens.set(mc, back);
            if (yes) core.editSettings(s -> {
                if (!s.seeThroughAllowed.contains(fileName)) s.seeThroughAllowed.add(fileName);
            });
            then.accept(yes);
        }, Component.translatable("packs.seethrough.title", title), Component.translatable("packs.seethrough.message"),
                Component.translatable("packs.seethrough.apply"), CommonComponents.GUI_CANCEL));
    }
}
