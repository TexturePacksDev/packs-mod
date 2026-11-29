package gg.texturepacks.mod.dev.walk;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.platform.Loader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;

import java.io.File;

/**
 * The button walk in a dev run: {@code -Dpacks.walk=full|main} together with
 * {@code -Dpacks.smoke=<dir>} (which loads the dev hooks) and the fixture API. Starts once the title
 * screen is up, runs {@link ButtonWalk} on its own thread, writes failure screenshots to
 * {@code <dir>/walk/} and quits the game. Development only.
 */
public final class DevWalk {
    private static boolean started;

    private DevWalk() {
    }

    public static boolean enabled() {
        return System.getProperty("packs.walk") != null;
    }

    /** The end of every client tick (through the dev hook). */
    public static void tick(Minecraft mc) {
        ThreadDriver.TICKS.incrementAndGet();
        if (started) return;
        if (!(Screens.current(mc) instanceof TitleScreen) || PacksClient.coreOrNull() == null || Screens.hasOverlay(mc)) return;
        if (!PacksClient.coreOrNull().settings().keyChecked) return;
        started = true;
        final boolean full = !"main".equals(System.getProperty("packs.walk"));
        final String version = Loader.modVersion("minecraft") + " " + Loader.name();
        final File dir = new File(System.getProperty("packs.smoke"), "walk");
        Thread t = new Thread(() -> {
            String result = "failed";
            try {
                new ButtonWalk(new ThreadDriver(dir), full, version).run();
                result = "passed";
            } catch (Throwable e) {
                Log.warn("walk: " + e);
                e.printStackTrace();
            } finally {
                System.out.println("[packs-walk] dev walk " + result + ", quitting");
                final String r = result;
                mc.execute(() -> {
                    Log.info("walk " + r);
                    mc.stop();
                });
            }
        }, "packs-walk");
        t.setDaemon(true);
        t.start();
    }
}
