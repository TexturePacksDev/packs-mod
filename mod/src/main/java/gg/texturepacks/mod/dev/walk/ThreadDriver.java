package gg.texturepacks.mod.dev.walk;

import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.gui.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

import java.io.File;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Drives the button walk from a plain dev run (builds without Fabric's client gametest API):
 * the walk runs on its own thread, hands work to the client thread and counts client ticks, which
 * {@link DevWalk#tick} advances at the end of each one. Input goes through {@link RealInput}.
 * The pointer events reach the game like the window's own; a person moving the real mouse over the
 * window during the run would add events of their own. Development only.
 */
final class ThreadDriver implements Driver {
    static final AtomicLong TICKS = new AtomicLong();
    private static final int TIMEOUT_TICKS = 20 * 30;

    private final File dir;
    private boolean inWorld;

    ThreadDriver(File dir) {
        this.dir = dir;
    }

    @Override
    public void run(Consumer<Minecraft> task) {
        Minecraft mc = Minecraft.getInstance();
        try {
            mc.submit(() -> task.accept(mc)).join();
        } catch (CompletionException e) {
            throw rethrow(e.getCause());
        }
    }

    @Override
    public <T> T get(Function<Minecraft, T> task) {
        Minecraft mc = Minecraft.getInstance();
        try {
            return mc.submit(() -> task.apply(mc)).join();
        } catch (CompletionException e) {
            throw rethrow(e.getCause());
        }
    }

    private static RuntimeException rethrow(Throwable t) {
        if (t instanceof RuntimeException) return (RuntimeException) t;
        if (t instanceof Error) throw (Error) t;
        return new IllegalStateException(t);
    }

    @Override
    public void ticks(int n) {
        long until = TICKS.get() + n;
        while (TICKS.get() < until) sleep();
    }

    @Override
    public void until(Predicate<Minecraft> condition, String what) {
        long start = TICKS.get();
        while (!get(condition::test)) {
            if (TICKS.get() - start > TIMEOUT_TICKS) throw new AssertionError("timed out waiting for " + what);
            ticks(1);
        }
    }

    @Override
    public void cursor(double x, double y) {
        run(mc -> RealInput.move(mc, x, y));
    }

    @Override
    public void mouse(int button) {
        run(mc -> RealInput.button(mc, button, true));
        ticks(1);
        run(mc -> RealInput.button(mc, button, false));
    }

    @Override
    public void key(int key) {
        run(mc -> RealInput.key(mc, key, true));
        ticks(1);
        run(mc -> RealInput.key(mc, key, false));
    }

    @Override
    public void type(String text) {
        for (int i = 0; i < text.length(); i++) {
            final int c = text.charAt(i);
            run(mc -> RealInput.type(mc, c));
        }
        ticks(1);
    }

    @Override
    public void openWorld() {
        run(mc -> {
            Screens.set(mc, null);
            gg.texturepacks.mod.dev.DevSmoke.createWorld(mc);
        });
        long start = TICKS.get();
        while (!get(mc -> mc.level != null && mc.player != null && Screens.current(mc) == null && !Screens.hasOverlay(mc))) {
            if (TICKS.get() - start > 20 * 120) throw new AssertionError("timed out waiting for the world");
            ticks(1);
        }
        ticks(60);
        inWorld = true;
    }

    /**
     * Not on dev runs: leaving a world differs per version (and 1.21.6+ waits on the integrated
     * server); the walk does the world last and the game quits after it.
     */
    @Override
    public void closeWorld() {
        Log.info("walk: the world stays open until the game quits");
    }

    @Override
    public void shot(String name) {
        dir.mkdirs();
        run(mc -> {
            //? if >=26.2 {
            Screenshot.grab(dir, name + ".png", mc.gameRenderer.mainRenderTarget(), 1, message -> {
            });
            //?} elif >=1.21.6 {
            /*Screenshot.grab(dir, name + ".png", mc.getMainRenderTarget(), 1, message -> {
            });
            *///?} else {
            /*Screenshot.grab(dir, name + ".png", mc.getMainRenderTarget(), message -> {
            });
            *///?}
        });
        ticks(2);
    }

    private static void sleep() {
        try {
            Thread.sleep(5);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
