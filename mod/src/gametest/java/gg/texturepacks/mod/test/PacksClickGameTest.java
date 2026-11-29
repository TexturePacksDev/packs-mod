package gg.texturepacks.mod.test;

import com.mojang.blaze3d.platform.InputConstants;
import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.fixtures.FixtureSession;
import gg.texturepacks.mod.get.GetFlow;
import gg.texturepacks.mod.get.SignIn;
import gg.texturepacks.mod.gui.LinkScreen;
import gg.texturepacks.mod.gui.PacksScreen;
import gg.texturepacks.mod.gui.PacksSettingsScreen;
import gg.texturepacks.mod.gui.QuickSwitcher;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.WhatPacksSendsScreen;
import gg.texturepacks.mod.gui.compat.Mc;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import gg.texturepacks.mod.gui.discover.DiscoverState;
import gg.texturepacks.mod.gui.pack.PackScreen;
import gg.texturepacks.mod.gui.pack.RecolorScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.TabButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A Discover card and See all with a real mouse click at GUI 3, on the title screen and in a world
 * (the pointer moves there and the game's own left button is pressed through its mouse handler;
 * 26.3 numbers the left button 1, SDL, earlier versions 0, GLFW). The walk over every control is
 * {@link PacksAllButtonsGameTest}.
 */
@SuppressWarnings("UnstableApiUsage")
public class PacksClickGameTest implements FabricClientGameTest {
    private static final int TIMEOUT = 20 * 60;
    private static final String DEWIER = "dewier-140k";
    private static final String RECOLOR_PACK = "dewier-100k";

    private final List<String> failures = new ArrayList<>();
    private final List<String> opened = new ArrayList<>();
    private int clicks;
    private String mc;

    @Override
    public void runTest(ClientGameTestContext context) {
        String only = System.getProperty("packs.gametest.only");
        if (only != null && !only.isEmpty() && !only.contains("click")) return;
        context.waitForScreen(TitleScreen.class);
        mc = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
        context.waitFor(client -> PacksClient.coreOrNull() != null, TIMEOUT);
        context.runOnClient(client -> setGuiScale(client, 3));
        round(context, "title", () -> new PacksScreen(new TitleScreen()));
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            waitChunks(world);
            round(context, "world", () -> new PacksScreen(null));
            context.setScreen(() -> null);
        }
        DiscoverState.reset();
        context.setScreen(TitleScreen::new);
        System.out.println("Packs click checks passed");
        // The button walk over every control moved to PacksAllButtonsGameTest (P3, dev/walk/ButtonWalk).
    }

    private static void waitChunks(TestSingleplayerContext world) {
        //? if >=26.2 {
        world.getConnection().waitForChunksRender();
        //?} elif >=26.1 {
        /*world.getClientLevel().waitForChunksRender();
        *///?} else {
        /*world.getClientWorld().waitForChunksRender();
        *///?}
    }

    private static void round(ClientGameTestContext context, String where, Supplier<Screen> make) {
        open(context, make);
        int[] card = context.computeOnClient(c -> ((PacksScreen) Screens.current(c)).discover().panel().firstItemForTest(true));
        click(context, card);
        check(context.computeOnClient(c -> Screens.current(c) instanceof PackScreen),
                where + ": a click on the first card " + Arrays.toString(card) + " opens its page");
        open(context, make);
        int[] seeAll = context.computeOnClient(c -> ((PacksScreen) Screens.current(c)).discover().panel().firstItemForTest(false));
        click(context, seeAll);
        check(context.computeOnClient(c -> DiscoverState.resultsMode()),
                where + ": a click on See all " + Arrays.toString(seeAll) + " shows the results");
        DiscoverState.reset();
    }

    private static void open(ClientGameTestContext context, Supplier<Screen> make) {
        DiscoverState.reset();
        context.setScreen(make::get);
        context.waitFor(c -> Screens.current(c) instanceof PacksScreen s && s.isSettled(), TIMEOUT);
        context.waitTicks(5);
    }

    private static void click(ClientGameTestContext context, int[] r) {
        check(r != null, "the item to click is laid out");
        double scale = context.computeOnClient(c -> c.getWindow().getGuiScale());
        context.getInput().setCursorPos((r[0] + r[2] / 2.0) * scale, (r[1] + Math.min(r[3], 30) / 2.0) * scale);
        context.waitTicks(2);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(5);
    }

    private static void setGuiScale(Minecraft client, int scale) {
        client.options.guiScale().set(scale);
        //? if >=26.1 {
        client.resizeGui();
        //?} else {
        /*client.resizeDisplay();
        *///?}
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("FAIL " + what);
        System.out.println("PASS " + what);
    }
}
