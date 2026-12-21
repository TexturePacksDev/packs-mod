package gg.texturepacks.mod.ornithe;

import gg.texturepacks.mod.core.ApiTarget;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.http.UrlConnectionHttp;
import gg.texturepacks.mod.core.images.ImageIoDecoder;
import gg.texturepacks.mod.core.platform.MinecraftSession;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.ornithe.gui.PacksScreen;
import gg.texturepacks.mod.ornithe.gui.Toasts;
import gg.texturepacks.mod.ornithe.gui.Ui;
import gg.texturepacks.mod.ornithe.platform.OrnitheGameInfo;
import gg.texturepacks.mod.ornithe.platform.OrnitheMainThread;
import gg.texturepacks.mod.ornithe.platform.OrnitheSession;
import gg.texturepacks.mod.ornithe.platform.OrnitheTls;
import gg.texturepacks.mod.ornithe.social.Sharing;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;

import java.util.ArrayList;
import java.util.List;

/**
 * Owns the single {@link PacksCore} of the Ornithe 1.8.9 session. Built lazily on a {@code
 * Packs-Init} worker thread on first use, never at startup and never on the client thread.
 */
public final class OrnitheClient {
    private static volatile PacksCore core;
    private static volatile Throwable startError;
    private static volatile long failedAt;
    private static boolean starting;
    private static final List<Runnable> waiting = new ArrayList<Runnable>();
    static final long RETRY_MS = 30000L;
    private static final int MAX_WAITING = 32;

    private OrnitheClient() {
    }

    public static PacksCore coreOrNull() {
        return core;
    }

    public static Throwable startError() {
        return startError;
    }

    public static void start() {
        start(false);
    }

    public static void startNow() {
        start(true);
    }

    private static void start(boolean explicit) {
        synchronized (OrnitheClient.class) {
            if (core != null || starting) return;
            if (!explicit && startError != null && System.currentTimeMillis() - failedAt < RETRY_MS) return;
            starting = true;
            startError = null;
        }
        final OrnitheGameInfo game = new OrnitheGameInfo();
        final MinecraftSession session = session();
        Thread init = new Thread(new Runnable() {
            @Override
            public void run() {
                long begin = System.nanoTime();
                PacksCore built;
                try {
                    built = new PacksCore(game, session, new OrnitheMainThread(),
                            new UrlConnectionHttp(OrnitheTls.socketFactory()), new ImageIoDecoder());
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
                ready.auth().addListener(new AuthService.Listener() {
                    @Override
                    public void onAuthState(AuthService.State state) {
                        if (state.phase == AuthService.Phase.SIGNED_IN && state.me != null) Sharing.reconcile(state.me);
                    }
                });
                ready.likes().addListener(new gg.texturepacks.mod.core.state.Likes.Listener() {
                    @Override
                    public void onLikesChanged() {
                    }

                    @Override
                    public void onLikeFailed(String slug, boolean wanted, gg.texturepacks.mod.core.api.ApiException error) {
                        gg.texturepacks.mod.core.api.dto.ModCard card = ready.recents().card(slug);
                        String title = card != null && card.title != null ? card.title : slug;
                        Toasts.show(
                                Ui.tr(wanted ? "packs.like.failed" : "packs.unlike.failed", title),
                                Ui.tr(error.isOffline() ? "packs.error.offline" : "packs.like.failed.detail"));
                    }
                });
                Minecraft.getInstance().executeTask(new Runnable() {
                    @Override
                    public void run() {
                        List<Runnable> run;
                        synchronized (OrnitheClient.class) {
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
        synchronized (OrnitheClient.class) {
            starting = false;
            waiting.clear();
        }
    }

    private static MinecraftSession session() {
        OrnitheSession game = new OrnitheSession();
        if (!ApiTarget.fromSystemProperties().isFixtures()) return game;
        try {
            return (MinecraftSession) Class.forName("gg.texturepacks.mod.core.fixtures.FixtureSession")
                    .getConstructor(MinecraftSession.class).newInstance(game);
        } catch (Throwable t) {
            Log.warn("fixture mode without the fixture classes: " + t);
            return game;
        }
    }

    public static void whenReady(Runnable task) {
        boolean now;
        synchronized (OrnitheClient.class) {
            now = core != null;
            if (!now) {
                if (waiting.size() >= MAX_WAITING) waiting.remove(0);
                waiting.add(task);
            }
        }
        if (now) task.run();
        else start();
    }

    public static void prewarm() {
        whenReady(new Runnable() {
            @Override
            public void run() {
                core.prewarm();
            }
        });
    }

    public static void openScreen() {
        Minecraft mc = Minecraft.getInstance();
        openScreen(mc.screen);
    }

    public static void openScreen(Screen parent) {
        Minecraft.getInstance().openScreen(new PacksScreen(parent));
    }

    public static void shutdown() {
        PacksCore c = core;
        if (c != null) c.shutdown();
    }
}
