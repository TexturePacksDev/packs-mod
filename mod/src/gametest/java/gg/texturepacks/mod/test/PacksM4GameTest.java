package gg.texturepacks.mod.test;

import com.mojang.authlib.GameProfile;
import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.apply.RepositoryHook;
import gg.texturepacks.mod.apply.SeeThroughGuard;
import gg.texturepacks.mod.apply.ServerProfiles;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.fixtures.FixtureHttp;
import gg.texturepacks.mod.core.fixtures.FixtureSession;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.install.LibraryScan;
import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.get.GetFlow;
import gg.texturepacks.mod.get.Prepare;
import gg.texturepacks.mod.gui.Diagnostics;
import gg.texturepacks.mod.gui.Drops;
import gg.texturepacks.mod.gui.FiltersScreen;
import gg.texturepacks.mod.gui.LinkScreen;
import gg.texturepacks.mod.gui.PacksScreen;
import gg.texturepacks.mod.gui.PacksSettingsScreen;
import gg.texturepacks.mod.gui.QuickSwitcher;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.WhatPacksSendsScreen;
import gg.texturepacks.mod.gui.compat.FrameProbe;
import gg.texturepacks.mod.gui.compat.Widgets;
import gg.texturepacks.mod.gui.discover.DiscoverState;
import gg.texturepacks.mod.gui.discover.Sections;
import gg.texturepacks.mod.gui.pack.PackScreen;
import gg.texturepacks.mod.gui.pack.RecolorScreen;
import gg.texturepacks.mod.gui.players.PlayersPanel;
import gg.texturepacks.mod.gui.tex.Textures;
import gg.texturepacks.mod.safety.Hooks;
import gg.texturepacks.mod.safety.SafeMode;
import gg.texturepacks.mod.social.LookAtCard;
import gg.texturepacks.mod.social.Sharing;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.narration.NarrationThunk;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.network.chat.Component;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * M4 in the running game, fixture mode. First the M3 review points that need the game (the
 * recolor popup stays open on a colour got before, a stub card page offers Update once the
 * details arrive, a recolor is not the plain pack, the Players tab fetches the full card and
 * words failures like the pack page, anonymous lookups carry no install id, the mixin handlers
 * really run), then the QoL list (likes and recently viewed, drag and drop, the see-through
 * warning, Copy diagnostics, safe mode, offline mode, server profiles, the quick switcher), the
 * narration of the main widgets, the speed measurements (Discover with 60 cards, Get with 200
 * packs in the folder) and the layout pass: every screen at GUI scale 1 and 4 and at 854x480 GUI
 * 2, each checked for overlapping or clipped widgets. Failures fail the run.
 */
@SuppressWarnings("UnstableApiUsage")
public class PacksM4GameTest implements FabricClientGameTest {
    private static final int TIMEOUT = 20 * 60;
    private static final String DEWIER = "dewier-140k";
    private static final String BARE = "bare-bones";
    private static final UUID ENTHUSIAST = UUID.fromString("0a1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f11");
    private static final UUID MEMBER = UUID.fromString("0b1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f12");
    private static final UUID QUIET = UUID.fromString("0c1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f13");
    private static final UUID STRANGER = UUID.fromString("0d1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f14");

    private String mc;
    private Path out;
    private final List<String> timings = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext context) {
        String only = System.getProperty("packs.gametest.only");
        boolean all = only == null || only.isEmpty();
        boolean m4 = all || only.contains("m4");
        // M5: the M4 review points that need the game (-Ppacks.gametest.only=m5 runs only these).
        boolean m5 = all || only.contains("m5");
        if (!m4 && !m5) return;
        context.waitForScreen(TitleScreen.class);
        mc = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
        String dir = System.getProperty("packs.shots");
        out = dir == null || dir.isEmpty() ? null : Paths.get(dir);
        context.waitFor(client -> PacksClient.coreOrNull() != null, TIMEOUT);
        context.runOnClient(client -> setGuiScale(client, 2));
        cleanState(context);
        PacksCore core = PacksClient.coreOrNull();
        int fmt = core.game().packFormat();
        ModCard dewier = card(core, DEWIER, fmt);
        ModCard bare = card(core, BARE, fmt);
        FixtureHttp fixtures = (FixtureHttp) core.http().transport();

        // ---- The mixin handlers ran (counts, not merged methods): the repository hook at start.
        check(Hooks.repositoryCalls > 0 && context.computeOnClient(client -> RepositoryHook.active()),
                "the pack repository hook's handler ran (" + Hooks.report() + ")");

        switchAccount(context, "member");
        if (m4) m4Menus(context, core, fmt, dewier, bare);

        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            //? if >=26.2 {
            world.getConnection().waitForChunksRender();
            //?} elif >=26.1 {
            /*world.getClientLevel().waitForChunksRender();
            *///?} else {
            /*world.getClientWorld().waitForChunksRender();
            *///?}
            context.runOnClient(client -> setGuiScale(client, 2));
            context.runOnClient(client -> hideHud(client, false));
            context.runOnClient(PacksM4GameTest::addPlayers);
            context.waitFor(client -> PacksClient.coreOrNull().presence().get(ENTHUSIAST) != null, TIMEOUT);
            lookAtMiddle(context);
            context.waitTicks(20);
            check(Hooks.nameTagCalls > 0, "the name tag hook's handler ran (" + Hooks.nameTagCalls + " calls)");
            context.getInput().holdKey(o -> o.keyPlayerList);
            context.waitTicks(5);
            context.getInput().releaseKey(o -> o.keyPlayerList);
            check(Hooks.tabListCalls > 0, "the tab list hook's handler ran (" + Hooks.tabListCalls + " calls)");

            if (m4) m4World(context, fixtures, dewier, bare);
            if (m5) {
                playersExclusive(context, fixtures);
                seeThroughOutsidePacks(context, fmt);
                xrayWorld(context, world, fmt);
            }
            context.setScreen(() -> null);
        }
        System.clearProperty(FixtureSession.ACCOUNT_PROPERTY);
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(TitleScreen::new);
        for (String t : timings) System.out.println("[packs-gametest] TIMING " + mc + " " + t);
        if (m4) System.out.println("[packs-gametest] M4 checks passed on " + mc);
        if (m5) System.out.println("[packs-gametest] M5 checks passed on " + mc);
    }

    private void m4Menus(ClientGameTestContext context, PacksCore core, int fmt, ModCard dewier, ModCard bare) {
        // ---- Review points that need the game.
        recolorPopupStaysOpen(context, dewier);
        recolorIsNotThePlainPack(context, dewier);
        stubPageOffersUpdate(context, dewier);

        // ---- QoL.
        likesAndRecents(context, dewier);
        dragAndDrop(context);
        seeThrough(context, fmt);
        diagnostics(context);
        safeMode(context);
        offline(context, dewier, core);
        narration(context, dewier);
        speed(context, bare);

        // ---- Layout: every screen at GUI scale 1 and 4 (1920x1080) and at 854x480 GUI 2.
        layoutPass(context, "gui1", 1, false, dewier);
        layoutPass(context, "gui4", 4, false, dewier);
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(5);
        layoutPass(context, "854x480-gui2", 2, false, dewier);
        context.getInput().resizeWindow(1920, 1080);
        context.waitTicks(5);
        context.runOnClient(client -> setGuiScale(client, 2));
    }

    private void m4World(ClientGameTestContext context, FixtureHttp fixtures, ModCard dewier, ModCard bare) {
        {
            anonymousLookups(context, fixtures);
            playersGetUsesTheFullCard(context);
            playersGetSaysWhy(context, dewier);
            profiles(context, bare);
            quickSwitcher(context, dewier, bare);

            // World screens at the three sizes: Players tab, quick switcher, look-at card.
            for (Object[] size : new Object[][]{{"gui1", 1, 1920, 1080}, {"gui4", 4, 1920, 1080}, {"854x480-gui2", 2, 854, 480}}) {
                context.getInput().resizeWindow((Integer) size[2], (Integer) size[3]);
                context.waitTicks(5);
                layoutPass(context, (String) size[0], (Integer) size[1], true, dewier);
            }
            context.getInput().resizeWindow(1920, 1080);
            context.waitTicks(5);
            context.runOnClient(client -> setGuiScale(client, 2));
            context.setScreen(() -> null);
        }
    }

    // ------------------------------------------------------------------ review points

    private void recolorPopupStaysOpen(ClientGameTestContext context, ModCard dewier) {
        openPack(context, dewier);
        context.clickScreenButton("packs.pack.recolor");
        context.waitFor(client -> Screens.current(client) instanceof RecolorScreen, TIMEOUT);
        // A colour no earlier test asked for (prepare is debounced per pack and colour for the session).
        int prepared = Prepare.sent();
        context.runOnClient(client -> ((RecolorScreen) Screens.current(client)).pickForTest("purple"));
        context.waitTicks(12);
        check(Prepare.sent() > prepared, "a colour on screen for 300 ms asks the server to prepare it (" + (Prepare.sent() - prepared) + ")");
        context.runOnClient(client -> ((RecolorScreen) Screens.current(client)).pickForTest("red"));
        context.waitFor(client -> ((RecolorScreen) Screens.current(client)).previewReady(), TIMEOUT);
        context.runOnClient(client -> ((RecolorScreen) Screens.current(client)).pressGetForTest());
        context.waitFor(client -> GetFlow.peek(DEWIER, "red") != null && GetFlow.peek(DEWIER, "red").stage() == GetFlow.Stage.DONE, TIMEOUT);
        waitApplied(context);
        check(context.computeOnClient(client -> Screens.current(client) instanceof PackScreen), "the popup closes once its own recolor is live");
        // Open it again and pick the colour got a moment ago: it must stay open.
        context.clickScreenButton("packs.pack.recolor");
        context.waitFor(client -> Screens.current(client) instanceof RecolorScreen, TIMEOUT);
        context.runOnClient(client -> ((RecolorScreen) Screens.current(client)).pickForTest("red"));
        context.waitTicks(20);
        check(context.computeOnClient(client -> Screens.current(client) instanceof RecolorScreen),
                "picking a colour already got this session leaves the popup open");
        context.runOnClient(client -> Screens.current(client).onClose());
        context.waitFor(client -> Screens.current(client) instanceof PackScreen, TIMEOUT);
    }

    private void recolorIsNotThePlainPack(ClientGameTestContext context, ModCard dewier) {
        // Red is on, the plain pack is not installed: Get stays Get, the status says Red applied with Remove.
        openPack(context, dewier);
        context.waitTicks(5);
        String label = context.computeOnClient(client -> ((PackScreen) Screens.current(client)).getLabel());
        String status = context.computeOnClient(client -> ((PackScreen) Screens.current(client)).statusText());
        check(label.equals(Component.translatable("packs.pack.get").getString()), "with only the recolor on, the main button stays Get (" + label + ")");
        String red = Component.translatable("packs.get.recolor_applied", Component.translatable("packs.color.red").getString()).getString();
        check(status.contains(red), "right after the recolor Get the page says '" + red + "' (" + status + ")");
        // Once the 8 s Undo is over, the recolor has its own Remove.
        context.runOnClient(client -> gg.texturepacks.mod.gui.Snackbar.hide());
        context.waitTicks(3);
        status = context.computeOnClient(client -> ((PackScreen) Screens.current(client)).statusText());
        check(status.contains(red) && status.contains("[" + Component.translatable("packs.get.remove").getString() + "]"),
                "the recolor shows as '" + red + "' with its own Remove (" + status + ")");
        shot(context, "gui2-pack-recolor-applied");
        // Its Remove takes the recolor off with one reload.
        int before = context.computeOnClient(client -> PackApplier.get().reloads());
        context.clickScreenButton("packs.get.remove");
        waitApplied(context);
        boolean redOff = context.computeOnClient(client -> PacksClient.coreOrNull().library().allOf(DEWIER).stream()
                .noneMatch(e -> e.color != null && PackApplier.get().isSelected(e.file)));
        check(redOff && context.computeOnClient(client -> PackApplier.get().reloads()) == before + 1, "the status row's Remove takes the recolor off");
        // The Players tab agrees: a recolor is not the shared pack applied (checked in the world below).
    }

    private void stubPageOffersUpdate(ClientGameTestContext context, ModCard dewier) {
        // Get the plain pack, then make the install look older than the server's card.
        openPack(context, dewier);
        context.runOnClient(client -> clickGet(client));
        context.waitFor(client -> GetFlow.peek(DEWIER).stage() == GetFlow.Stage.DONE, TIMEOUT);
        waitApplied(context);
        context.runOnClient(client -> {
            PacksCore core = PacksClient.coreOrNull();
            Library.Entry e = core.library().installed(DEWIER, core.game().packFormat(), null, core.game().resourcePacksDir());
            e.updated = dewier.updated - 1000;
            try {
                core.library().add(e);
            } catch (IOException ex) {
                throw new AssertionError(ex);
            }
        });
        // A page opened from a stub (Players tab, look-at card): slug, title and icon only.
        ModCard stub = new ModCard();
        stub.slug = DEWIER;
        stub.title = dewier.title;
        stub.icon = dewier.icon;
        stub.ver = "";
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).openPack(stub));
        context.waitFor(client -> Screens.current(client) instanceof PackScreen, TIMEOUT);
        context.waitTicks(10);
        waitImages(context);
        String label = context.computeOnClient(client -> ((PackScreen) Screens.current(client)).getLabel());
        check(label.equals(Component.translatable("packs.get.update").getString()),
                "a page opened from a stub card offers Update once the details arrive (" + label + ")");
        shot(context, "gui2-pack-stub-update");
        // Back to the current version for what follows.
        context.runOnClient(client -> {
            PacksCore core = PacksClient.coreOrNull();
            Library.Entry e = core.library().installed(DEWIER, core.game().packFormat(), null, core.game().resourcePacksDir());
            e.updated = dewier.updated;
            try {
                core.library().add(e);
            } catch (IOException ex) {
                throw new AssertionError(ex);
            }
        });
    }

    // ------------------------------------------------------------------ QoL

    private void likesAndRecents(ClientGameTestContext context, ModCard dewier) {
        check(context.computeOnClient(client -> PacksClient.coreOrNull().likes().signedIn()), "likes follow the signed-in account");
        openPack(context, dewier);
        context.runOnClient(client -> {
            PackScreen page = (PackScreen) Screens.current(client);
            if (!page.isLiked()) page.toggleLikeForTest();
        });
        check(context.computeOnClient(client -> ((PackScreen) Screens.current(client)).isLiked()
                && PacksClient.coreOrNull().likes().contains(DEWIER)), "the heart on the pack page likes the pack");
        context.waitFor(client -> ((FixtureHttp) PacksClient.coreOrNull().http().transport()).likeCalls.contains("PUT " + DEWIER), TIMEOUT);
        check(true, "the like reached the server (PUT /me/likes/" + DEWIER + ")");
        check(context.computeOnClient(client -> {
            for (GuiEventListener c : Screens.current(client).children()) {
                if (c instanceof Button b && (b.getMessage().getString().equals("\u2605") || b.getMessage().getString().equals("\u2606"))) return false;
            }
            return true;
        }), "the pack page has no star (the heart is the only control)");
        shot(context, "gui2-pack-liked");
        // Library, Show: Liked (with one pack of the player's that is not liked).
        File other = context.computeOnClient(client -> new File(PacksClient.coreOrNull().game().resourcePacksDir(), "Not liked.zip"));
        try {
            Files.write(other.toPath(), tinyPack());
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        context.runOnClient(client -> {
            if (PacksClient.coreOrNull().likes().contains(BARE)) PacksClient.coreOrNull().likes().toggle(BARE);
        });
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(1));
        context.waitFor(client -> {
            PacksScreen s = (PacksScreen) Screens.current(client);
            if (s.library().items() == null) return false;
            for (LibraryScan.Item it : s.library().items()) if (it.file.equals("Not liked.zip")) return true;
            return false;
        }, TIMEOUT);
        context.waitTicks(10);
        int all = context.computeOnClient(client -> ((PacksScreen) Screens.current(client)).library().rowCount());
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).library().showLikedForTest(true));
        context.waitTicks(2);
        int liked = context.computeOnClient(client -> ((PacksScreen) Screens.current(client)).library().rowCount());
        long expected = context.computeOnClient(client -> ((PacksScreen) Screens.current(client)).library().items().stream()
                .filter(i -> i.slug() != null && PacksClient.coreOrNull().likes().contains(i.slug())).count());
        check(liked == expected && liked < all && liked > 0, "Show: Liked lists only liked packs (" + liked + " of " + all + ")");
        check(context.computeOnClient(client -> !((PacksScreen) Screens.current(client)).library().panelStateForTest().contains("\u2605")
                && !((PacksScreen) Screens.current(client)).library().panelStateForTest().contains("\u2606")), "Library rows have no star");
        waitImages(context);
        shot(context, "gui2-library-liked");
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).library().showLikedForTest(false));
        other.delete();
        // Discover home: Downloads first, then Recently viewed without the packs already there.
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(0));
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        waitSettled(context);
        List<Catalog.Section> sections = context.computeOnClient(client -> ((PacksScreen) Screens.current(client)).discover().shownHome().sections);
        Catalog.Section first = sections.get(0);
        check(Sections.DOWNLOADS.equals(first.id) && !first.items.isEmpty(), "Discover home starts with Downloads (" + first.id + ")");
        boolean dewierShown = false;
        for (Catalog.Section section : sections) {
            if (!Sections.DOWNLOADS.equals(section.id) && !Sections.RECENT.equals(section.id)) continue;
            for (ModCard c : section.items) {
                if (DEWIER.equals(c.slug)) {
                    check(!dewierShown, "a downloaded pack is not repeated under Recently viewed");
                    dewierShown = true;
                }
            }
        }
        check(dewierShown, "the last viewed pack is on the home");
        shot(context, "gui2-discover-downloads");
    }

    private void dragAndDrop(ClientGameTestContext context) {
        Path drop;
        try {
            Path folder = Files.createDirectories(Paths.get("drop-test"));
            drop = folder.resolve("My Dewier.zip");
            Path src = Paths.get(System.getProperty("packs.api").substring("fixtures:".length()), "files", "dewier-140k-original.zip");
            Files.copy(src, drop, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        final Path dropped = drop;
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        waitSettled(context);
        context.runOnClient(client -> Screens.current(client).onFilesDrop(Collections.singletonList(dropped.toAbsolutePath())));
        context.waitFor(client -> !Drops.lastImported().isEmpty(), TIMEOUT);
        String name = Drops.lastImported().get(0);
        File imported = context.computeOnClient(client -> new File(PacksClient.coreOrNull().game().resourcePacksDir(), name));
        check(imported.isFile() && Files.exists(dropped), "a dropped zip is copied into resourcepacks as " + name + " (the original stays)");
        context.waitFor(client -> {
            PacksScreen s = (PacksScreen) Screens.current(client);
            if (s.selectedTab() != 1 || s.library().items() == null) return false;
            for (LibraryScan.Item it : s.library().items()) if (it.file.equals(name) && it.card != null) return true;
            return false;
        }, TIMEOUT);
        check(true, "the imported pack is identified in the Library (" + name + " is Dewier 140k)");
        waitImages(context);
        shot(context, "gui2-library-dropped");
        context.runOnClient(client -> imported.delete());
        try {
            Files.deleteIfExists(dropped);
        } catch (IOException ignored) {
        }
    }

    private void seeThrough(ClientGameTestContext context, int fmt) {
        String file = "X-ray Test.zip";
        File zip = context.computeOnClient(client -> new File(PacksClient.coreOrNull().game().resourcePacksDir(), file));
        try {
            writeXray(zip, fmt);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        context.runOnClient(client -> PacksClient.coreOrNull().editSettings(s -> s.seeThroughAllowed.remove(file)));
        openLibrary(context, file);
        int before = context.computeOnClient(client -> PackApplier.get().reloads());
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).library().pressPrimary(file));
        context.waitFor(client -> Screens.current(client) instanceof ConfirmScreen, TIMEOUT);
        context.waitTicks(3);
        shot(context, "gui2-seethrough-confirm");
        context.clickScreenButton("gui.cancel");
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.waitTicks(10);
        check(!context.computeOnClient(client -> PackApplier.get().isSelected(file)) && context.computeOnClient(client -> PackApplier.get().reloads()) == before,
                "Cancel on the see-through question applies nothing");
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).library().pressPrimary(file));
        context.waitFor(client -> Screens.current(client) instanceof ConfirmScreen, TIMEOUT);
        context.clickScreenButton("packs.seethrough.apply");
        waitApplied(context);
        check(context.computeOnClient(client -> PackApplier.get().isSelected(file)) && context.computeOnClient(client -> PackApplier.get().reloads()) == before + 1,
                "Apply anyway applies it with one reload");
        // Off, then on again: asked once, so no question this time.
        context.runOnClient(client -> PackApplier.get().remove(file, "x", null));
        waitApplied(context);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).library().pressPrimary(file));
        context.waitTicks(10);
        check(!context.computeOnClient(client -> Screens.current(client) instanceof ConfirmScreen), "the question is asked once per file");
        waitApplied(context);
        check(context.computeOnClient(client -> PackApplier.get().isSelected(file)), "the second apply went through without asking");
        timings.add("see-through check of a 1-texture pack: " + SeeThroughGuard.lastCheckMs() + " ms on a worker");
        context.runOnClient(client -> PackApplier.get().remove(file, "x", null));
        waitApplied(context);
        context.runOnClient(client -> zip.delete());
    }

    /** A see-through pack on every version: stone's blockstate names an empty model, and its texture is clear. */
    private static void writeXray(File zip, int fmt) throws IOException {
        writeTestPack(zip, fmt, true, true);
    }

    /**
     * A test x-ray pack: {@code models} points stone's blockstate at a model with no elements (the
     * way resource pack x-ray works on every version), {@code clearTexture} makes stone.png fully
     * transparent (see-through only where the game picks the layer from the texture, 26.1+).
     */
    private static void writeTestPack(File zip, int fmt, boolean models, boolean clearTexture) throws IOException {
        java.nio.charset.Charset utf8 = java.nio.charset.StandardCharsets.UTF_8;
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip.toPath()))) {
            out.putNextEntry(new ZipEntry("pack.mcmeta"));
            out.write(("{\"pack\":{\"pack_format\":" + fmt + ",\"min_format\":" + fmt + ",\"max_format\":" + fmt
                    + ",\"description\":\"see-through test\"}}").getBytes(utf8));
            out.closeEntry();
            if (clearTexture) {
                java.awt.image.BufferedImage clear = new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB);
                java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
                javax.imageio.ImageIO.write(clear, "png", png);
                out.putNextEntry(new ZipEntry("assets/minecraft/textures/block/stone.png"));
                out.write(png.toByteArray());
                out.closeEntry();
            }
            if (models) {
                out.putNextEntry(new ZipEntry("assets/minecraft/blockstates/stone.json"));
                out.write("{\"variants\":{\"\":{\"model\":\"minecraft:block/packs_test_empty\"}}}".getBytes(utf8));
                out.closeEntry();
                out.putNextEntry(new ZipEntry("assets/minecraft/models/block/packs_test_empty.json"));
                out.write("{\"parent\":\"minecraft:block/block\",\"textures\":{\"particle\":\"minecraft:block/stone\"}}".getBytes(utf8));
                out.closeEntry();
            }
        }
    }

    // ------------------------------------------------------------------ M5: M4 review points

    private static final String EXCLUSIVE = "pokemon-grey";

    /** A shared exclusive pack says so before any click, and no path starts an install for it. */
    private void playersExclusive(ClientGameTestContext context, FixtureHttp fixtures) {
        fixtures.exclusiveSlugs.add(EXCLUSIVE);
        fixtures.extraPresence.put(STRANGER.toString(), "{\"t\":\"member\",\"c\":null,\"pack\":{\"slug\":\"" + EXCLUSIVE
                + "\",\"title\":\"Pokemon Grey\",\"icon\":null}}");
        context.runOnClient(client -> PacksClient.coreOrNull().presence().clear());
        context.waitFor(client -> PacksClient.coreOrNull().presence().get(STRANGER) != null, TIMEOUT);
        int installsBefore = installs(fixtures);
        context.setScreen(() -> new PacksScreen(null));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(2));
        context.waitFor(client -> ((PacksScreen) Screens.current(client)).players().rowCount() == 4, TIMEOUT);
        // Rows by name: Inge (the exclusive pack), Kofi, Mirela, Tenzing.
        String exclusive = Component.translatable("packs.get.exclusive").getString();
        context.waitFor(client -> rowTexts(client, 0)[0].endsWith(exclusive), TIMEOUT);
        String line = context.computeOnClient(client -> rowTexts(client, 0)[0]);
        check(line.length() > exclusive.length() + 3, "the exclusive row keeps the pack title before the notice (\"" + line + "\")");
        boolean batched = false;
        for (String c : fixtures.catalogCalls) batched |= c.startsWith("batch ") && c.contains(EXCLUSIVE);
        check(batched, "the shared packs' full cards came in one batch when the rows were built");
        check(!context.computeOnClient(client -> rowActive(client, 0)), "an exclusive shared pack says \"" + exclusive + "\" before any click, Get off");
        waitImages(context);
        shot(context, "gui2-world-players-exclusive");
        context.runOnClient(client -> clickRowGet(client, 0));
        context.waitTicks(20);
        GetFlow pressed = context.computeOnClient(client -> GetFlow.peek(EXCLUSIVE));
        check(pressed == null || !pressed.running(), "pressing it anyway starts nothing");
        // The quick switcher's path (a Get from a card): refused without a sign-in or an install call.
        context.runOnClient(client -> {
            ModCard card = new ModCard();
            card.slug = EXCLUSIVE;
            card.title = "Pokemon Grey";
            card.exclusive = true;
            card.ver = "";
            GetFlow.of(card).start();
        });
        context.waitFor(client -> GetFlow.peek(EXCLUSIVE) != null && GetFlow.peek(EXCLUSIVE).stage() == GetFlow.Stage.ERROR, TIMEOUT);
        check(GetFlow.EXCLUSIVE.equals(context.computeOnClient(client -> GetFlow.peek(EXCLUSIVE).errorCode())),
                "GetFlow refuses an exclusive card with the exclusive problem");
        check(installs(fixtures) == installsBefore, "no install call for the exclusive pack (" + fixtures.catalogCalls + ")");
        fixtures.extraPresence.remove(STRANGER.toString());
        fixtures.exclusiveSlugs.remove(EXCLUSIVE);
        context.runOnClient(client -> {
            GetFlow.peek(EXCLUSIVE).reset();
            PacksClient.coreOrNull().presence().clear();
        });
        context.setScreen(() -> null);
    }

    private static int installs(FixtureHttp fixtures) {
        int n = 0;
        for (String c : fixtures.catalogCalls) if (c.startsWith("install ")) n++;
        return n;
    }

    /** The see-through question never opens over the game or another screen unless asked from Packs. */
    private void seeThroughOutsidePacks(ClientGameTestContext context, int fmt) {
        String file = "X-ray Outside.zip";
        File zip = context.computeOnClient(client -> new File(PacksClient.coreOrNull().game().resourcePacksDir(), file));
        try {
            writeTestPack(zip, fmt, true, false);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        context.runOnClient(client -> PacksClient.coreOrNull().editSettings(s -> s.seeThroughAllowed.remove(file)));
        // In game, no screen: a finished Get is installed, not applied, and no dialog opens.
        context.setScreen(() -> null);
        final Boolean[] answer = new Boolean[1];
        context.runOnClient(client -> SeeThroughGuard.beforeApply(PacksClient.coreOrNull(), file, "X-ray Outside", false, ok -> answer[0] = ok));
        context.waitFor(client -> answer[0] != null, TIMEOUT);
        check(!answer[0] && context.computeOnClient(client -> Screens.current(client) == null),
                "over the game: not applied and no question (a toast says why)");
        context.waitTicks(25);
        shot(context, "gui2-world-seethrough-skipped-toast");
        // Over the player's inventory: the inventory stays open and untouched.
        context.setScreen(() -> new net.minecraft.client.gui.screens.inventory.InventoryScreen(Minecraft.getInstance().player));
        final Screen inventory = context.computeOnClient(Screens::current);
        answer[0] = null;
        context.runOnClient(client -> SeeThroughGuard.beforeApply(PacksClient.coreOrNull(), file, "X-ray Outside", false, ok -> answer[0] = ok));
        context.waitFor(client -> answer[0] != null, TIMEOUT);
        check(!answer[0] && context.computeOnClient(client -> Screens.current(client) == inventory),
                "over the inventory: no question, the inventory screen is never replaced");
        // Right after the quick switcher's key (over the game): the question opens, Cancel goes back to the game.
        context.setScreen(() -> null);
        answer[0] = null;
        context.runOnClient(client -> SeeThroughGuard.beforeApply(PacksClient.coreOrNull(), file, "X-ray Outside", true, ok -> answer[0] = ok));
        context.waitFor(client -> Screens.current(client) instanceof ConfirmScreen, TIMEOUT);
        context.clickScreenButton("gui.cancel");
        context.waitFor(client -> answer[0] != null, TIMEOUT);
        check(!answer[0] && context.computeOnClient(client -> Screens.current(client) == null),
                "after the quick switcher key: asked over the game, Cancel returns to the game");
        context.runOnClient(client -> zip.delete());
    }

    /**
     * What a resource pack x-ray really looks like in this version: a stone box with a diamond
     * block in a hollow middle, looked at with no pack, with the model x-ray pack and with the
     * clear-texture pack. The screen centre shows the diamond block only when the box is really
     * see-through, and the check must flag exactly those packs.
     */
    private void xrayWorld(ClientGameTestContext context, TestSingleplayerContext world, int fmt) {
        context.setScreen(() -> null);
        double[] at = context.computeOnClient(client -> new double[]{client.player.getX(), client.player.getY(), client.player.getZ()});
        final int bx = (int) Math.floor(at[0]);
        final int by = (int) Math.floor(at[1]) + 1;
        final int bz = (int) Math.floor(at[2]) - 8;
        world.getServer().runOnServer(server -> {
            var level = server.overworld();
            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = -2; dy <= 2; dy++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        int m = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
                        var state = m == 2 ? net.minecraft.world.level.block.Blocks.STONE.defaultBlockState()
                                : m == 0 ? net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK.defaultBlockState()
                                : net.minecraft.world.level.block.Blocks.LIGHT.defaultBlockState(); // lit, invisible
                        level.setBlock(new net.minecraft.core.BlockPos(bx + dx, by + dy, bz + dz), state, 3);
                    }
                }
            }
        });
        context.runOnClient(client -> {
            TestCompat.snap(client.player, bx + 0.5, at[1], at[2], 180f, 0f);
            client.player.setYHeadRot(180f);
            hideHud(client, true);
        });
        context.waitTicks(30);
        boolean alpha = SeeThroughGuard.textureAlpha();
        String models = "X-ray Models.zip";
        String texture = "X-ray Texture.zip";
        File dir = context.computeOnClient(client -> PacksClient.coreOrNull().game().resourcePacksDir());
        try {
            writeTestPack(new File(dir, models), fmt, true, false);
            writeTestPack(new File(dir, texture), fmt, false, true);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        check(gg.texturepacks.mod.core.install.SeeThrough.check(new File(dir, models), alpha).flagged(), "the model x-ray pack is flagged on " + mc);
        check(gg.texturepacks.mod.core.install.SeeThrough.check(new File(dir, texture), alpha).flagged() == alpha,
                "the clear-texture pack is flagged exactly where the game draws it see-through (" + alpha + ")");

        int[] none = centre(context, "gui2-world-xray-none");
        check(!diamond(none), "no pack: the stone box hides the diamond block (" + rgb(none) + ")");
        context.runOnClient(client -> PackApplier.get().apply(models, "X-ray Models", null, false, System.nanoTime(), null));
        waitApplied(context);
        context.waitTicks(40);
        int[] seen = centre(context, "gui2-world-xray-models");
        check(diamond(seen), "model x-ray: the box is see-through, the diamond block shows (" + rgb(seen) + ")");
        context.runOnClient(client -> PackApplier.get().remove(models, "X-ray Models", null));
        waitApplied(context);
        context.runOnClient(client -> PackApplier.get().apply(texture, "X-ray Texture", null, false, System.nanoTime(), null));
        waitApplied(context);
        context.waitTicks(40);
        int[] clear = centre(context, "gui2-world-xray-texture");
        check(diamond(clear) == alpha, "clear stone texture: see-through " + alpha + " on " + mc + " (" + rgb(clear) + ")");
        context.runOnClient(client -> PackApplier.get().remove(texture, "X-ray Texture", null));
        waitApplied(context);
        context.runOnClient(client -> {
            new File(dir, models).delete();
            new File(dir, texture).delete();
            hideHud(client, false);
            TestCompat.snap(client.player, at[0], at[1], at[2], 0f, 0f);
        });
    }

    /** Takes the screenshot and returns the average colour of the 9x9 pixels at its centre. */
    private int[] centre(ClientGameTestContext context, String name) {
        shot(context, name);
        if (out == null) return new int[]{0, 0, 0};
        try {
            java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(out.resolve(mc + "-" + name + ".png").toFile());
            int cx = img.getWidth() / 2;
            int cy = img.getHeight() / 2;
            int r = 0, g = 0, b = 0, n = 0;
            for (int y = cy - 4; y <= cy + 4; y++) {
                for (int x = cx - 4; x <= cx + 4; x++) {
                    int p = img.getRGB(x, y);
                    r += (p >> 16) & 255;
                    g += (p >> 8) & 255;
                    b += p & 255;
                    n++;
                }
            }
            return new int[]{r / n, g / n, b / n};
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    /** Diamond block cyan (green and blue well above red), not grey stone or black. */
    private static boolean diamond(int[] c) {
        return c[1] > c[0] + 40 && c[2] > c[0] + 40;
    }

    private static String rgb(int[] c) {
        return "rgb " + c[0] + "," + c[1] + "," + c[2];
    }

    private void diagnostics(ClientGameTestContext context) {
        context.setScreen(() -> new PacksSettingsScreen(new TitleScreen()));
        context.waitTicks(5);
        check(context.computeOnClient(client -> find(Screens.current(client).children(),
                Component.translatable("packs.settings.diagnostics").getString()) != null), "Settings has Copy Diagnostics");
        // The button's own work (pressing a button inside vanilla's option list from a test is not reliable).
        context.runOnClient(client -> Diagnostics.copy(null));
        context.waitFor(client -> Diagnostics.last() != null, TIMEOUT);
        String text = Diagnostics.last();
        String clip = context.computeOnClient(client -> client.keyboardHandler.getClipboard());
        check(text.contains("Minecraft: " + mc) && text.contains("API: fixtures") && text.contains("Last warnings and errors"),
                "Copy Diagnostics lists versions, the API and recent errors");
        String clipText = clip == null ? "" : clip.replace("\r\n", "\n").trim();
        check(clipText.equals(text.trim()), "the report is on the clipboard (" + clipText.length() + " of " + text.trim().length() + " chars)");
        check(!text.contains("fixture-") && !text.toLowerCase().contains("bearer ") && !text.contains("KQ7M2XRD")
                        && !text.contains(PacksClient.coreOrNull().settings().installId),
                "the report has no token, link code or install id");
        System.out.println("[packs-gametest] diagnostics:\n" + text);
        context.waitTicks(5);
        shot(context, "gui2-settings-diagnostics-copied");
    }

    private void safeMode(ClientGameTestContext context) {
        try {
            Path game = Files.createTempDirectory("packs-safe");
            Path crashes = Files.createDirectories(game.resolve("crash-reports"));
            String ours = "java.lang.NullPointerException\n\tat gg.texturepacks.mod.social.Badges.nameTag(Badges.java:80)\n";
            Files.write(crashes.resolve("crash-2026-11-08_01.00.00-client.txt"), ours.getBytes());
            check(!SafeMode.detect(game), "one crash naming Packs is not enough");
            Files.write(crashes.resolve("crash-2026-11-08_01.10.00-client.txt"), ours.getBytes());
            check(SafeMode.detect(game), "the last two crash reports name Packs: safe mode");
            Files.write(crashes.resolve("crash-2026-11-08_01.20.00-client.txt"), "at net.minecraft.client.Minecraft.run\n".getBytes());
            check(!SafeMode.detect(game), "the newest crash does not name Packs: no safe mode");
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        context.runOnClient(client -> SafeMode.setForTest(true));
        check(Hooks.off() && !context.computeOnClient(client -> RepositoryHook.active()), "safe mode turns the hooks off (the applier rescans itself)");
        context.setScreen(() -> new PacksSettingsScreen(new TitleScreen()));
        context.waitTicks(5);
        shot(context, "gui2-settings-safe-mode");
        check(context.computeOnClient(client -> find(Screens.current(client).children(),
                Component.translatable("packs.settings.safe_mode.leave").getString()) != null), "Settings offers Leave Safe Mode in safe mode");
        context.runOnClient(client -> SafeMode.clear());
        context.waitTicks(2);
        check(!SafeMode.on() && SafeMode.restartNeeded(), "Leave Safe Mode turns the hooks back on (icons after a restart)");
        context.runOnClient(client -> SafeMode.setForTest(false));
        context.setScreen(TitleScreen::new);
    }

    private void offline(ClientGameTestContext context, ModCard dewier, PacksCore core) {
        System.setProperty("packs.fixtures.offline", "true");
        try {
            context.runOnClient(client -> PacksClient.coreOrNull().json().expireAll());
            context.runOnClient(client -> DiscoverState.reset());
            context.setScreen(() -> new PacksScreen(new TitleScreen()));
            context.waitFor(client -> Screens.current(client) instanceof PacksScreen s && s.discover().offlineShown(), TIMEOUT);
            waitImages(context);
            check(true, "offline: Discover shows the saved lists with one quiet line");
            shot(context, "gui2-offline-discover");
            // The Library and installed packs keep working: Apply the installed Dewier, one reload.
            context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(1));
            context.waitFor(client -> ((PacksScreen) Screens.current(client)).library().items() != null
                    && ((PacksScreen) Screens.current(client)).library().rowCount() > 0, TIMEOUT);
            String file = context.computeOnClient(client -> PacksClient.coreOrNull().library().installed(DEWIER,
                    PacksClient.coreOrNull().game().packFormat(), null, PacksClient.coreOrNull().game().resourcePacksDir()).file);
            if (context.computeOnClient(client -> PackApplier.get().isSelected(file))) {
                context.runOnClient(client -> PackApplier.get().remove(file, "x", null));
                waitApplied(context);
            }
            int before = context.computeOnClient(client -> PackApplier.get().reloads());
            context.runOnClient(client -> ((PacksScreen) Screens.current(client)).library().pressPrimary(file));
            waitApplied(context);
            check(context.computeOnClient(client -> PackApplier.get().isSelected(file)) && context.computeOnClient(client -> PackApplier.get().reloads()) == before + 1,
                    "offline: Library Apply of an installed pack still works");
            shot(context, "gui2-offline-library");
            // Get of a pack that is not installed explains it.
            ModCard other = context.computeOnClient(client -> {
                Catalog.Home home = ((PacksScreen) Screens.current(client)).discover().home();
                for (Catalog.Section s : home.sections) {
                    for (ModCard c : s.items) {
                        if (!DEWIER.equals(c.slug) && !BARE.equals(c.slug) && !c.exclusive && !c.enthusiast
                                && PacksClient.coreOrNull().library().allOf(c.slug).isEmpty()) return c;
                    }
                }
                return null;
            });
            check(other != null, "a pack that is not installed to try offline");
            openPack(context, other);
            context.runOnClient(client -> clickGet(client));
            context.waitFor(client -> GetFlow.peek(other.slug) != null && GetFlow.peek(other.slug).stage() == GetFlow.Stage.ERROR, TIMEOUT);
            context.waitTicks(3);
            String status = context.computeOnClient(client -> ((PackScreen) Screens.current(client)).statusText());
            check(status.contains(Component.translatable("packs.error.offline").getString())
                            && status.contains(Component.translatable("packs.get.offline_detail").getString()),
                    "offline: Get says it cannot reach texturepacks.gg and that installed packs still work (" + status + ")");
            shot(context, "gui2-offline-get");
            context.runOnClient(client -> GetFlow.peek(other.slug).reset());
        } finally {
            System.clearProperty("packs.fixtures.offline");
        }
        context.runOnClient(client -> PacksClient.coreOrNull().json().expireAll());
    }

    private void narration(ClientGameTestContext context, ModCard dewier) {
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        waitSettled(context);
        String search = context.computeOnClient(client -> narrate(((PacksScreen) Screens.current(client)).discover().searchBox()));
        check(search.contains(Component.translatable("packs.discover.search").getString()), "narration, search box: " + search);
        String card = context.computeOnClient(client -> {
            PacksScreen s = (PacksScreen) Screens.current(client);
            s.setFocused(s.discover().panel());
            return narrate(s.discover().panel());
        });
        check(!card.isEmpty() && card.contains(Component.translatable("packs.narration.open").getString()), "narration, focused card: " + card);
        String tab = context.computeOnClient(client -> {
            for (GuiEventListener c : Screens.current(client).children()) {
                String n = c.getClass().getSimpleName();
                if ((n.contains("TabBar") || n.contains("TabNavigation")) && c instanceof net.minecraft.client.gui.narration.NarratableEntry e) {
                    return narrateScreen(Screens.current(client)) + ". " + narrateEntry(e);
                }
            }
            return narrateScreen(Screens.current(client));
        });
        check(tab.contains(Component.translatable("packs.tab.discover").getString()), "narration, Packs screen and its tabs: " + tab);
        openPack(context, dewier);
        String get = context.computeOnClient(client -> narrate(widget(client, gg.texturepacks.mod.gui.pack.ProgressButton.class)));
        check(!get.isEmpty(), "narration, Get button: " + get);
        String heart = context.computeOnClient(client -> narrate(widget(client, gg.texturepacks.mod.gui.pack.HeartButton.class)));
        check(heart.contains(Component.translatable("packs.pack.unlike").getString()) || heart.contains(Component.translatable("packs.pack.like").getString()),
                "narration, the heart says what it does: " + heart);
        String page = context.computeOnClient(client -> narrateScreen(Screens.current(client)));
        check(page.contains(dewier.title), "narration, pack page: " + page);
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(1));
        context.waitFor(client -> ((PacksScreen) Screens.current(client)).library().rowCount() > 0, TIMEOUT);
        String row = context.computeOnClient(client -> {
            PacksScreen s = (PacksScreen) Screens.current(client);
            for (GuiEventListener c : s.children()) {
                if (c instanceof gg.texturepacks.mod.gui.library.LibraryPanel p) {
                    s.setFocused(p);
                    return narrate(p);
                }
            }
            return "";
        });
        check(!row.isEmpty(), "narration, Library row: " + row);
        context.setScreen(() -> new PacksSettingsScreen(new TitleScreen()));
        context.waitTicks(5);
        String toggle = context.computeOnClient(client -> {
            AbstractWidget w = find(Screens.current(client).children(), Component.translatable("packs.settings.show_icons").getString());
            return w == null ? "" : narrate(w);
        });
        check(!toggle.isEmpty(), "narration, a settings toggle: " + toggle);
        context.setScreen(TitleScreen::new);
    }

    private void speed(ClientGameTestContext context, ModCard bare) {
        // Discover with 60 cards: See all of Trending, scrolled until all three pages are in.
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        waitSettled(context);
        context.runOnClient(client -> {
            PacksScreen screen = (PacksScreen) Screens.current(client);
            screen.discover().seeAll(screen.discover().home().sections.get(0));
        });
        waitSettled(context);
        for (int i = 0; i < 6 && context.computeOnClient(client -> DiscoverState.results.items.size()) < 60; i++) {
            context.runOnClient(client -> ((PacksScreen) Screens.current(client)).discover().panel().scrollToEnd());
            context.waitTicks(10);
        }
        int cards = context.computeOnClient(client -> DiscoverState.results.items.size());
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).discover().panel().setScroll(0));
        waitImages(context);
        double[] top = probe(context, 300);
        timings.add("Discover results, " + cards + " cards loaded, top of the list: " + FrameProbe.summary());
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).discover().panel().scrollToEnd());
        waitImages(context);
        probe(context, 300);
        timings.add("Discover results, " + cards + " cards loaded, scrolled to the end: " + FrameProbe.summary());
        check(cards >= 60, "Discover holds 60 cards for the frame measurement (" + cards + ")");
        check(top[1] < 8.0, "Discover frames stay well inside a 60 fps frame (p99 " + String.format("%.2f", top[1]) + " ms)");
        openPack(context, bare);
        probe(context, 300);
        timings.add("pack page: " + FrameProbe.summary());
        // Baseline: the same screen with only vanilla widgets and one line (Players tab, no world),
        // to tell the game's own per-frame cost from the Discover grid's.
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(2));
        context.waitTicks(5);
        probe(context, 300);
        timings.add("baseline, Packs screen with the tab bar, Done and one line (Players tab, no world): " + FrameProbe.summary());

        // Get to applied with 200 packs in the folder.
        Path dir = context.computeOnClient(client -> PacksClient.coreOrNull().game().resourcePacksDir().toPath());
        try {
            byte[] zip = tinyPack();
            for (int i = 0; i < 200; i++) Files.write(dir.resolve(String.format("zz-bench-%03d.zip", i)), zip);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        context.runOnClient(client -> client.getResourcePackRepository().reload());
        removeInstall(context, BARE);
        openPack(context, bare);
        context.runOnClient(client -> clickGet(client));
        context.waitFor(client -> GetFlow.peek(BARE).stage() == GetFlow.Stage.DONE, TIMEOUT);
        waitApplied(context);
        long total = PackApplier.get().lastClickToAppliedMs();
        long reload = PackApplier.get().lastReloadMs();
        int packs = context.computeOnClient(client -> client.getResourcePackRepository().getAvailableIds().size());
        timings.add("Get to applied, Bare Bones not installed, " + packs + " packs known to the game: " + total + " ms (reload " + reload
                + " ms, see-through check " + SeeThroughGuard.lastCheckMs() + " ms)");
        // A warm Get: installed but off; click to reload start is what Packs adds.
        context.runOnClient(client -> clickGet(client)); // Remove
        waitApplied(context);
        context.runOnClient(client -> clickGet(client)); // Apply
        context.waitFor(client -> GetFlow.peek(BARE).stage() == GetFlow.Stage.DONE, TIMEOUT);
        waitApplied(context);
        long warm = PackApplier.get().lastClickToAppliedMs();
        long warmReload = PackApplier.get().lastReloadMs();
        timings.add("Apply of the installed Bare Bones with " + packs + " packs known: " + warm + " ms (reload " + warmReload
                + " ms, so " + (warm - warmReload) + " ms before the reload starts, incl. the 150 ms debounce)");
        check(warm - warmReload < 450, "a warm Get starts the reload quickly (" + (warm - warmReload) + " ms incl. the 150 ms debounce)");
        try {
            for (int i = 0; i < 200; i++) Files.deleteIfExists(dir.resolve(String.format("zz-bench-%03d.zip", i)));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        context.runOnClient(client -> client.getResourcePackRepository().reload());
        context.setScreen(TitleScreen::new);
    }

    private static double[] probe(ClientGameTestContext context, int frames) {
        context.runOnClient(client -> FrameProbe.start(frames));
        context.waitFor(client -> FrameProbe.count() >= frames, TIMEOUT);
        return FrameProbe.numbers();
    }

    // ------------------------------------------------------------------ in the world

    private void anonymousLookups(ClientGameTestContext context, FixtureHttp fixtures) {
        context.runOnClient(client -> {
            Sharing.set(false, true);
            PacksClient.coreOrNull().presence().clear();
        });
        int mark = fixtures.presenceCalls.size();
        context.waitFor(client -> fixtures.presenceCalls.size() > mark, TIMEOUT);
        List<String> after = new ArrayList<>(fixtures.presenceCalls.subList(mark, fixtures.presenceCalls.size()));
        check(after.stream().allMatch(c -> c.startsWith("anonymous ") && !c.contains("install ")),
                "Show My Icon off: lookups carry neither the token nor the install id " + after.size());
        context.runOnClient(client -> {
            Sharing.set(true, true);
            PacksClient.coreOrNull().presence().clear();
        });
        int mark2 = fixtures.presenceCalls.size();
        context.waitFor(client -> fixtures.presenceCalls.size() > mark2, TIMEOUT);
        String announced = fixtures.presenceCalls.get(fixtures.presenceCalls.size() - 1);
        check(announced.startsWith("token install "), "back on: the call that announces us carries the token and the install id");
    }

    private void playersGetUsesTheFullCard(ClientGameTestContext context) {
        removeInstall(context, DEWIER);
        context.runOnClient(client -> {
            GetFlow f = GetFlow.peek(DEWIER);
            if (f != null) f.reset();
        });
        openPlayers(context);
        // Rows by name: Kofi (no pack), Mirela (Flxme), Tenzing (Dewier).
        context.runOnClient(client -> clickRowGet(client, 2));
        context.waitFor(client -> GetFlow.peek(DEWIER) != null && GetFlow.peek(DEWIER).stage() == GetFlow.Stage.DONE, TIMEOUT);
        waitApplied(context);
        long updated = context.computeOnClient(client -> GetFlow.peek(DEWIER).card.updated);
        Library.Entry e = context.computeOnClient(client -> PacksClient.coreOrNull().library().installed(DEWIER,
                PacksClient.coreOrNull().game().packFormat(), null, PacksClient.coreOrNull().game().resourcePacksDir()));
        check(updated > 0 && e != null && e.updated == updated, "a Players tab Get installs from the full card (updated " + updated + ")");
        context.setScreen(() -> null);
    }

    private void playersGetSaysWhy(ClientGameTestContext context, ModCard dewier) {
        switchAccount(context, "capped");
        removeInstall(context, DEWIER);
        context.runOnClient(client -> {
            GetFlow f = GetFlow.peek(DEWIER);
            if (f != null) f.reset();
        });
        openPlayers(context);
        context.runOnClient(client -> clickRowGet(client, 2));
        context.waitFor(client -> GetFlow.peek(DEWIER) != null && GetFlow.peek(DEWIER).stage() == GetFlow.Stage.ERROR, TIMEOUT);
        context.waitTicks(25);
        String[] row = context.computeOnClient(client -> rowTexts(client, 2));
        String cap = Component.translatable("packs.get.cap.packs", 50).getString();
        check(row[0].contains(cap.substring(0, cap.indexOf(':'))), "the row says why, in the pack page's words (" + row[0] + ")");
        check(!row[1].equals(Component.translatable("packs.action.retry").getString()), "no Retry for a daily cap (" + row[1] + ")");
        waitImages(context);
        shot(context, "gui2-world-players-cap");
        switchAccount(context, "member");
        context.runOnClient(client -> GetFlow.peek(DEWIER).reset());
        context.setScreen(() -> null);
    }

    private void profiles(ClientGameTestContext context, ModCard bare) {
        // Bare Bones on, save it for this world (singleplayer), take it off, then a world join switches back.
        context.runOnClient(client -> PacksClient.coreOrNull().editSettings(s -> s.autoSwitchProfiles = true));
        String bareFile = context.computeOnClient(client -> {
            PacksCore core = PacksClient.coreOrNull();
            Library.Entry e = core.library().installed(BARE, core.game().packFormat(), null, core.game().resourcePacksDir());
            return e == null ? null : e.file;
        });
        check(bareFile != null, "Bare Bones is installed for the profile check");
        if (!context.computeOnClient(client -> PackApplier.get().isSelected(bareFile))) {
            context.runOnClient(client -> PackApplier.get().apply(bareFile, "Bare Bones", null, false, System.nanoTime(), null));
            waitApplied(context);
        }
        context.setScreen(() -> new PacksScreen(null));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(1));
        context.waitTicks(5);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).library().saveProfileForTest());
        context.waitTicks(5);
        check(context.computeOnClient(client -> ServerProfiles.hasProfile(client)), "Use for singleplayer saves this world's packs");
        shot(context, "gui2-world-library-profile-saved");
        context.setScreen(() -> null);
        context.runOnClient(client -> PackApplier.get().remove(bareFile, "Bare Bones", null));
        waitApplied(context);
        int before = context.computeOnClient(client -> PackApplier.get().reloads());
        boolean started = context.computeOnClient(client -> ServerProfiles.switchFor(client, PacksClient.coreOrNull()));
        waitApplied(context);
        int after = context.computeOnClient(client -> PackApplier.get().reloads());
        check(started && after == before + 1 && context.computeOnClient(client -> PackApplier.get().isSelected(bareFile)),
                "joining a world with a profile switches to its packs with one reload");
        shot(context, "gui2-world-profile-switched-toast");
        boolean again = context.computeOnClient(client -> ServerProfiles.switchFor(client, PacksClient.coreOrNull()));
        check(!again, "a profile that is already on causes no reload");
        String saved = context.computeOnClient(client -> String.valueOf(PacksClient.coreOrNull().profiles().get("singleplayer").stack));
        check(saved.contains(PackStack.fileId(bareFile)), "the profile holds the stack (" + saved + ")");
    }

    private void quickSwitcher(ClientGameTestContext context, ModCard dewier, ModCard bare) {
        // Dewier installed but off, Bare Bones on: the switcher turns Dewier on.
        context.runOnClient(client -> {
            GetFlow f = GetFlow.of(dewier);
            f.reset();
            f.start();
        });
        context.waitFor(client -> GetFlow.peek(DEWIER).stage() == GetFlow.Stage.DONE, TIMEOUT);
        waitApplied(context);
        context.runOnClient(client -> {
            PacksCore core = PacksClient.coreOrNull();
            for (Library.Entry e : core.library().allOf(DEWIER)) {
                if (PackApplier.get().isSelected(e.file)) PackApplier.get().remove(e.file, e.title, null);
            }
        });
        waitApplied(context);
        context.runOnClient(client -> {
            PacksCore core = PacksClient.coreOrNull();
            if (!core.likes().contains(BARE)) core.likes().toggle(BARE);
            if (!core.likes().contains(DEWIER)) core.likes().toggle(DEWIER);
        });
        context.setScreen(() -> new QuickSwitcher(null));
        context.waitFor(client -> Screens.current(client) instanceof QuickSwitcher, TIMEOUT);
        context.waitTicks(3);
        int count = context.computeOnClient(client -> ((QuickSwitcher) Screens.current(client)).count());
        check(count >= 2, "the quick switcher lists the installed liked packs (" + count + ")");
        shot(context, "gui2-world-quick-switcher");
        // Pick the first one that is off.
        int before = context.computeOnClient(client -> PackApplier.get().reloads());
        context.runOnClient(client -> {
            QuickSwitcher q = (QuickSwitcher) Screens.current(client);
            q.choose(pickOff(client));
        });
        waitApplied(context);
        int after = context.computeOnClient(client -> PackApplier.get().reloads());
        check(after == before + 1 && context.computeOnClient(client -> Screens.current(client) == null),
                "a number in the quick switcher applies that liked pack with one reload and closes it");
        // Signed out there are no likes: the switcher lists the packs applied lately.
        context.runOnClient(client -> PacksClient.coreOrNull().auth().signOut());
        context.waitTicks(3);
        check(context.computeOnClient(client -> !PacksClient.coreOrNull().likes().signedIn()
                && !PacksClient.coreOrNull().likes().contains(BARE)), "signed out: no likes");
        context.setScreen(() -> new QuickSwitcher(null));
        context.waitFor(client -> Screens.current(client) instanceof QuickSwitcher, TIMEOUT);
        context.waitTicks(3);
        int recent = context.computeOnClient(client -> ((QuickSwitcher) Screens.current(client)).count());
        java.util.List<String> applied = context.computeOnClient(client -> PacksClient.coreOrNull().recents().appliedList());
        check(recent >= 1 && !applied.isEmpty(), "signed out the quick switcher lists recently applied packs (" + recent + ", " + applied + ")");
        shot(context, "gui2-world-quick-switcher-signed-out");
        context.setScreen(() -> null);
        switchAccount(context, "member");
    }

    /** The first quick switcher entry whose pack is off (by its label: no "Applied"). */
    private static int pickOff(Minecraft client) {
        int i = 0;
        String applied = Component.translatable("packs.get.applied").getString();
        for (GuiEventListener c : Screens.current(client).children()) {
            if (c instanceof Button b && b.getMessage().getString().matches("\\d  .*")) {
                if (!b.getMessage().getString().contains(applied)) return i;
                i++;
            }
        }
        return 0;
    }

    // ------------------------------------------------------------------ layout pass

    /** Every screen at one size: a screenshot each, and a check that no widgets overlap or leave the window. */
    private void layoutPass(ClientGameTestContext context, String prefix, int scale, boolean world, ModCard dewier) {
        context.runOnClient(client -> setGuiScale(client, scale));
        context.waitTicks(3);
        if (world) {
            context.setScreen(() -> null);
            lookAtMiddle(context);
            context.waitFor(client -> DEWIER.equals(LookAtCard.shownSlug()), TIMEOUT);
            context.waitTicks(3);
            waitImages(context);
            shot(context, prefix + "-world-look-card");
            openPlayers(context);
            layout(context, prefix + "-world-players");
            context.setScreen(() -> new QuickSwitcher(null));
            context.waitTicks(3);
            layout(context, prefix + "-world-quick-switcher");
            context.setScreen(() -> null);
            return;
        }
        context.setScreen(TitleScreen::new);
        context.waitTicks(10);
        layout(context, prefix + "-title");
        context.setScreen(() -> new PackSelectionScreen(Minecraft.getInstance().getResourcePackRepository(), repo -> {
        }, Minecraft.getInstance().getResourcePackDirectory(), Component.translatable("resourcePack.title")));
        context.waitTicks(10);
        layout(context, prefix + "-resource-packs");
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        waitSettled(context);
        layout(context, prefix + "-discover-home");
        context.runOnClient(client -> {
            PacksScreen screen = (PacksScreen) Screens.current(client);
            screen.discover().searchBox().setValue("dewier");
            screen.discover().searchNow();
        });
        waitSettled(context);
        layout(context, prefix + "-discover-search");
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).openFilters());
        context.waitFor(client -> Screens.current(client) instanceof FiltersScreen, TIMEOUT);
        layout(context, prefix + "-filters");
        context.runOnClient(client -> Screens.current(client).onClose());
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        for (int tab = 1; tab < 4; tab++) {
            int index = tab;
            context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(index));
            context.waitTicks(8);
            layout(context, prefix + "-" + new String[]{"discover", "library", "players", "account"}[tab]);
        }
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(0));
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).openPack(dewier));
        context.waitFor(client -> Screens.current(client) instanceof PackScreen, TIMEOUT);
        layout(context, prefix + "-pack-" + DEWIER);
        context.clickScreenButton("packs.pack.recolor");
        context.waitFor(client -> Screens.current(client) instanceof RecolorScreen, TIMEOUT);
        context.runOnClient(client -> ((RecolorScreen) Screens.current(client)).pickForTest("blue"));
        context.waitFor(client -> ((RecolorScreen) Screens.current(client)).previewReady(), TIMEOUT);
        layout(context, prefix + "-recolor");
        context.setScreen(() -> new PacksSettingsScreen(new TitleScreen()));
        context.waitTicks(5);
        layout(context, prefix + "-settings");
        context.setScreen(() -> new WhatPacksSendsScreen(new TitleScreen()));
        context.waitTicks(5);
        layout(context, prefix + "-what-packs-sends");
        // The link screen (an unlinked fixture account), then back to the member.
        context.runOnClient(client -> PacksClient.coreOrNull().auth().signOut());
        context.waitTicks(3);
        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, "link");
        System.setProperty("packs.fixtures.linkAfterMs", "600000");
        context.runOnClient(client -> PacksClient.coreOrNull().auth().signIn());
        context.waitFor(client -> PacksClient.coreOrNull().auth().state().phase == AuthService.Phase.LINK_REQUIRED, TIMEOUT);
        context.setScreen(() -> new LinkScreen(new TitleScreen(), new gg.texturepacks.mod.get.SignIn.Result() {
            @Override
            public void signedIn() {
            }

            @Override
            public void failed(AuthService.State state) {
            }
        }));
        context.waitTicks(5);
        layout(context, prefix + "-link");
        context.setScreen(TitleScreen::new);
        System.clearProperty("packs.fixtures.linkAfterMs");
        switchAccount(context, "member");
        context.setScreen(() -> new QuickSwitcher(new TitleScreen()));
        context.waitTicks(3);
        layout(context, prefix + "-quick-switcher");
        context.setScreen(TitleScreen::new);
    }

    /** Screenshot plus the overlap and clipping check of the current screen. */
    private void layout(ClientGameTestContext context, String name) {
        waitImages(context);
        shot(context, name);
        String problems = context.computeOnClient(client -> overlaps(Screens.current(client)));
        check(problems.isEmpty(), "no overlapping or clipped widgets on " + name + (problems.isEmpty() ? "" : ": " + problems));
    }

    /** Visible widgets that overlap each other or reach outside the window, as text (empty when fine). */
    private static String overlaps(Screen screen) {
        if (screen == null) return "";
        List<AbstractWidget> widgets = new ArrayList<>();
        collect(screen.children(), widgets);
        StringBuilder sb = new StringBuilder();
        for (AbstractWidget w : widgets) {
            if (!screen.getClass().getName().startsWith("gg.texturepacks") && !ours(w)) continue;
            if (w.getX() < 0 || w.getY() < 0 || w.getX() + w.getWidth() > screen.width || w.getY() + w.getHeight() > screen.height) {
                sb.append(describe(w)).append(" outside ").append(screen.width).append('x').append(screen.height).append("; ");
            }
        }
        // On vanilla's screens only the widgets Packs added are checked (vanilla's own layout is vanilla's).
        boolean oursScreen = screen.getClass().getName().startsWith("gg.texturepacks");
        for (int i = 0; i < widgets.size(); i++) {
            for (int j = i + 1; j < widgets.size(); j++) {
                AbstractWidget a = widgets.get(i);
                AbstractWidget b = widgets.get(j);
                if (allowedOverlap(a, b)) continue;
                if (!oursScreen && !ours(a) && !ours(b)) continue;
                boolean hit = a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth()
                        && a.getY() < b.getY() + b.getHeight() && b.getY() < a.getY() + a.getHeight();
                if (hit) sb.append(describe(a)).append(" overlaps ").append(describe(b)).append("; ");
            }
        }
        // Labels that do not fit their button (vanilla scrolls them, which reads as cut text).
        if (oursScreen) {
            net.minecraft.client.gui.Font font = Minecraft.getInstance().font;
            for (AbstractWidget w : widgets) {
                if (!(w instanceof net.minecraft.client.gui.components.AbstractButton) || w.getWidth() <= 20) continue;
                if (font.width(w.getMessage()) > w.getWidth() - 4) sb.append(describe(w)).append(" text cut; ");
            }
        }
        return sb.toString();
    }

    private static void collect(List<? extends GuiEventListener> children, List<AbstractWidget> out) {
        for (GuiEventListener c : children) {
            if (c instanceof AbstractWidget w && Widgets.isShown(w) && w.getWidth() > 0 && w.getHeight() > 0) out.add(w);
            else if (c instanceof net.minecraft.client.gui.components.events.ContainerEventHandler h
                    && !(c instanceof net.minecraft.client.gui.components.AbstractSelectionList<?>)) collect(h.children(), out);
        }
    }

    /** The gallery's arrows sit on its thumbnail strip by design; vanilla's own lists hold their rows. */
    private static boolean allowedOverlap(AbstractWidget a, AbstractWidget b) {
        boolean galleryArrow = (a instanceof gg.texturepacks.mod.gui.pack.Gallery && isArrow(b)) || (b instanceof gg.texturepacks.mod.gui.pack.Gallery && isArrow(a));
        boolean list = a instanceof net.minecraft.client.gui.components.AbstractSelectionList<?> || b instanceof net.minecraft.client.gui.components.AbstractSelectionList<?>;
        return galleryArrow || list;
    }

    /** The widgets Packs adds to vanilla screens: the title screen icon and Browse Packs. */
    private static boolean ours(AbstractWidget w) {
        String label = w.getMessage().getString();
        return label.equals(Component.translatable("packs.browse").getString()) || label.equals(Component.translatable("packs.title.button").getString());
    }

    private static boolean isArrow(AbstractWidget w) {
        return w instanceof Button btn && (btn.getMessage().getString().equals("<") || btn.getMessage().getString().equals(">"));
    }

    private static String describe(AbstractWidget w) {
        String label = w.getMessage().getString();
        if (label.length() > 24) label = label.substring(0, 24);
        return w.getClass().getSimpleName() + "('" + label + "' " + w.getX() + "," + w.getY() + " " + w.getWidth() + "x" + w.getHeight() + ")";
    }

    // ------------------------------------------------------------------ narration helpers

    /** What the narrator would say for this widget (title, usage, hints), collected as text. */
    private static String narrate(AbstractWidget widget) {
        if (widget == null) return "";
        boolean focused = widget.isFocused();
        widget.setFocused(true);
        Collector out = new Collector();
        widget.updateNarration(out);
        widget.setFocused(focused);
        return out.text.toString().trim();
    }

    /** The first widget, at any depth (option lists too), whose label starts with {@code label}. */
    private static AbstractWidget find(List<? extends GuiEventListener> children, String label) {
        for (GuiEventListener c : children) {
            if (c instanceof AbstractWidget w && w.getMessage().getString().startsWith(label)) return w;
            if (c instanceof net.minecraft.client.gui.components.events.ContainerEventHandler h) {
                AbstractWidget found = find(h.children(), label);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String narrateEntry(net.minecraft.client.gui.narration.NarratableEntry entry) {
        Collector out = new Collector();
        entry.updateNarration(out);
        return out.text.toString().trim();
    }

    /** Clicks a widget found at any depth (option lists too) with real mouse input at its centre. */
    private static void clickWidget(ClientGameTestContext context, String label) {
        double[] at = context.computeOnClient(client -> {
            AbstractWidget w = find(Screens.current(client).children(), label);
            if (w == null) throw new AssertionError("no widget '" + label + "'");
            double scale = client.getWindow().getGuiScale();
            return new double[]{(w.getX() + w.getWidth() / 2.0) * scale, (w.getY() + w.getHeight() / 2.0) * scale};
        });
        context.getInput().setCursorPos(at[0], at[1]);
        context.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(2);
    }

    private static String narrateScreen(Screen screen) {
        return screen.getNarrationMessage().getString();
    }

    private static final class Collector implements NarrationElementOutput {
        final StringBuilder text = new StringBuilder();

        @Override
        public void add(NarratedElementType type, NarrationThunk<?> contents) {
            contents.getText(s -> text.append(s).append(". "));
        }

        @Override
        public NarrationElementOutput nest() {
            return this;
        }

        //? if >=26.3 {
        @Override
        public net.minecraft.client.gui.narration.NarrationTrigger narrationTrigger() {
            return net.minecraft.client.gui.narration.NarrationTrigger.KEYBOARD;
        }
        //?}
    }

    @SuppressWarnings("unchecked")
    private static <T> T widget(Minecraft client, Class<T> type) {
        for (GuiEventListener c : Screens.current(client).children()) {
            if (type.isInstance(c)) return (T) c;
        }
        throw new AssertionError("no " + type.getSimpleName());
    }

    // ------------------------------------------------------------------ world helpers

    /** Three Packs players and one other in front of us, and all four in the tab list. */
    private static void addPlayers(Minecraft client) {
        var me = client.player;
        double x = Math.floor(me.getX()) + 0.5;
        double y = me.getY();
        double z = Math.floor(me.getZ()) + 0.5;
        TestCompat.snap(me, x, y, z, 0f, 0f);
        me.setYHeadRot(0f);
        Object[][] fakes = {
                {QUIET, "Kofi", -3.0},
                {MEMBER, "Mirela", -1.5},
                {ENTHUSIAST, "Tenzing", 0.0},
                {STRANGER, "Inge", 1.5},
        };
        ClientPacketListener connection = client.getConnection();
        int id = 910_000;
        for (Object[] f : fakes) {
            GameProfile profile = new GameProfile((UUID) f[0], (String) f[1]);
            RemotePlayer p = new RemotePlayer(client.level, profile);
            p.setId(id++);
            TestCompat.snap(p, x - (double) f[2], y, z + 8.0, 180f, 0f);
            p.setYHeadRot(180f);
            p.yBodyRot = 180f;
            p.yBodyRotO = 180f;
            client.level.addEntity(p);
            addTabEntry(connection, profile, (UUID) f[0]);
        }
    }

    @SuppressWarnings("unchecked")
    private static void addTabEntry(ClientPacketListener connection, GameProfile profile, UUID id) {
        try {
            PlayerInfo info = new PlayerInfo(profile, false);
            Field map = ClientPacketListener.class.getDeclaredField("playerInfoMap");
            map.setAccessible(true);
            ((Map<UUID, PlayerInfo>) map.get(connection)).put(id, info);
            Field listed = ClientPacketListener.class.getDeclaredField("listedPlayers");
            listed.setAccessible(true);
            ((Collection<PlayerInfo>) listed.get(connection)).add(info);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not add a tab list entry", e);
        }
    }

    private static void lookAtMiddle(ClientGameTestContext context) {
        context.runOnClient(client -> {
            client.player.setYRot(0f);
            client.player.setXRot(0f);
            client.player.yRotO = 0f;
            client.player.xRotO = 0f;
            client.player.setYHeadRot(0f);
        });
        context.waitTicks(2);
    }

    private static void hideHud(Minecraft client, boolean hidden) {
        //? if >=26.2 {
        if (client.gui.hud.isHidden() != hidden) client.gui.hud.toggle();
        //?} else {
        /*client.options.hideGui = hidden;
        *///?}
    }

    private void openPlayers(ClientGameTestContext context) {
        context.setScreen(() -> new PacksScreen(null));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(2));
        context.waitFor(client -> ((PacksScreen) Screens.current(client)).players().rowCount() == 3, TIMEOUT);
        waitImages(context);
    }

    private static void clickRowGet(Minecraft client, int row) {
        for (GuiEventListener child : Screens.current(client).children()) {
            if (child instanceof PlayersPanel panel) {
                panel.pressGet(row);
                return;
            }
        }
        throw new AssertionError("no players panel");
    }

    /** The pack line and the Get label of a Players row (by reflection on the panel's rows). */
    @SuppressWarnings("unchecked")
    private static boolean rowActive(Minecraft client, int row) {
        for (GuiEventListener child : Screens.current(client).children()) {
            if (child instanceof PlayersPanel panel) {
                try {
                    Field rows = PlayersPanel.class.getDeclaredField("rows");
                    rows.setAccessible(true);
                    return ((List<PlayersPanel.Row>) rows.get(panel)).get(row).getActive;
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            }
        }
        throw new AssertionError("no players panel");
    }

    @SuppressWarnings("unchecked")
    private static String[] rowTexts(Minecraft client, int row) {
        for (GuiEventListener child : Screens.current(client).children()) {
            if (child instanceof PlayersPanel panel) {
                try {
                    Field rows = PlayersPanel.class.getDeclaredField("rows");
                    rows.setAccessible(true);
                    PlayersPanel.Row r = ((List<PlayersPanel.Row>) rows.get(panel)).get(row);
                    return new String[]{r.packLine.getString(), r.getLabel.getString()};
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            }
        }
        throw new AssertionError("no players panel");
    }

    // ------------------------------------------------------------------ shared helpers

    private void openLibrary(ClientGameTestContext context, String file) {
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(1));
        context.waitFor(client -> {
            PacksScreen s = (PacksScreen) Screens.current(client);
            if (s.library().items() == null) return false;
            for (LibraryScan.Item it : s.library().items()) if (it.file.equals(file)) return true;
            return false;
        }, TIMEOUT);
    }

    private static void clickGet(Minecraft client) {
        widget(client, gg.texturepacks.mod.gui.pack.ProgressButton.class).onPressForTest();
    }

    private static ModCard card(PacksCore core, String slug, int fmt) {
        try {
            return core.api().pack(slug, fmt).card;
        } catch (Exception e) {
            throw new AssertionError("fixture pack missing: " + slug, e);
        }
    }

    private void openPack(ClientGameTestContext context, ModCard card) {
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).openPack(card));
        context.waitFor(client -> Screens.current(client) instanceof PackScreen, TIMEOUT);
        context.waitTicks(4);
        waitImages(context);
    }

    private void switchAccount(ClientGameTestContext context, String account) {
        context.runOnClient(client -> PacksClient.coreOrNull().auth().signOut());
        context.waitTicks(3);
        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, account);
        context.runOnClient(client -> PacksClient.coreOrNull().auth().signIn());
        context.waitFor(client -> PacksClient.coreOrNull().auth().state().phase == AuthService.Phase.SIGNED_IN
                && PacksClient.coreOrNull().auth().state().me != null, TIMEOUT);
    }

    private static void removeInstall(ClientGameTestContext context, String slug) {
        context.runOnClient(client -> {
            PacksCore core = PacksClient.coreOrNull();
            for (Library.Entry e : core.library().allOf(slug)) {
                if (PackApplier.get().isSelected(e.file)) PackApplier.get().remove(e.file, e.title, null);
            }
        });
        waitApplied(context);
        context.runOnClient(client -> {
            PacksCore core = PacksClient.coreOrNull();
            for (Library.Entry e : core.library().allOf(slug)) {
                if (e.color != null) continue;
                try {
                    core.library().deleteManaged(core.game().resourcePacksDir(), e.file);
                } catch (IOException ex) {
                    throw new AssertionError(ex);
                }
            }
        });
        context.waitTicks(3);
    }

    private static void waitApplied(ClientGameTestContext context) {
        context.waitTicks(2);
        context.waitFor(client -> !PackApplier.get().busy() && !Screens.hasOverlay(client), TIMEOUT);
        context.waitTicks(3);
    }

    /** No installs, no pack selected from an earlier run (test run dir only); signed out. */
    private static void cleanState(ClientGameTestContext context) {
        context.runOnClient(client -> {
            PacksCore core = PacksClient.coreOrNull();
            core.auth().signOut();
            List<String> kept = new ArrayList<>();
            for (String id : PackApplier.get().stack()) if (PackStack.fileName(id) == null) kept.add(id);
            client.getResourcePackRepository().setSelected(kept);
            client.options.resourcePacks.clear();
            client.options.save();
            for (Library.Entry e : core.library().entries()) {
                try {
                    core.library().deleteManaged(core.game().resourcePacksDir(), e.file);
                } catch (IOException ex) {
                    throw new AssertionError(ex);
                }
            }
            for (String name : new String[]{"My Dewier copy.zip", "Dewier 140k (other version).zip", "X-ray Test.zip"}) {
                File f = new File(core.game().resourcePacksDir(), name);
                if (f.isFile()) f.delete();
            }
            core.editSettings(s -> {
                s.showIconsOnOthers = true;
                s.showMyIcon = true;
                s.sharePack = true;
                s.lookAtCard = true;
                s.streamerMode = false;
                s.autoSwitchProfiles = true;
            });
            core.profiles().remove("singleplayer");
            for (String slug : new String[]{DEWIER, BARE}) {
                GetFlow f = GetFlow.peek(slug);
                if (f != null) f.reset();
                GetFlow red = GetFlow.peek(slug, "red");
                if (red != null) red.reset();
            }
            SafeMode.setForTest(false);
        });
        context.waitTicks(5);
    }

    private static void waitSettled(ClientGameTestContext context) {
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen screen && screen.isSettled(), TIMEOUT);
        waitImages(context);
    }

    private static void waitImages(ClientGameTestContext context) {
        for (int round = 0; round < 2; round++) {
            context.waitTicks(3);
            context.waitFor(client -> {
                PacksCore core = PacksClient.coreOrNull();
                return core != null && core.images().pendingJobs() == 0 && Textures.get().queuedUploads() == 0;
            }, TIMEOUT);
        }
        context.waitTicks(6);
    }

    private static byte[] tinyPack() throws IOException {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("pack.mcmeta"));
            zip.write("{\"pack\":{\"pack_format\":34,\"description\":\"bench\"}}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        System.out.println("[packs-gametest] PASS " + what);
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
}
