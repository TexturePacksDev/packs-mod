package gg.texturepacks.mod.legacy.apply;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.install.SeeThrough;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.legacy.gui.PacksGui;
import gg.texturepacks.mod.legacy.gui.Toasts;
import gg.texturepacks.mod.legacy.gui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiYesNo;
import net.minecraft.client.gui.GuiYesNoCallback;

import java.io.File;
import java.util.concurrent.Callable;

/**
 * Before a pack is applied on 1.8.9: does it make normally solid blocks see-through (x-ray)? Some
 * servers ban such packs, so vanilla's own yes/no screen asks once ("Apply anyway" or Cancel); an
 * Apply anyway is remembered for that file. The check ({@link SeeThrough}, the zip's directory and
 * a few small JSON files) runs on an install worker; the answer comes back on the client thread.
 * <p>
 * On 1.8.9 only models and blockstates count, never texture alpha: the game picks a block's render
 * layer from its Block class ({@code Block.getBlockLayer()} is SOLID for stone and the like, read
 * through {@code canRenderInLayer} in {@code RenderChunk}), and {@code EntityRenderer.renderWorldPass}
 * draws the SOLID layer with the alpha test off ({@code disableAlpha()} before it,
 * {@code enableAlpha()} after) and blending off. A clear stone texture therefore draws as dark
 * stone, not as a hole (seen in the dev client: black). The vanilla shapes come from the 1.8.9
 * copy of {@code solid-blocks.txt} (this jar's resources, made from the 1.8.9 client jar), and
 * models are judged with the 1.8 loader's rules ({@link #LEGACY_MODELS}).
 * <p>
 * The question only opens over a Packs screen. A Get that finishes while the player plays or sits
 * in another screen is installed but not applied, with a note, so no dialog pops up mid-fight.
 * Client thread only.
 */
public final class SeeThroughGuard {
    /** Texture alpha never makes a solid block see-through on 1.8.9 (see the class comment). */
    public static final boolean TEXTURE_ALPHA = false;
    /**
     * 1.8 model rules: a model with neither or both of elements and parent, or an element without
     * faces, is refused and drawn as the opaque missing model (seen in the dev client), so it is
     * not see-through ({@code ModelBlock.Deserializer}, {@code BlockPart.Deserializer} in 1.8.9).
     */
    public static final boolean LEGACY_MODELS = true;

    /** The answer: true to go ahead (nothing found, or Apply anyway), false to leave the pack off. */
    public interface Then {
        void decided(boolean apply);
    }

    private static int checking;
    private static long lastCheckMs = -1;
    private static SeeThrough.Report lastReport;
    private static int asked;

    private SeeThroughGuard() {
    }

    /** True while a check runs before an apply (the applier counts as busy meanwhile). */
    public static boolean checking() {
        return checking > 0;
    }

    /** How long the last check took on its worker, in ms (smoke log). */
    public static long lastCheckMs() {
        return lastCheckMs;
    }

    /** The last check's answer (smoke checks), or null. */
    public static SeeThrough.Report lastReport() {
        return lastReport;
    }

    /** How many times the question was shown this session (smoke checks). */
    public static int asked() {
        return asked;
    }

    public static void beforeApply(final PacksCore core, final String fileName, final String title, final Then then) {
        beforeApply(core, fileName, title, null, -1L, then);
    }

    public static void beforeApply(final PacksCore core, final String fileName, final String title,
                                   final SeeThrough.Report precomputed, final long precomputedMs, final Then then) {
        if (core.settings().seeThroughAllowed.contains(fileName)) {
            then.decided(true);
            return;
        }
        if (precomputed != null) {
            lastCheckMs = precomputedMs;
            lastReport = precomputed;
            Log.debug("see-through check of " + Log.safe(fileName) + ": " + precomputed.checked + " files, " + precomputedMs + " ms (inline)");
            if (!precomputed.flagged()) then.decided(true);
            else decide(core, fileName, title, precomputed, then);
            return;
        }
        final File file = new File(core.game().resourcePacksDir(), fileName);
        checking++;
        // Not the install workers: an Apply must not wait for a download that runs there.
        core.executors().decode(PacksExecutors.PRIORITY_API, new Callable<Void>() {
            @Override
            public Void call() {
                long t0 = System.nanoTime();
                SeeThrough.Report found;
                try {
                    found = SeeThrough.check(file, TEXTURE_ALPHA, LEGACY_MODELS);
                } catch (RuntimeException e) {
                    found = null;
                }
                final SeeThrough.Report report = found;
                final long ms = (System.nanoTime() - t0) / 1000000L;
                Minecraft.getMinecraft().addScheduledTask(new Runnable() {
                    @Override
                    public void run() {
                        checking--;
                        lastCheckMs = ms;
                        lastReport = report;
                        if (report != null) {
                            Log.debug("see-through check of " + Log.safe(fileName) + ": " + report.checked + " files, " + ms + " ms");
                        }
                        if (report == null || !report.flagged()) then.decided(true);
                        else decide(core, fileName, title, report, then);
                    }
                });
                return null;
            }
        });
    }

    private static void decide(final PacksCore core, final String fileName, String title, SeeThrough.Report report, final Then then) {
        final Minecraft mc = Minecraft.getMinecraft();
        final GuiScreen back = mc.currentScreen;
        if (!PacksGui.isPacks(back)) {
            // Not in Packs: never a dialog over the game or someone else's screen. Installed, not
            // applied; the pack's button offers Apply (which asks).
            Log.info("Packs: " + Log.safe(fileName) + " makes solid blocks see-through (" + report.seeThrough + "), not applied outside Packs");
            Toasts.show(Ui.tr("packs.seethrough.skipped.title", title), Ui.tr("packs.seethrough.skipped"));
            then.decided(false);
            return;
        }
        Log.info("Packs: " + Log.safe(fileName) + " makes solid blocks see-through (" + report.seeThrough + "), asking first");
        asked++;
        mc.displayGuiScreen(new GuiYesNo(new GuiYesNoCallback() {
            @Override
            public void confirmClicked(boolean yes, int id) {
                mc.displayGuiScreen(back);
                if (yes) {
                    core.editSettings(new PacksCore.SettingsEditor() {
                        @Override
                        public void edit(Settings s) {
                            if (!s.seeThroughAllowed.contains(fileName)) s.seeThroughAllowed.add(fileName);
                        }
                    });
                }
                then.decided(yes);
            }
        }, Ui.tr("packs.seethrough.title", Ui.trim(title, 260)), Ui.tr("packs.seethrough.message"),
                Ui.tr("packs.seethrough.apply"), Ui.tr("gui.cancel"), 0));
    }
}
