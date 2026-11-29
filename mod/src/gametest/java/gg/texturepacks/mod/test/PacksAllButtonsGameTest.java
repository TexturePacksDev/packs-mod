package gg.texturepacks.mod.test;

import gg.texturepacks.mod.dev.walk.ButtonWalk;
import gg.texturepacks.mod.dev.walk.Driver;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * P3: every clickable through real input ({@link ButtonWalk}), driven by the Fabric client gametest
 * context: its test input moves the pointer and presses the game's own button and key numbers
 * through the game's mouse and keyboard handlers. Runs last (after the other classes) with
 * {@code -Ppacks.gametest.only=p3} (or {@code click}).
 */
@SuppressWarnings("UnstableApiUsage")
public class PacksAllButtonsGameTest implements FabricClientGameTest {
    private static final int TIMEOUT = 20 * 30;

    @Override
    public void runTest(ClientGameTestContext context) {
        String only = System.getProperty("packs.gametest.only");
        if (only != null && !only.isEmpty() && !only.contains("p3") && !only.contains("click")) return;
        context.waitForScreen(TitleScreen.class);
        String mc = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
        String shots = System.getProperty("packs.shots");
        Path out = shots == null ? null : Paths.get(shots);
        GameTestDriver driver = new GameTestDriver(context, out, mc);
        try {
            new ButtonWalk(driver, true, mc + " fabric").run();
        } finally {
            driver.closeWorld();
            context.setScreen(TitleScreen::new);
        }
    }

    private static final class GameTestDriver implements Driver {
        private final ClientGameTestContext context;
        private final Path out;
        private final String mc;
        private TestSingleplayerContext world;

        GameTestDriver(ClientGameTestContext context, Path out, String mc) {
            this.context = context;
            this.out = out;
            this.mc = mc;
        }

        @Override
        public void run(Consumer<Minecraft> task) {
            context.runOnClient(task::accept);
        }

        @Override
        public <T> T get(Function<Minecraft, T> task) {
            return context.computeOnClient(task::apply);
        }

        @Override
        public void ticks(int n) {
            context.waitTicks(n);
        }

        @Override
        public void until(Predicate<Minecraft> condition, String what) {
            try {
                context.waitFor(condition, TIMEOUT);
            } catch (AssertionError | RuntimeException e) {
                throw new AssertionError("timed out waiting for " + what, e);
            }
        }

        @Override
        public void cursor(double x, double y) {
            context.getInput().setCursorPos(x, y);
        }

        @Override
        public void mouse(int button) {
            context.getInput().pressMouse(button);
        }

        @Override
        public void key(int key) {
            context.getInput().pressKey(key);
        }

        @Override
        public void type(String text) {
            context.getInput().typeChars(text);
        }

        @Override
        public void openWorld() {
            world = context.worldBuilder().create();
            //? if >=26.2 {
            world.getConnection().waitForChunksRender();
            //?} elif >=26.1 {
            /*world.getClientLevel().waitForChunksRender();
            *///?} else {
            /*world.getClientWorld().waitForChunksRender();
            *///?}
        }

        @Override
        public void closeWorld() {
            if (world == null) return;
            context.setScreen(() -> null);
            world.close();
            world = null;
        }

        @Override
        public void shot(String name) {
            TestScreenshotOptions options = TestScreenshotOptions.of(mc + "-p3-" + name).disableCounterPrefix();
            if (out != null) options = options.withDestinationDir(out);
            context.takeScreenshot(options);
        }
    }
}
