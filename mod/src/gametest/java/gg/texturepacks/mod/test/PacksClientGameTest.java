package gg.texturepacks.mod.test;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.gui.FiltersScreen;
import gg.texturepacks.mod.gui.PacksScreen;
import gg.texturepacks.mod.gui.PacksSettingsScreen;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.discover.DiscoverState;
import gg.texturepacks.mod.gui.pack.PackScreen;
import gg.texturepacks.mod.gui.tex.Textures;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.InputConstants;
import gg.texturepacks.mod.core.api.dto.Catalog;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.achievement.StatsScreen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Screenshot harness in fixture mode ({@code -Dpacks.api=fixtures:<repo>/fixtures}, set by the
 * clientGameTest run config). At GUI scale 2 and 3 on a 1920x1080 window, then 1280x720 at
 * scale 2: the title screen with the Packs icon, the Resource Packs screen with Browse Packs,
 * Discover home, search results, the Filters popup, two pack pages and the other tabs; vanilla
 * reference screens (Create World on the title screen, Statistics in a world) and Discover over
 * a world. Screens are captured once their data and images settled.
 * Output: {@code -Dpacks.shots=<dir>} when given, else build/run/clientGameTest/screenshots/.
 */
@SuppressWarnings("UnstableApiUsage")
public class PacksClientGameTest implements FabricClientGameTest {
    private static final String[] TABS = {"discover", "library", "players", "account"};
    private static final String PACK_A = "flxme-50k";
    private static final String PACK_B = "dewier-140k";
    private static final int TIMEOUT = 20 * 60;

    private String mc;
    private Path out;

    @Override
    public void runTest(ClientGameTestContext context) {
        String only = System.getProperty("packs.gametest.only");
        if (only != null && !only.isEmpty() && !only.contains("m1")) return;
        context.waitForScreen(TitleScreen.class);
        mc = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
        String dir = System.getProperty("packs.shots");
        out = dir == null || dir.isEmpty() ? null : Paths.get(dir);

        // The title screen sits idle: the prewarm builds the core and warms home and thumbnails.
        context.waitFor(client -> PacksClient.coreOrNull() != null, TIMEOUT);
        context.waitTicks(40);
        PacksCore core = PacksClient.coreOrNull();
        int fmt = core.game().packFormat();
        ModCard cardA;
        try {
            cardA = core.api().pack(PACK_A, fmt).card;
        } catch (Exception e) {
            throw new AssertionError("fixture pack missing: " + PACK_A, e);
        }
        ModCard cardB;
        try {
            cardB = core.api().pack(PACK_B, fmt).card;
        } catch (Exception e) {
            throw new AssertionError("fixture pack missing: " + PACK_B, e);
        }

        context.runOnClient(client -> setGuiScale(client, 2));
        behaviourChecks(context);

        for (int scale : new int[]{2, 3}) {
            capture(context, "gui" + scale, scale, cardA, cardB, true);
        }

        // Vanilla reference on the title screen: Create World (tabs, header band, separators).
        context.runOnClient(client -> setGuiScale(client, 2));
        //? if >=1.21.9 {
        context.runOnClient(client -> CreateWorldScreen.openFresh(client, () -> Screens.set(client, new TitleScreen())));
        //?} else {
        /*context.runOnClient(client -> CreateWorldScreen.openFresh(client, new TitleScreen()));
        *///?}
        context.waitForScreen(CreateWorldScreen.class);
        context.waitTicks(5);
        shot(context, "gui2-vanilla-create-world");
        context.setScreen(TitleScreen::new);

        // A smaller window: 1280x720 at scale 2 (640x360 of GUI space).
        context.getInput().resizeWindow(1280, 720);
        context.waitTicks(5);
        capture(context, "1280x720-gui2", 2, cardA, cardB, false);
        context.getInput().resizeWindow(1920, 1080);
        context.waitTicks(5);

        // Over a world: the in-world background, blur and separators as this version draws them,
        // next to vanilla's own in-world tab screen (Statistics).
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            //? if >=26.2 {
            world.getConnection().waitForChunksRender();
            //?} elif >=26.1 {
            /*world.getClientLevel().waitForChunksRender();
            *///?} else {
            /*world.getClientWorld().waitForChunksRender();
            *///?}
            context.runOnClient(client -> setGuiScale(client, 2));
            context.runOnClient(client -> DiscoverState.reset());
            context.setScreen(() -> new PacksScreen(null));
            waitSettled(context);
            shot(context, "gui2-world-discover");
            context.runOnClient(client -> ((PacksScreen) Screens.current(client)).openPack(cardA));
            waitPack(context);
            shot(context, "gui2-world-pack-" + PACK_A);
            context.setScreen(() -> new StatsScreen(null, Minecraft.getInstance().player.getStats()));
            context.waitTicks(20);
            shot(context, "gui2-world-vanilla-statistics");
            context.setScreen(() -> null);
        }
    }

    /**
     * The review's behaviour points, checked in the running game (failures fail the test):
     * one Done button after data refreshes, keyboard tab switching, keyboard card navigation,
     * infinite scroll, Esc going back one level, and remembered query and results.
     */
    private void behaviourChecks(ClientGameTestContext context) {
        context.runOnClient(client -> DiscoverState.reset());
        // The local Recently viewed row would come first: start without it (keyboard checks below).
        context.runOnClient(client -> PacksClient.coreOrNull().recents().clear());
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        waitSettled(context);
        context.waitTicks(20); // a revalidation may deliver again: the widgets must not multiply
        long done = context.computeOnClient(client -> Screens.current(client).children().stream()
                .filter(w -> w instanceof Button b && b.getMessage().equals(CommonComponents.GUI_DONE)).count());
        check(done == 1, "exactly one Done button after data refreshes, found " + done);

        // Ctrl+Tab and Ctrl+Shift+Tab switch tabs from anywhere (the tab bar gets keys first).
        // Fabric's test input sends key events without modifiers, so these two go straight to
        // the screen's keyPressed, the same entry point the keyboard handler calls.
        TestCompat.ctrlTab(context, false);
        int tab = context.computeOnClient(client -> ((PacksScreen) Screens.current(client)).selectedTab());
        check(tab == 1, "Ctrl+Tab selects the next tab, got " + tab);
        TestCompat.ctrlTab(context, true);
        tab = context.computeOnClient(client -> ((PacksScreen) Screens.current(client)).selectedTab());
        check(tab == 0, "Ctrl+Shift+Tab goes back, got " + tab);

        // Arrow keys move between cards inside the panel and Enter opens the focused pack.
        String expected = context.computeOnClient(client -> {
            PacksScreen screen = (PacksScreen) Screens.current(client);
            Catalog.Home home = screen.discover().home();
            screen.setFocused(screen.discover().panel());
            return home.sections.get(0).items.get(1).slug;
        });
        context.waitTicks(1);
        context.getInput().pressKey(InputConstants.KEY_RIGHT); // focus starts on the first card

        context.getInput().pressKey(InputConstants.KEY_RETURN);
        context.waitFor(client -> Screens.current(client) instanceof PackScreen, TIMEOUT);
        String opened = context.computeOnClient(client -> ((PackScreen) Screens.current(client)).card().slug);
        check(expected.equals(opened), "Right, Enter opens the second card " + expected + ", opened " + opened);
        context.getInput().pressKey(InputConstants.KEY_ESCAPE);
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);

        // See all, then scroll to the end: the next page loads (24 per page, 60 fixture packs).
        context.runOnClient(client -> {
            PacksScreen screen = (PacksScreen) Screens.current(client);
            screen.discover().seeAll(screen.discover().home().sections.get(0));
        });
        waitSettled(context);
        for (int i = 0; i < 3; i++) {
            context.runOnClient(client -> ((PacksScreen) Screens.current(client)).discover().panel().scrollToEnd());
            context.waitTicks(10);
        }
        int loaded = context.computeOnClient(client -> DiscoverState.results.items.size());
        check(loaded > 24, "infinite scroll loads more than the first page, has " + loaded);

        // Esc goes back one level: results to home, the screen stays open.
        context.runOnClient(client -> Screens.current(client).setFocused(null));
        context.getInput().pressKey(InputConstants.KEY_ESCAPE);
        context.waitTicks(2);
        boolean stillOpen = context.computeOnClient(client -> Screens.current(client) instanceof PacksScreen);
        check(stillOpen && !DiscoverState.resultsMode(), "Esc leaves the results before closing");

        // Query and results are remembered when the screen is opened again.
        context.runOnClient(client -> {
            PacksScreen screen = (PacksScreen) Screens.current(client);
            screen.discover().searchBox().setValue("flxme");
            screen.discover().searchNow();
        });
        waitSettled(context);
        context.setScreen(TitleScreen::new);
        context.waitTicks(2);
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        waitSettled(context);
        String remembered = context.computeOnClient(client -> ((PacksScreen) Screens.current(client)).discover().searchBox().getValue());
        check("flxme".equals(remembered) && DiscoverState.resultsMode(), "query remembered on reopen, got '" + remembered + "'");
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(TitleScreen::new);

        // Entry points: the Packs key on the title screen, the title icon, Browse Packs.
        context.waitTicks(5);
        context.getInput().pressKey(InputConstants.KEY_B);
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, 40);
        check(true, "the Packs key opens Packs from the title screen");
        context.setScreen(TitleScreen::new);
        context.waitTicks(5);
        context.clickScreenButton("Packs");
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, 40);
        check(true, "the title screen icon opens Packs");
        context.setScreen(() -> new PackSelectionScreen(Minecraft.getInstance().getResourcePackRepository(), repo -> {
        }, Minecraft.getInstance().getResourcePackDirectory(), Component.translatable("resourcePack.title")));
        context.waitTicks(5);
        context.clickScreenButton("Browse Packs");
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, 40);
        check(true, "Browse Packs in the Resource Packs screen opens Packs");
        context.setScreen(() -> new PacksSettingsScreen(new TitleScreen()));
        context.waitTicks(5);
        shot(context, "gui2-settings");
        context.setScreen(TitleScreen::new);
        System.out.println("[packs-gametest] behaviour checks passed on " + mc);
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        System.out.println("[packs-gametest] PASS " + what);
    }

    private void capture(ClientGameTestContext context, String prefix, int scale, ModCard cardA, ModCard cardB, boolean tabs) {
        context.runOnClient(client -> setGuiScale(client, scale));

        context.setScreen(TitleScreen::new);
        context.waitTicks(10);
        shot(context, prefix + "-title");

        context.setScreen(() -> new PackSelectionScreen(Minecraft.getInstance().getResourcePackRepository(), repo -> {
        }, Minecraft.getInstance().getResourcePackDirectory(), Component.translatable("resourcePack.title")));
        context.waitTicks(10);
        shot(context, prefix + "-resource-packs");

        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        waitSettled(context);
        shot(context, prefix + "-discover-home");

        context.runOnClient(client -> {
            PacksScreen screen = (PacksScreen) Screens.current(client);
            screen.discover().searchBox().setValue("dewier");
            screen.discover().searchNow();
        });
        waitSettled(context);
        shot(context, prefix + "-discover-search");

        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).openFilters());
        context.waitFor(client -> Screens.current(client) instanceof FiltersScreen, TIMEOUT);
        waitImages(context);
        shot(context, prefix + "-filters");
        context.runOnClient(client -> Screens.current(client).onClose());
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);

        for (ModCard card : new ModCard[]{cardA, cardB}) {
            context.runOnClient(client -> ((PacksScreen) Screens.current(client)).openPack(card));
            waitPack(context);
            shot(context, prefix + "-pack-" + card.slug);
            context.runOnClient(client -> Screens.current(client).onClose());
            context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        }

        if (tabs) {
            for (int tab = 1; tab < TABS.length; tab++) {
                int index = tab;
                context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(index));
                context.waitTicks(3);
                shot(context, prefix + "-" + TABS[tab]);
            }
            context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(0));
        }
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(TitleScreen::new);
    }

    /** Discover has its data, and every image it asked for is uploaded. */
    private static void waitSettled(ClientGameTestContext context) {
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen screen && screen.isSettled(), TIMEOUT);
        waitImages(context);
    }

    private static void waitPack(ClientGameTestContext context) {
        context.waitFor(client -> Screens.current(client) instanceof PackScreen, TIMEOUT);
        context.waitTicks(4);
        waitImages(context);
    }

    /** No image job in the core and no upload waiting, twice in a row (new requests start while drawing). */
    private static void waitImages(ClientGameTestContext context) {
        for (int round = 0; round < 2; round++) {
            context.waitTicks(3);
            context.waitFor(client -> {
                PacksCore core = PacksClient.coreOrNull();
                return core != null && core.images().pendingJobs() == 0 && Textures.get().queuedUploads() == 0;
            }, TIMEOUT);
        }
        context.waitTicks(6); // past the 120 ms fade
    }

    private void shot(ClientGameTestContext context, String name) {
        TestScreenshotOptions options = TestScreenshotOptions.of(mc + "-" + name).disableCounterPrefix();
        if (out != null) options = options.withDestinationDir(out);
        context.takeScreenshot(options);
    }

    private static void setGuiScale(Minecraft client, int scale) {
        client.options.guiScale().set(scale);
        //? if >=26.1 {
        client.resizeGui();
        //?} else {
        /*client.resizeDisplay();
        *///?}
    }

    @SuppressWarnings("unused")
    private static Screen current(Minecraft client) {
        return Screens.current(client);
    }
}
