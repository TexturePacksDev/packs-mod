package gg.texturepacks.mod.legacy;

import gg.texturepacks.mod.core.ApiTarget;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.http.UrlConnectionHttp;
import gg.texturepacks.mod.core.images.ImageIoDecoder;
import gg.texturepacks.mod.core.platform.MinecraftSession;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.legacy.gui.PacksScreen;
import gg.texturepacks.mod.legacy.platform.LegacyGameInfo;
import gg.texturepacks.mod.legacy.platform.LegacyMainThread;
import gg.texturepacks.mod.legacy.platform.LegacySession;
import gg.texturepacks.mod.legacy.platform.LegacyTls;
import gg.texturepacks.mod.legacy.social.Sharing;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;

import java.util.ArrayList;
import java.util.List;

/**
 * Owns the one {@link PacksCore} of the game session (the 1.8.9 twin of the modern PacksClient).
 * It is built on a {@code Packs-Init} worker the first time something needs it (title idle
 * prewarm, opening Packs, joining a world), never at game start and never on the client thread.
 */
public final class LegacyClient {
    private static volatile PacksCore core;
    private static volatile Throwable startError;
    private static volatile long failedAt;
    private static boolean starting;
    private static final List<Runnable> waiting = new ArrayList<Runnable>();
    /** After a failed start, background callers (a world tick) wait this long before trying again. */
    static final long RETRY_MS = 30000L;
    private static final int MAX_WAITING = 32;

    private LegacyClient() {
    }

    /** The core, or null while it is still being built. Never blocks. */
    public static PacksCore coreOrNull() {
        return core;
    }

    public static Throwable startError() {
        return startError;
    }

    /**
     * Starts building the core in the background (once). After a failure it tries again at most
     * every 30 s, so a world tick calling this cannot start a thread (and log an error) per tick.
     */
    public static void start() {
        start(false);
    }

    /** The player opened Packs (or pressed Retry): try again at once, even right after a failure. */
    public static void startNow() {
        start(true);
    }

    private static void start(boolean explicit) {
        synchronized (LegacyClient.class) {
            if (core != null || starting) return;
            if (!explicit && startError != null && System.currentTimeMillis() - failedAt < RETRY_MS) return;
            starting = true;
            startError = null;
        }
        final LegacyGameInfo game = new LegacyGameInfo();
        final MinecraftSession session = session();
        Thread init = new Thread(new Runnable() {
            @Override
            public void run() {
                long begin = System.nanoTime();
                PacksCore built;
                try {
                    // Old Java 8 builds (the launcher's 8u51) lack the Let's Encrypt roots: the core's
                    // own HTTPS connections trust the JVM roots plus the bundled ones.
                    built = new PacksCore(game, session, new LegacyMainThread(),
                            new UrlConnectionHttp(LegacyTls.socketFactory()), new ImageIoDecoder());
                } catch (RuntimeException e) {
                    fail(e);
                    return;
                } catch (Error e) {
                    fail(e);
                    return;
                }
                Log.info("Packs core ready in " + (System.nanoTime() - begin) / 1000000L + " ms on Packs-Init"
                        + (built.target().isFixtures() ? " (fixture mode)" : ""));
                final PacksCore ready = built;
                // /me arriving brings the sharing choices of game and website together (privacy wins).
                ready.auth().addListener(new AuthService.Listener() {
                    @Override
                    public void onAuthState(AuthService.State state) {
                        if (state.phase == AuthService.Phase.SIGNED_IN && state.me != null) Sharing.reconcile(state.me);
                    }
                });
                // A like the server refused is already put back; say so once (the achievement frame).
                ready.likes().addListener(new gg.texturepacks.mod.core.state.Likes.Listener() {
                    @Override
                    public void onLikesChanged() {
                    }

                    @Override
                    public void onLikeFailed(String slug, boolean wanted, gg.texturepacks.mod.core.api.ApiException error) {
                        gg.texturepacks.mod.core.api.dto.ModCard card = ready.recents().card(slug);
                        String title = card != null && card.title != null ? card.title : slug;
                        gg.texturepacks.mod.legacy.gui.Toasts.show(
                                gg.texturepacks.mod.legacy.gui.Ui.tr(wanted ? "packs.like.failed" : "packs.unlike.failed", title),
                                gg.texturepacks.mod.legacy.gui.Ui.tr(error.isOffline() ? "packs.error.offline" : "packs.like.failed.detail"));
                    }
                });
                Minecraft.getMinecraft().addScheduledTask(new Runnable() {
                    @Override
                    public void run() {
                        List<Runnable> run;
                        synchronized (LegacyClient.class) {
                            core = ready;
                            starting = false;
                            run = new ArrayList<Runnable>(waiting);
                            waiting.clear();
                        }
                        for (Runnable r : run) r.run();
                    }
                });
            }
        }, "Packs-Init");
        init.setDaemon(true);
        init.setPriority(Thread.NORM_PRIORITY - 1);
        init.start();
    }

    private static void fail(Throwable e) {
        Log.error("Packs could not start", e);
        failedAt = System.currentTimeMillis();
        startError = e;
        synchronized (LegacyClient.class) {
            starting = false;
        }
    }

    /** In fixture mode, fixture accounts can sign in (-Dpacks.fixtures.account). */
    private static MinecraftSession session() {
        LegacySession game = new LegacySession();
        if (!ApiTarget.fromSystemProperties().isFixtures()) return game;
        // Loaded by name: release jars leave the fixture server out.
        try {
            return (MinecraftSession) Class.forName("gg.texturepacks.mod.core.fixtures.FixtureSession")
                    .getConstructor(MinecraftSession.class).newInstance(game);
        } catch (Throwable t) {
            Log.warn("fixture mode without the fixture classes: " + t);
            return game;
        }
    }

    /** Runs {@code task} on the client thread once the core exists (at once when it already does). */
    public static void whenReady(Runnable task) {
        boolean now;
        synchronized (LegacyClient.class) {
            now = core != null;
            if (!now) {
                // Bounded: screens queue a task on every init while the core is missing.
                if (waiting.size() >= MAX_WAITING) waiting.remove(0);
                waiting.add(task);
            }
        }
        if (now) task.run();
        else start();
    }

    /** Title-idle prewarm: build the core, then warm config, home and the first thumbnails. */
    public static void prewarm() {
        whenReady(new Runnable() {
            @Override
            public void run() {
                core.prewarm();
            }
        });
    }

    public static void openScreen() {
        Minecraft mc = Minecraft.getMinecraft();
        openScreen(mc.currentScreen);
    }

    public static void openScreen(GuiScreen parent) {
        Minecraft.getMinecraft().displayGuiScreen(new PacksScreen(parent));
    }

    public static void shutdown() {
        PacksCore c = core;
        if (c != null) c.shutdown();
    }
}
