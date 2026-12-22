package gg.texturepacks.mod.ornithe.apply;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.install.SeeThrough;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.ornithe.gui.PacksGui;
import gg.texturepacks.mod.ornithe.gui.Toasts;
import gg.texturepacks.mod.ornithe.gui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.ConfirmScreen;
import net.minecraft.client.gui.screen.ConfirmationListener;
import net.minecraft.client.gui.screen.Screen;

import java.io.File;
import java.util.concurrent.Callable;

/** Checks packs for see-through solid blocks (1.8.9 model rules) before auto-equipping. */
public final class SeeThroughGuard {
    public static final boolean TEXTURE_ALPHA = false;
    public static final boolean LEGACY_MODELS = true;

    public interface Then {
        void decided(boolean apply);
    }

    private static int checking;
    private static long lastCheckMs = -1;
    private static SeeThrough.Report lastReport;
    private static int asked;

    private SeeThroughGuard() {
    }

    public static boolean checking() {
        return checking > 0;
    }

    public static long lastCheckMs() {
        return lastCheckMs;
    }

    public static SeeThrough.Report lastReport() {
        return lastReport;
    }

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
                Minecraft.getInstance().executeTask(new Runnable() {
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
        final Minecraft mc = Minecraft.getInstance();
        final Screen back = mc.screen;
        if (!PacksGui.isPacks(back)) {
            Log.info("Packs: " + Log.safe(fileName) + " makes solid blocks see-through (" + report.seeThrough + "), not applied outside Packs");
            Toasts.show(Ui.tr("packs.seethrough.skipped.title", title), Ui.tr("packs.seethrough.skipped"));
            then.decided(false);
            return;
        }
        Log.info("Packs: " + Log.safe(fileName) + " makes solid blocks see-through (" + report.seeThrough + "), asking first");
        asked++;
        mc.openScreen(new ConfirmScreen(new ConfirmationListener() {
            @Override
            public void confirmResult(boolean yes, int id) {
                mc.openScreen(back);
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
