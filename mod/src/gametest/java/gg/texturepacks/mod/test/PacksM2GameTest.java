package gg.texturepacks.mod.test;

import com.mojang.blaze3d.platform.InputConstants;
import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.fixtures.FixtureHttp;
import gg.texturepacks.mod.core.fixtures.FixtureSession;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.get.GetFlow;
import gg.texturepacks.mod.gui.FiltersScreen;
import gg.texturepacks.mod.gui.LinkScreen;
import gg.texturepacks.mod.gui.PacksScreen;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.Snackbar;
import gg.texturepacks.mod.gui.compat.Widgets;
import gg.texturepacks.mod.gui.discover.DiscoverState;
import gg.texturepacks.mod.gui.pack.PackScreen;
import gg.texturepacks.mod.gui.tex.Textures;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * M2 in the running game, fixture mode, real zips from fixtures/files (converted by the backend
 * converter): the offline account path, sign-in, every Get state, a real apply with one reload
 * (click to applied measured), Undo, the Library with an identified player file, the daily cap,
 * the link screen (streamer mode too) with the pending Get resuming after the browser approved,
 * the Account tab as a member and as a free account; plus the M1 review checks (textures freed on
 * a real Done click, Ctrl+B, the Filters popup at 854x480 with 12 tags). Screenshots go to
 * {@code -Dpacks.shots}; failures fail the run.
 */
@SuppressWarnings("UnstableApiUsage")
public class PacksM2GameTest implements FabricClientGameTest {
    private static final int TIMEOUT = 20 * 60;
    private static final String DEWIER = "dewier-140k";
    private static final String BARE = "bare-bones";

    private String mc;
    private Path out;

    @Override
    public void runTest(ClientGameTestContext context) {
        String only = System.getProperty("packs.gametest.only");
        if (only != null && !only.isEmpty() && !only.contains("m2")) return;
        context.waitForScreen(TitleScreen.class);
        mc = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
        String dir = System.getProperty("packs.shots");
        out = dir == null || dir.isEmpty() ? null : Paths.get(dir);
        System.clearProperty(FixtureSession.ACCOUNT_PROPERTY);
        context.waitFor(client -> PacksClient.coreOrNull() != null, TIMEOUT);
        cleanState(context);
        context.runOnClient(client -> setGuiScale(client, 2));
        PacksCore core = PacksClient.coreOrNull();
        int fmt = core.game().packFormat();
        ModCard dewier = card(core, DEWIER, fmt);
        ModCard bare = card(core, BARE, fmt);

        reviewChecks(context);

        // ---- Offline account (the dev session): browse only, one clear line, Get disabled.
        openPack(context, dewier);
        context.waitFor(client -> PacksClient.coreOrNull().auth().state().phase == AuthService.Phase.OFFLINE_ACCOUNT, TIMEOUT);
        context.waitTicks(3);
        shot(context, "gui2-get-offline-account");
        openAccountTab(context);
        shot(context, "gui2-account-offline");

        // ---- An online account that has not signed in yet: Sign in button.
        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, "member");
        context.runOnClient(client -> PacksClient.coreOrNull().auth().signOut());
        context.waitTicks(5);
        openAccountTab(context);
        shot(context, "gui2-account-signed-out");
        context.clickScreenButton("packs.account.sign_in");
        context.waitFor(client -> PacksClient.coreOrNull().auth().state().phase == AuthService.Phase.SIGNED_IN
                && PacksClient.coreOrNull().auth().state().me != null, TIMEOUT);
        context.waitTicks(5);
        check(true, "Sign in as a fixture member through the handshake (FixtureSession join, verify, token)");
        shot(context, "gui2-account-member");

        // ---- Real apply, no throttling: a 1.8.9 pack converted for this version, and a modern one.
        measure(context, dewier, "1.8.9 pack converted by the backend converter");
        shot(context, "gui2-get-applied-toast");
        List<String> withDewier = context.computeOnClient(client -> PackApplier.get().stack());
        measure(context, bare, "modern pack (" + (fmt >= 97 ? "1.21.11 pack converted" : "native") + ")");

        // ---- Undo from the snackbar: the previous stack comes back, one reload.
        undoCheck(context, withDewier);

        // ---- Library: our two installs plus the player's own copy of Dewier (identified by sha256).
        context.runOnClient(client -> copyPlayerFile(PacksClient.coreOrNull()));
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(1));
        context.waitFor(client -> {
            PacksScreen s = (PacksScreen) Screens.current(client);
            return s.library().items() != null && s.library().rowCount() >= 3;
        }, TIMEOUT);
        waitImages(context);
        long identified = context.computeOnClient(client -> ((PacksScreen) Screens.current(client)).library().items().stream()
                .filter(i -> !i.managed() && i.card != null && DEWIER.equals(i.card.slug)).count());
        check(identified == 1, "the player's own Dewier zip is recognised through /packs/identify, found " + identified);
        shot(context, "gui2-library");
        // Apply from the Library (the converted file is already there: no download, one reload).
        int before = context.computeOnClient(client -> PackApplier.get().reloads());
        boolean bareOff = context.computeOnClient(client -> !PackApplier.get().isSelected(PacksClient.coreOrNull().library().bySlug(BARE).file));
        check(bareOff, "after Undo the second pack is off again");
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).library()
                .pressPrimary(PacksClient.coreOrNull().library().bySlug(BARE).file));
        waitApplied(context);
        int after = context.computeOnClient(client -> PackApplier.get().reloads());
        boolean bareOn = context.computeOnClient(client -> PackApplier.get().isSelected(PacksClient.coreOrNull().library().bySlug(BARE).file));
        check(after == before + 1 && bareOn, "Library Apply turns the pack on with exactly one reload (" + (after - before) + ")");
        context.waitTicks(4);
        shot(context, "gui2-library-applied");

        // ---- Get states, slowed down: Preparing with the server's eta, Downloading %, Applying, Applied.
        getStates(context, bare);

        // ---- The daily cap (free account at its limit): red line, reset time, Enthusiasts line and button.
        switchAccount(context, "capped");
        removeInstall(context, DEWIER);
        openPack(context, dewier);
        clickGet(context);
        context.waitFor(client -> GetFlow.peek(DEWIER).stage() == GetFlow.Stage.ERROR, TIMEOUT);
        context.waitTicks(3);
        check("daily-packs".equals(context.computeOnClient(client -> GetFlow.peek(DEWIER).errorCode())), "the cap answer reaches the page");
        shot(context, "gui2-get-cap-reached");

        // ---- Free account: meters and the one Pack Enthusiasts button.
        switchAccount(context, "free");
        openAccountTab(context);
        shot(context, "gui2-account-free");

        // ---- Link: an unlinked player clicks Get; the link screen shows the code and QR; the
        // browser approves (the fixture after 6 s); the screen closes and the Get continues.
        context.runOnClient(client -> PacksClient.coreOrNull().auth().signOut());
        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, "link");
        System.setProperty("packs.fixtures.linkAfterMs", "6000");
        context.runOnClient(client -> GetFlow.peek(DEWIER).reset());
        openPack(context, dewier);
        clickGet(context);
        context.waitFor(client -> Screens.current(client) instanceof LinkScreen, TIMEOUT);
        context.waitTicks(10);
        shot(context, "gui2-link");
        context.runOnClient(client -> PacksClient.coreOrNull().editSettings(s -> s.streamerMode = true));
        context.runOnClient(client -> TestCompat.resize(client, Screens.current(client)));
        context.waitTicks(3);
        shot(context, "gui2-link-streamer");
        context.runOnClient(client -> PacksClient.coreOrNull().editSettings(s -> s.streamerMode = false));
        context.waitFor(client -> Screens.current(client) instanceof PackScreen, TIMEOUT);
        context.waitTicks(12);
        shot(context, "gui2-linked-toast");
        check(true, "the link screen closes by itself after the browser approved");
        waitApplied(context);
        check(context.computeOnClient(client -> GetFlow.peek(DEWIER).stage() == GetFlow.Stage.DONE),
                "the Get that needed the link continued and applied");
        System.clearProperty("packs.fixtures.linkAfterMs");

        // A smaller window: the link screen and the Account tab at 854x480, GUI scale 2 (427x240).
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(5);
        context.runOnClient(client -> PacksClient.coreOrNull().auth().signOut());
        context.waitTicks(3);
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
        shot(context, "854x480-gui2-link");
        context.waitFor(client -> PacksClient.coreOrNull().auth().state().phase == AuthService.Phase.SIGNED_IN, TIMEOUT);
        switchAccount(context, "member");
        openAccountTab(context);
        shot(context, "854x480-gui2-account-member");
        context.getInput().resizeWindow(1920, 1080);
        context.waitTicks(5);

        System.clearProperty(FixtureSession.ACCOUNT_PROPERTY);
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(TitleScreen::new);
        System.out.println("[packs-gametest] M2 checks passed on " + mc);
    }

    // ------------------------------------------------------------------ scenarios

    /** Get on a pack, nothing slowed: the time from the click to the reload finishing, and exactly one reload. */
    private void measure(ClientGameTestContext context, ModCard card, String what) {
        openPack(context, card);
        int before = context.computeOnClient(client -> PackApplier.get().reloads());
        clickGet(context);
        waitApplied(context);
        int after = context.computeOnClient(client -> PackApplier.get().reloads());
        long total = context.computeOnClient(client -> PackApplier.get().lastClickToAppliedMs());
        long reload = context.computeOnClient(client -> PackApplier.get().lastReloadMs());
        String file = context.computeOnClient(client -> PacksClient.coreOrNull().library().bySlug(card.slug).file);
        List<String> stack = context.computeOnClient(client -> PackApplier.get().stack());
        check(after == before + 1, card.slug + ": one reload for one Get (" + (after - before) + ")");
        check(stack.get(stack.size() - 1).equals(PackStack.fileId(file)) || stack.get(stack.size() - 2).equals(PackStack.fileId(file)),
                card.slug + ": the new pack is on top of the stack " + stack);
        System.out.println("[packs-gametest] TIMING " + mc + " " + card.slug + " (" + what + "): click to applied " + total
                + " ms, of which resource reload " + reload + " ms");
        context.waitTicks(5);
    }

    /** {@code expected}: the stack before the last apply, with the full pack that apply replaced. */
    private void undoCheck(ClientGameTestContext context, List<String> expected) {
        List<String> before = context.computeOnClient(client -> PackApplier.get().stack());
        int reloads = context.computeOnClient(client -> PackApplier.get().reloads());
        boolean active = context.computeOnClient(client -> Snackbar.active());
        check(active, "the Undo note shows after an apply");
        context.runOnClient(client -> PackApplier.get().undo(null));
        waitApplied(context);
        List<String> after = context.computeOnClient(client -> PackApplier.get().stack());
        int reloadsAfter = context.computeOnClient(client -> PackApplier.get().reloads());
        check(!after.equals(before) && after.equals(expected), "Undo restores the stack before the last apply " + after);
        check(reloadsAfter == reloads + 1, "Undo makes one reload");
    }

    private void getStates(ClientGameTestContext context, ModCard bare) {
        removeInstall(context, BARE);
        context.runOnClient(client -> {
            System.setProperty("packs.fixtures.prepareMs", "4000");
            System.setProperty("packs.fixtures.bandwidth", "1500000");
            if (PacksClient.coreOrNull().http().transport() instanceof FixtureHttp f) f.resetPreparation();
            GetFlow.of(bare).reset();
        });
        openPack(context, bare);
        shot(context, "gui2-get-idle");
        clickGet(context);
        context.waitFor(client -> GetFlow.peek(BARE).stage() == GetFlow.Stage.PREPARING, TIMEOUT);
        context.waitTicks(4);
        shot(context, "gui2-get-preparing");
        context.waitFor(client -> GetFlow.peek(BARE).stage() == GetFlow.Stage.DOWNLOADING && GetFlow.peek(BARE).progress() > 0.35f, TIMEOUT);
        shot(context, "gui2-get-downloading");
        context.waitFor(client -> GetFlow.peek(BARE).stage() == GetFlow.Stage.APPLYING || GetFlow.peek(BARE).stage() == GetFlow.Stage.DONE, TIMEOUT);
        context.waitTicks(1);
        shot(context, "gui2-get-applying");
        waitApplied(context);
        context.waitTicks(4);
        shot(context, "gui2-get-applied");
        System.clearProperty("packs.fixtures.prepareMs");
        System.clearProperty("packs.fixtures.bandwidth");
    }

    /** M1 review points that need the running game. */
    private void reviewChecks(ClientGameTestContext context) {
        // Textures are released when Packs is closed with a real Done click.
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen s && s.isSettled(), TIMEOUT);
        waitImages(context);
        int live = context.computeOnClient(client -> Textures.get().liveTextures());
        context.clickScreenButton("gui.done");
        context.waitTicks(3);
        int left = context.computeOnClient(client -> Textures.get().liveTextures());
        check(left <= Textures.KEEP_ON_CLOSE, "Done releases textures: " + live + " live before, " + left + " after");

        // Ctrl+B is the narrator toggle: Packs stays closed.
        context.setScreen(TitleScreen::new);
        context.waitTicks(3);
        context.getInput().holdControl();
        context.getInput().pressKey(InputConstants.KEY_B);
        context.getInput().releaseControl();
        context.waitTicks(3);
        boolean opened = context.computeOnClient(client -> Screens.current(client) instanceof PacksScreen);
        // Turn the narrator back off if the toggle went through.
        context.runOnClient(client -> client.options.narrator().set(net.minecraft.client.NarratorStatus.OFF));
        check(!opened, "Ctrl+B does not open Packs");
        context.setScreen(TitleScreen::new);

        // The Filters popup fits a 240 px tall window with 12 tags: Reset and Done stay on screen.
        System.setProperty("packs.fixtures.filters", "filters-many.json");
        context.runOnClient(client -> PacksClient.coreOrNull().json().clearMemory());
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(5);
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen s && s.isSettled(), TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).openFilters());
        context.waitFor(client -> Screens.current(client) instanceof FiltersScreen, TIMEOUT);
        context.waitTicks(10);
        int lowest = context.computeOnClient(client -> {
            int max = 0;
            for (var child : Screens.current(client).children()) {
                if (child instanceof Button b && Widgets.isShown(b)) max = Math.max(max, b.getY() + b.getHeight());
            }
            return max;
        });
        int screenH = context.computeOnClient(client -> Screens.current(client).height);
        shot(context, "854x480-gui2-filters-12-tags");
        check(lowest <= screenH, "Filters buttons on screen at 240 px: lowest button ends at " + lowest + " of " + screenH);
        context.runOnClient(client -> Screens.current(client).onClose());
        System.clearProperty("packs.fixtures.filters");
        context.runOnClient(client -> PacksClient.coreOrNull().json().clearMemory());
        context.getInput().resizeWindow(1920, 1080);
        context.waitTicks(5);
        context.setScreen(TitleScreen::new);
    }

    // ------------------------------------------------------------------ helpers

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

    private void openAccountTab(ClientGameTestContext context) {
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(3));
        context.waitTicks(10);
        waitImages(context);
    }

    /** Clicks Get the way a player does: the pointer moves onto the button and the left button is pressed. */
    private static void clickGet(ClientGameTestContext context) {
        double[] at = context.computeOnClient(client -> {
            PackScreen screen = (PackScreen) Screens.current(client);
            double scale = client.getWindow().getGuiScale();
            for (var child : screen.children()) {
                if (child instanceof gg.texturepacks.mod.gui.pack.ProgressButton b) {
                    return new double[]{(b.getX() + b.getWidth() / 2.0) * scale, (b.getY() + b.getHeight() / 2.0) * scale};
                }
            }
            throw new AssertionError("no Get button");
        });
        context.getInput().setCursorPos(at[0], at[1]);
        context.waitTicks(1);
        context.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(1);
    }

    /** The flow and the reload are done and the loading overlay is gone. */
    private static void waitApplied(ClientGameTestContext context) {
        context.waitTicks(2);
        context.waitFor(client -> !PackApplier.get().busy() && !Screens.hasOverlay(client)
                && GetFlowIdle.all(), TIMEOUT);
        context.waitTicks(3);
    }

    private void switchAccount(ClientGameTestContext context, String account) {
        context.runOnClient(client -> PacksClient.coreOrNull().auth().signOut());
        context.waitTicks(3);
        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, account);
        context.runOnClient(client -> PacksClient.coreOrNull().auth().signIn());
        context.waitFor(client -> PacksClient.coreOrNull().auth().state().phase == AuthService.Phase.SIGNED_IN
                && PacksClient.coreOrNull().auth().state().me != null, TIMEOUT);
    }

    /** Takes a pack of ours out of the stack and deletes its files (test setup between scenarios). */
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
                try {
                    core.library().deleteManaged(core.game().resourcePacksDir(), e.file);
                } catch (IOException ex) {
                    throw new AssertionError(ex);
                }
            }
            GetFlow flow = GetFlow.peek(slug);
            if (flow != null) flow.reset();
        });
    }

    /** The player's own copy of a pack (not installed by Packs), for the Library's identify. */
    private static void copyPlayerFile(PacksCore core) {
        try {
            Path src = Paths.get(System.getProperty("packs.api").substring("fixtures:".length()), "files", "dewier-140k-original.zip");
            Files.copy(src, core.game().resourcePacksDir().toPath().resolve("My Dewier copy.zip"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    /** A clean run: no installs, no sign-in, no pack selected from an earlier run (test run dir only). */
    private static void cleanState(ClientGameTestContext context) {
        context.runOnClient(client -> {
            PacksCore core = PacksClient.coreOrNull();
            core.auth().signOut();
            List<String> stack = PackApplier.get().stack();
            List<String> kept = new java.util.ArrayList<>();
            for (String id : stack) if (PackStack.fileName(id) == null) kept.add(id);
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
            File player = new File(core.game().resourcePacksDir(), "My Dewier copy.zip");
            if (player.isFile()) player.delete();
        });
        context.waitTicks(5);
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

    /** No Get flow is running. */
    static final class GetFlowIdle {
        static boolean all() {
            for (String slug : new String[]{DEWIER, BARE}) {
                GetFlow f = GetFlow.peek(slug);
                if (f != null && f.running()) return false;
            }
            return true;
        }
    }
}
