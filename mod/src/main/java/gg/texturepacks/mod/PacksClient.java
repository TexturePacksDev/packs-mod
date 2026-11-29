package gg.texturepacks.mod;

import gg.texturepacks.mod.core.ApiTarget;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.platform.MinecraftSession;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.gui.PacksScreen;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.platform.ClientMainThread;
import gg.texturepacks.mod.platform.ModGameInfo;
import gg.texturepacks.mod.platform.GameSession;
import gg.texturepacks.mod.platform.HttpClientHttp;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import java.util.ArrayList;
import java.util.List;

/**
 * Owns the one {@link PacksCore} of the game session. It is built on a worker thread
 * ({@code Packs-Init}) the first time something needs it (the title-idle prewarm or opening a
 * Packs screen), never at game start and never on the render thread: building it reads the small
 * state files. Screens paint their loading state until {@link #whenReady} runs.
 */
public final class PacksClient {
    private static volatile PacksCore core;
    private static volatile Throwable startError;
    private static boolean starting;
    private static final List<Runnable> waiting = new ArrayList<Runnable>();

    private PacksClient() {
    }

    /** The core, or null while it is still being built. Never blocks. */
    public static PacksCore coreOrNull() {
        return core;
    }

    /** Why the core could not be built (screens show an error with Retry), or null. */
    public static Throwable startError() {
        return startError;
    }

    /** Starts building the core in the background (once; again after a failure). */
    public static void start() {
        synchronized (PacksClient.class) {
            if (core != null || starting) return;
            starting = true;
            startError = null;
        }
        final ModGameInfo game = new ModGameInfo();
        Thread init = new Thread(() -> {
            long begin = System.nanoTime();
            PacksCore built;
            try {
                // ABGR from the decoder: the swizzle runs on the decode threads, the render thread only copies.
                built = new PacksCore(game, session(), new ClientMainThread(), new HttpClientHttp(),
                        new gg.texturepacks.mod.core.images.ImageIoDecoder(true));
            } catch (RuntimeException | Error e) {
                Log.error("Packs could not start", e);
                startError = e;
                synchronized (PacksClient.class) {
                    starting = false;
                }
                return;
            }
            Log.info("Packs core ready in " + (System.nanoTime() - begin) / 1_000_000 + " ms on Packs-Init"
                    + (built.target().isFixtures() ? " (fixture mode)" : ""));
            final PacksCore ready = built;
            // /me arriving brings the sharing choices of game and website together (privacy wins).
            ready.auth().addListener(state -> {
                if (state.phase == gg.texturepacks.mod.core.auth.AuthService.Phase.SIGNED_IN && state.me != null) {
                    gg.texturepacks.mod.social.Sharing.reconcile(state.me);
                }
            });
            // A like the server refused is already put back; say so once.
            ready.likes().addListener(new gg.texturepacks.mod.core.state.Likes.Listener() {
                @Override
                public void onLikesChanged() {
                }

                @Override
                public void onLikeFailed(String slug, boolean wanted, gg.texturepacks.mod.core.api.ApiException error) {
                    gg.texturepacks.mod.core.api.dto.ModCard card = ready.recents().card(slug);
                    String title = card != null && card.title != null ? card.title : slug;
                    gg.texturepacks.mod.gui.compat.Mc.toast(
                            net.minecraft.network.chat.Component.translatable(wanted ? "packs.like.failed" : "packs.unlike.failed", title),
                            net.minecraft.network.chat.Component.translatable(error.isOffline() ? "packs.error.offline" : "packs.like.failed.detail"));
                }
            });
            Minecraft.getInstance().execute(() -> {
                List<Runnable> run;
                synchronized (PacksClient.class) {
                    core = ready;
                    starting = false;
                    run = new ArrayList<Runnable>(waiting);
                    waiting.clear();
                }
                for (Runnable r : run) r.run();
            });
        }, "Packs-Init");
        init.setDaemon(true);
        init.setPriority(Thread.NORM_PRIORITY - 1);
        init.start();
    }

    /**
     * The game's account; in fixture mode wrapped so fixture accounts can sign in
     * ({@code -Dpacks.fixtures.account}, see FixtureSession). The dev session is offline either way.
     */
    private static MinecraftSession session() {
        GameSession game = new GameSession();
        if (!ApiTarget.fromSystemProperties().isFixtures()) return game;
        try {
            // A development class (release jars leave the fixtures out): loaded by name.
            Class<?> type = Class.forName("gg.texturepacks.mod.core.fixtures.FixtureSession");
            return (MinecraftSession) type.getConstructor(MinecraftSession.class).newInstance(game);
        } catch (ReflectiveOperationException | LinkageError e) {
            return game;
        }
    }

    /** Runs {@code task} on the main thread once the core exists (at once when it already does). */
    public static void whenReady(Runnable task) {
        boolean now;
        synchronized (PacksClient.class) {
            now = core != null;
            if (!now) waiting.add(task);
        }
        if (now) task.run();
        else start();
    }

    /** Title-idle prewarm: build the core, then warm config, home and the first thumbnails. */
    public static void prewarm() {
        whenReady(() -> core.prewarm());
    }

    /** Opens the Packs screen over whatever is showing. */
    public static void openScreen() {
        Minecraft mc = Minecraft.getInstance();
        openScreen(Screens.current(mc));
    }

    public static void openScreen(Screen parent) {
        Screens.set(Minecraft.getInstance(), new PacksScreen(parent));
    }

    public static void shutdown() {
        PacksCore c = core;
        if (c != null) c.shutdown();
    }
}
