package gg.texturepacks.mod.test;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.InputConstants;
import gg.texturepacks.mod.ClientHooks;
import gg.texturepacks.mod.KeyCheck;
import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.apply.SeamlessReload;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.fixtures.FixtureHttp;
import gg.texturepacks.mod.core.fixtures.FixtureSession;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.get.GetFlow;
import gg.texturepacks.mod.gui.PacksScreen;
import gg.texturepacks.mod.gui.PacksSettingsScreen;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.WhatPacksSendsScreen;
import gg.texturepacks.mod.gui.discover.DiscoverState;
import gg.texturepacks.mod.gui.pack.PackScreen;
import gg.texturepacks.mod.gui.pack.RecolorScreen;
import gg.texturepacks.mod.gui.tex.Textures;
import gg.texturepacks.mod.safety.SafeMode;
import gg.texturepacks.mod.social.Badges;
import gg.texturepacks.mod.social.LookAtCard;
import gg.texturepacks.mod.social.Sharing;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.network.chat.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * P1 (final review) in the running game, fixture mode: a Pack Enthusiast is offered the weekly
 * pick (never the subscription) for a private pack; Mojang's own refusals are named; seamless
 * apply keeps the screen with a slim bar (no Mojang screen, no fade) and falls back to vanilla's
 * loading screen when turned off; the look-at card keeps out of fights; the first start's key
 * check leaves the Packs key unbound when B is taken; small counts, the profile button outside a
 * world and grey picture tiles are gone; your own tab list row shows your icon; a dropped download
 * resumes with Range. Also takes the gallery shots (default look) for docs/gallery. Failures fail
 * the run ({@code -Ppacks.gametest.only=p1} runs only this).
 */
@SuppressWarnings("UnstableApiUsage")
public class PacksP1GameTest implements FabricClientGameTest {
    private static final int TIMEOUT = 20 * 60;
    private static final String DEWIER = "dewier-140k";
    private static final String FLXME = "flxme-50k";
    private static final String RECOLOR_PACK = "dewier-100k";
    /** A Pack Enthusiasts private pack in the fixtures. */
    private static final String PRIVATE = "big-w-32x";
    private static final UUID ENTHUSIAST = UUID.fromString("0a1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f11");
    private static final UUID MEMBER = UUID.fromString("0b1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f12");
    private static final UUID QUIET = UUID.fromString("0c1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f13");
    private static final UUID STRANGER = UUID.fromString("0d1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f14");
    /** Vanilla's loading screen colour (Mojang red). */
    private static final int BRAND = 0xEF323D;
    /** Vanilla's missing texture magenta. */
    private static final int MISSING = 0xF800F8;

    private String mc;
    private Path out;
    private final List<String> timings = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext context) {
        String only = System.getProperty("packs.gametest.only");
        if (only != null && !only.isEmpty() && !only.contains("p1")) return;
        context.waitForScreen(TitleScreen.class);
        mc = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
        String dir = System.getProperty("packs.shots");
        out = dir == null || dir.isEmpty() ? null : Paths.get(dir);
        context.waitFor(client -> PacksClient.coreOrNull() != null, TIMEOUT);
        context.runOnClient(client -> setGuiScale(client, 2));
        cleanState(context);
        PacksCore core = PacksClient.coreOrNull();
        int fmt = core.game().packFormat();
        FixtureHttp fixtures = (FixtureHttp) core.http().transport();

        // ---- The first start's key check ran once the core was there; run it again as a first
        // start: vanilla's F3 combos (F3+B on 26.x) are no clash, so the Packs key keeps B.
        check(context.computeOnClient(client -> PacksClient.coreOrNull().settings().keyChecked), "the first start's key check ran");
        context.runOnClient(client -> {
            ClientHooks.openKey().setKey(ClientHooks.openKey().getDefaultKey());
            KeyMapping.resetMapping();
            PacksClient.coreOrNull().editSettings(s -> s.keyChecked = false);
            KeyCheck.firstStart(client, PacksClient.coreOrNull());
        });
        check(context.computeOnClient(client -> PacksClient.coreOrNull().settings().keyChecked), "the check runs once per game folder");
        check(context.computeOnClient(client -> !ClientHooks.openKey().isUnbound()), "without a clash the Packs key keeps B (F3 combos do not count)");

        // ---- Gallery shots in the default (grey) look, signed in, before anything is applied.
        switchAccount(context, "member");
        gallery(context, core, fmt);

        // ---- Review item 7: the Packs key steps aside when B is taken.
        keyClash(context);

        // ---- Review item 4: a Pack Enthusiast is offered the weekly pick, never the subscription.
        enthusiastPick(context, core, fmt);

        // ---- Review item 14: Mojang's own refusals are named.
        mojangRefusals(context, core, fmt);

        // ---- Review item 12: small numbers, card meta, picture tiles, the profile button.
        socialProof(context, core, fmt);

        // ---- Review item 13: a dropped download resumes with Range (in game).
        switchAccount(context, "member");
        resume(context, fixtures, card(core, DEWIER, fmt));

        // ---- Review item 5: seamless apply, and vanilla's loading screen with the setting off.
        seamless(context, card(core, "bare-bones", fmt));

        // ---- World: the look-at card in PvP, your own tab list icon, the profile button, in-world apply.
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
            context.runOnClient(PacksP1GameTest::addPlayers);
            context.waitFor(client -> PacksClient.coreOrNull().presence().get(ENTHUSIAST) != null, TIMEOUT);
            lookAtCardInFights(context, world);
            ownTabIcon(context);
            worldGallery(context);
            libraryInWorld(context);
            seamlessInWorld(context, card(core, DEWIER, fmt));
            context.setScreen(() -> null);
        }
        System.clearProperty(FixtureSession.ACCOUNT_PROPERTY);
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(TitleScreen::new);
        for (String t : timings) System.out.println("[packs-gametest] TIMING " + mc + " " + t);
        System.out.println("[packs-gametest] P1 checks passed on " + mc);
    }

    // ------------------------------------------------------------------ key check (review item 7)

    private void keyClash(ClientGameTestContext context) {
        KeyMapping fake = context.computeOnClient(client -> new KeyMapping("key.packs.test_waypoint", ClientHooks.keyboard(), InputConstants.KEY_B, ClientHooks.category()));
        String other = context.computeOnClient(client -> {
            KeyMapping clash = KeyCheck.resolve(client, ClientHooks.openKey(), new KeyMapping[]{ClientHooks.openKey(), fake});
            return clash == null ? null : clash.getName();
        });
        check("key.packs.test_waypoint".equals(other), "another mapping on B is found (" + other + ")");
        check(context.computeOnClient(client -> ClientHooks.openKey().isUnbound()), "the Packs key is left unbound when B is taken");
        context.waitTicks(10);
        shot(context, "gui2-key-unbound-toast");
        check(context.computeOnClient(client -> KeyCheck.conflict(ClientHooks.openKey(), new KeyMapping[]{ClientHooks.openKey(), fake}) == null),
                "an unbound Packs key clashes with nothing");
        // Back to B for the rest of the run (the title icon and Browse Packs have their own M1 checks).
        context.runOnClient(client -> {
            fake.setKey(InputConstants.UNKNOWN);
            ClientHooks.openKey().setKey(ClientHooks.openKey().getDefaultKey());
            KeyMapping.resetMapping();
            client.options.save();
        });
        context.setScreen(TitleScreen::new);
        check(context.computeOnClient(client -> !ClientHooks.openKey().isUnbound()), "the Packs key is B again for the rest of the run");
        context.runOnClient(PacksP1GameTest::clearToasts);
    }

    // ------------------------------------------------------------------ gallery (default look)

    private void gallery(ClientGameTestContext context, PacksCore core, int fmt) {
        context.runOnClient(client -> PacksClient.coreOrNull().recents().clear());
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen s && s.isSettled(), TIMEOUT);
        waitImages(context);
        context.getInput().setCursorPos(2, 2);
        context.waitTicks(2);
        shot(context, "gallery-01-discover");
        openPack(context, card(core, FLXME, fmt));
        shot(context, "gallery-02-pack-page");
        openPack(context, card(core, RECOLOR_PACK, fmt));
        context.clickScreenButton("packs.pack.recolor");
        context.waitFor(client -> Screens.current(client) instanceof RecolorScreen, TIMEOUT);
        context.runOnClient(client -> ((RecolorScreen) Screens.current(client)).pickForTest("red"));
        context.waitFor(client -> ((RecolorScreen) Screens.current(client)).previewReady(), TIMEOUT);
        waitImages(context);
        shot(context, "gallery-04-recolor");
        context.setScreen(TitleScreen::new);
    }

    private void worldGallery(ClientGameTestContext context) {
        context.setScreen(() -> null);
        lookAtMiddle(context);
        context.waitFor(client -> DEWIER.equals(LookAtCard.shownSlug()), TIMEOUT);
        waitImages(context);
        context.getInput().holdKey(o -> o.keyPlayerList);
        context.waitTicks(5);
        shot(context, "gallery-05-look-card");
        context.getInput().releaseKey(o -> o.keyPlayerList);
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(null));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(2));
        context.waitFor(client -> ((PacksScreen) Screens.current(client)).players().rowCount() == 3, TIMEOUT);
        waitImages(context);
        shot(context, "gallery-06-players");
        context.setScreen(() -> null);
    }

    // ------------------------------------------------------------------ review item 4

    private void enthusiastPick(ClientGameTestContext context, PacksCore core, int fmt) {
        switchAccount(context, "member");
        ModCard gold = card(core, PRIVATE, fmt);
        check(gold.enthusiast, PRIVATE + " is a Pack Enthusiasts pack in the fixtures");
        openPack(context, gold);
        clickGet(context);
        context.waitFor(client -> GetFlow.peek(PRIVATE).stage() == GetFlow.Stage.ERROR, TIMEOUT);
        context.waitTicks(3);
        String status = context.computeOnClient(client -> ((PackScreen) Screens.current(client)).statusText());
        check(status.contains(tr("packs.get.pick_unlock")) && !status.contains(tr("packs.enthusiasts.get")),
                "a member with a pick left is offered the weekly pick, not the subscription (" + status + ")");
        shot(context, "gui2-pack-enthusiast-pick");

        System.setProperty("packs.fixtures.pick", "used");
        try {
            context.runOnClient(client -> GetFlow.peek(PRIVATE).reset());
            openPack(context, gold);
            clickGet(context);
            context.waitFor(client -> GetFlow.peek(PRIVATE).stage() == GetFlow.Stage.ERROR, TIMEOUT);
            context.waitTicks(3);
            status = context.computeOnClient(client -> ((PackScreen) Screens.current(client)).statusText());
            String nextPick = tr("packs.get.pick_next", "").trim();
            check(status.contains(nextPick) && !status.contains(tr("packs.enthusiasts.get")) && !status.contains("[" + tr("packs.action.retry") + "]"),
                    "a member whose pick is spent sees when the next one comes (" + status + ")");
            shot(context, "gui2-pack-enthusiast-next-pick");
        } finally {
            System.clearProperty("packs.fixtures.pick");
        }

        // Not a member: the subscription is the answer.
        ApiException notMember = ApiException.fromResponse(403,
                "{\"error\":\"enthusiasts-only\",\"member\":false,\"unlockable\":false,\"nextPickAt\":null}".getBytes(java.nio.charset.StandardCharsets.UTF_8), 0);
        PackScreen.Problem p = PackScreen.Problem.of("enthusiasts-only", notMember, gold);
        check(p.action != null && p.action.getString().equals(tr("packs.enthusiasts.get")), "a player without Pack Enthusiasts is offered it");
        context.runOnClient(client -> GetFlow.peek(PRIVATE).reset());
    }

    // ------------------------------------------------------------------ review item 14

    private void mojangRefusals(ClientGameTestContext context, PacksCore core, int fmt) {
        ModCard flxme = card(core, FLXME, fmt);
        for (String[] account : new String[][]{{"multiplayer-off", "packs.get.multiplayer_off"}, {"banned", "packs.get.banned"}}) {
            context.runOnClient(client -> PacksClient.coreOrNull().auth().signOut());
            context.waitTicks(3);
            System.setProperty(FixtureSession.ACCOUNT_PROPERTY, account[0]);
            context.runOnClient(client -> {
                GetFlow f = GetFlow.peek(FLXME);
                if (f != null) f.reset();
            });
            openPack(context, flxme);
            clickGet(context);
            context.waitFor(client -> GetFlow.peek(FLXME).stage() == GetFlow.Stage.ERROR, TIMEOUT);
            context.waitTicks(3);
            String status = context.computeOnClient(client -> ((PackScreen) Screens.current(client)).statusText());
            check(status.contains(tr(account[1])) && !status.contains(tr("packs.get.not_verified")),
                    "Mojang's " + account[0] + " refusal is named (" + status + ")");
            shot(context, "gui2-pack-mojang-" + account[0]);
        }
        context.runOnClient(client -> GetFlow.peek(FLXME).reset());
        System.clearProperty(FixtureSession.ACCOUNT_PROPERTY);
    }

    // ------------------------------------------------------------------ review item 12

    private void socialProof(ClientGameTestContext context, PacksCore core, int fmt) {
        ModCard flxme = card(core, FLXME, fmt);
        check("16x".equals(Ui.cardMeta(flxme)), "cards show only the resolution (" + Ui.cardMeta(flxme) + ")");
        openPack(context, flxme);
        String stats = context.computeOnClient(client -> ((PackScreen) Screens.current(client)).statsLine());
        check(stats.isEmpty(), "5 downloads and 0 likes are not shown on the pack page ('" + stats + "')");
        // A popular pack (a card without a detail file, so its numbers stay as given).
        ModCard popular = card(core, FLXME, fmt);
        popular.slug = "test-popular-pack";
        popular.downloads = 5120;
        popular.likes = 12;
        context.setScreen(() -> new PackScreen(new PacksScreen(new TitleScreen()), popular));
        context.waitFor(client -> Screens.current(client) instanceof PackScreen p && p.card() == popular, TIMEOUT);
        context.waitTicks(3);
        stats = context.computeOnClient(client -> ((PackScreen) Screens.current(client)).statsLine());
        check(stats.contains("5,120") || stats.contains("5120") || stats.contains("5.1"), "large counts are shown ('" + stats + "')");
        check(stats.contains("12"), "likes from one on are shown ('" + stats + "')");

        // A pack without a thumbnail: its icon on a dark tile, also on a hovered card.
        ModCard bare = card(core, "bare-bones", fmt);
        check(bare.thumb == null, "bare-bones has no thumbnail in the fixtures");
        context.runOnClient(client -> PacksClient.coreOrNull().recents().clear());
        openPack(context, bare);
        shot(context, "gui2-pack-no-picture");
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen s && s.isSettled(), TIMEOUT);
        waitImages(context);
        // The first card of the first row (Recently viewed: Bare Bones), hovered.
        int[] pic = context.computeOnClient(client -> ((PacksScreen) Screens.current(client)).discover().panel().firstCardPictureForTest());
        int scale = guiScale(context);
        context.getInput().setCursorPos((pic[0] + pic[2] / 2.0) * scale, (pic[1] + pic[3] / 2.0) * scale);
        context.waitTicks(5);
        Path shotPath = shot(context, "gui2-discover-no-picture-hover");
        // Inside the tile, next to the frame (the icon sits in the middle).
        int[] px = pixel(shotPath, (pic[0] + 6) * scale, (pic[1] + 6) * scale);
        check(px[0] + px[1] + px[2] < 3 * 60, "a hovered card without a picture is dark, not a light grey block (" + rgb(px) + ")");
        int[] frame = pixel(shotPath, pic[0] * scale, (pic[1] + pic[3] / 2) * scale);
        check(frame[0] > 200 && frame[1] > 200 && frame[2] > 200, "the hovered card keeps its white frame (" + rgb(frame) + ")");
        context.getInput().setCursorPos(2, 2);

        // Library outside a world: no "Use for this server".
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(1));
        context.waitTicks(5);
        check(context.computeOnClient(client -> !((PacksScreen) Screens.current(client)).library().profileVisible()),
                "outside a world the Library has no Use for this server button");
        shot(context, "gui2-library-title");
        context.setScreen(TitleScreen::new);
    }

    private void libraryInWorld(ClientGameTestContext context) {
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(null));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(1));
        context.waitTicks(25);
        check(context.computeOnClient(client -> ((PacksScreen) Screens.current(client)).library().profileVisible()),
                "in a world the Library offers Use for singleplayer");
        context.setScreen(() -> null);
    }

    // ------------------------------------------------------------------ review item 13

    private void resume(ClientGameTestContext context, FixtureHttp fixtures, ModCard dewier) {
        removeInstall(context, DEWIER);
        fixtures.resetDrops();
        fixtures.rangeRequests.clear();
        System.setProperty("packs.fixtures.dropAt", "3000000");
        try {
            openPack(context, dewier);
            int before = context.computeOnClient(client -> PackApplier.get().reloads());
            clickGet(context);
            context.waitFor(client -> GetFlow.peek(DEWIER).stage() == GetFlow.Stage.DONE || GetFlow.peek(DEWIER).stage() == GetFlow.Stage.ERROR, TIMEOUT);
            waitApplied(context);
            int after = context.computeOnClient(client -> PackApplier.get().reloads());
            List<String> ranges = new ArrayList<>(fixtures.rangeRequests);
            check(context.computeOnClient(client -> GetFlow.peek(DEWIER).stage() == GetFlow.Stage.DONE), "the Get finished after the connection dropped");
            check(ranges.size() == 2 && "full".equals(ranges.get(0)) && "bytes=3000000-".equals(ranges.get(1)),
                    "the download resumed from byte 3000000 with Range (" + ranges + ")");
            check(after == before + 1, "still exactly one reload (" + (after - before) + ")");
        } finally {
            System.clearProperty("packs.fixtures.dropAt");
        }
        removeInstall(context, DEWIER);
        context.runOnClient(client -> GetFlow.peek(DEWIER).reset());
    }

    // ------------------------------------------------------------------ review item 5

    private void seamless(ClientGameTestContext context, ModCard bare) {
        removeInstall(context, "bare-bones");
        openPack(context, bare);
        int claimed = SeamlessReload.claimed;
        int finished = SeamlessReload.finished;
        clickGet(context);
        context.waitFor(client -> Screens.hasOverlay(client) || GetFlow.peek("bare-bones").stage() == GetFlow.Stage.DONE, TIMEOUT);
        boolean ours = context.computeOnClient(client -> Screens.overlay(client) instanceof LoadingOverlay) && SeamlessReload.claimed == claimed + 1;
        // Frames during the reload: the Packs screen stays, a slim bar, never the Mojang screen.
        List<Path> frames = new ArrayList<>();
        for (int i = 0; i < 12 && context.computeOnClient(Screens::hasOverlay); i++) {
            frames.add(shot(context, "gui2-seamless-" + (i + 1)));
        }
        waitApplied(context);
        check(ours, "Packs' reload got the seamless overlay (" + SeamlessReload.claimed + " claimed)");
        check(!frames.isEmpty(), "frames were captured during the reload (" + frames.size() + ")");
        for (Path f : frames) {
            double red = brandShare(f);
            check(red < 0.05, "no Mojang loading screen in " + f.getFileName() + " (" + Math.round(red * 100) + "% brand red)");
            double missing = missingShare(f);
            check(missing < 0.001, "no missing-texture sprites mid-reload in " + f.getFileName() + " (" + String.format(java.util.Locale.ROOT, "%.2f", missing * 100) + "% magenta)");
        }
        check(SeamlessReload.finished == finished + 1, "the hook ended the reload itself (no fade out)");
        check(SeamlessReload.fallbacks == 0, "the hook never fell back to vanilla");
        long total = context.computeOnClient(client -> PackApplier.get().lastClickToAppliedMs());
        long reload = context.computeOnClient(client -> PackApplier.get().lastReloadMs());
        timings.add("seamless Get of Bare Bones: " + total + " ms click to applied, reload " + reload + " ms");
        check(context.computeOnClient(client -> Screens.current(client) instanceof PackScreen), "the pack page is still there after the reload");
        shot(context, "gui2-seamless-done");

        // The overlay is gone with the reload: the next frame after the end has no overlay.
        int claimedNow = SeamlessReload.claimed;
        context.runOnClient(client -> PackApplier.get().undo(null));
        context.waitTicks(2);
        context.waitFor(client -> !PackApplier.get().busy(), TIMEOUT);
        context.waitTicks(1);
        check(!context.computeOnClient(Screens::hasOverlay), "no fade out: the overlay leaves with the reload");
        check(SeamlessReload.claimed == claimedNow + 1, "Undo reloads seamlessly too");
        waitApplied(context);

        // Setting off: vanilla's loading screen (the fallback path).
        context.runOnClient(client -> PacksClient.coreOrNull().editSettings(s -> s.seamlessApply = false));
        int claimedOff = SeamlessReload.claimed;
        context.runOnClient(client -> {
            Library.Entry e = PacksClient.coreOrNull().library().bySlug("bare-bones");
            PackApplier.get().apply(e.file, e.title, null, false, System.nanoTime(), null);
        });
        context.waitFor(client -> Screens.hasOverlay(client), TIMEOUT);
        // Past vanilla's half-second fade in (it stays at least a second, then fades out for two).
        context.waitTicks(14);
        Path vanilla = shot(context, "gui2-seamless-off-vanilla-overlay");
        waitApplied(context);
        check(SeamlessReload.claimed == claimedOff, "Seamless Apply off: the overlay is vanilla's");
        double share = brandShare(vanilla);
        check(share > 0.5, "with the setting off the Mojang loading screen shows (" + Math.round(share * 100) + "% brand red; the check tells them apart)");
        context.runOnClient(client -> PacksClient.coreOrNull().editSettings(s -> s.seamlessApply = true));
        context.setScreen(() -> new PacksSettingsScreen(new TitleScreen()));
        context.waitTicks(10);
        shot(context, "gui2-settings-seamless");
        context.setScreen(() -> new WhatPacksSendsScreen(new TitleScreen()));
        context.waitTicks(5);
        shot(context, "gui2-what-packs-sends");
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(5);
        context.runOnClient(PacksP1GameTest::clearToasts);
        context.waitTicks(2);
        shot(context, "854x480-gui2-what-packs-sends");
        // The list scrolls on small windows: the last note comes into view.
        context.runOnClient(client -> Screens.current(client).mouseScrolled(200, 120, 0, -10));
        context.waitTicks(2);
        shot(context, "854x480-gui2-what-packs-sends-scrolled");
        context.getInput().resizeWindow(1920, 1080);
        context.waitTicks(5);
        context.setScreen(TitleScreen::new);
        removeInstall(context, "bare-bones");
    }

    private void seamlessInWorld(ClientGameTestContext context, ModCard dewier) {
        removeInstall(context, DEWIER);
        context.runOnClient(client -> GetFlow.peek(DEWIER).reset());
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(null));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).openPack(dewier));
        context.waitFor(client -> Screens.current(client) instanceof PackScreen, TIMEOUT);
        waitImages(context);
        clickGet(context);
        context.waitFor(client -> Screens.hasOverlay(client) || GetFlow.peek(DEWIER).stage() == GetFlow.Stage.DONE, TIMEOUT);
        List<Path> frames = new ArrayList<>();
        for (int i = 0; i < 12 && context.computeOnClient(Screens::hasOverlay); i++) {
            frames.add(shot(context, "gui2-world-seamless-" + (i + 1)));
        }
        waitApplied(context);
        for (Path f : frames) {
            double red = brandShare(f);
            check(red < 0.05, "in a world: no Mojang loading screen in " + f.getFileName() + " (" + Math.round(red * 100) + "% brand red)");
            double missing = missingShare(f);
            check(missing < 0.001, "in a world: no missing-texture sprites mid-reload in " + f.getFileName() + " (" + String.format(java.util.Locale.ROOT, "%.2f", missing * 100) + "% magenta)");
        }
        long total = context.computeOnClient(client -> PackApplier.get().lastClickToAppliedMs());
        long reload = context.computeOnClient(client -> PackApplier.get().lastReloadMs());
        timings.add("seamless Get of Dewier 140k in a world: " + total + " ms click to applied, reload " + reload + " ms");
        shot(context, "gui2-world-seamless-done");
        context.setScreen(() -> null);
        context.waitTicks(10);
        shot(context, "gui2-world-after-dewier");
        // Gallery 03 ("your pack restyles Packs"): the Library right after the Get, with the
        // applied pack's own widgets and the applied toast.
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(null));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(1));
        context.waitTicks(20);
        waitImages(context);
        context.getInput().setCursorPos(2, 2);
        context.waitTicks(2);
        shot(context, "gallery-03-applied");
        context.setScreen(() -> null);
        removeInstall(context, DEWIER);
    }

    // ------------------------------------------------------------------ review item 6

    private void lookAtCardInFights(ClientGameTestContext context, TestSingleplayerContext world) {
        context.setScreen(() -> null);
        lookAtMiddle(context);
        context.waitFor(client -> DEWIER.equals(LookAtCard.shownSlug()), TIMEOUT);
        check(true, "the card shows for a player 8 blocks away");

        // Sprinting (real input: forward plus the sprint key, a few steps towards the players).
        double[] start = context.computeOnClient(client -> new double[]{client.player.getX(), client.player.getY(), client.player.getZ()});
        context.getInput().holdKey(o -> o.keySprint);
        context.getInput().holdKey(o -> o.keyUp);
        context.waitTicks(4);
        boolean sprinting = context.computeOnClient(client -> client.player.isSprinting());
        boolean hiddenSprinting = cardHiddenBy(context, "sprinting");
        context.getInput().releaseKey(o -> o.keyUp);
        context.getInput().releaseKey(o -> o.keySprint);
        check(sprinting && hiddenSprinting, "sprinting hides the card (sprinting " + sprinting + ")");
        context.waitTicks(5);
        context.runOnClient(client -> {
            client.player.setSprinting(false);
            TestCompat.snap(client.player, start[0], start[1], start[2], 0f, 0f);
        });
        lookAtMiddle(context);
        context.waitFor(client -> DEWIER.equals(LookAtCard.shownSlug()), TIMEOUT);

        for (String item : new String[]{"diamond_sword", "netherite_axe", "bow", "crossbow", "trident", "mace"}) {
            world.getServer().runCommand("item replace entity @a weapon.mainhand with minecraft:" + item);
            context.waitFor(client -> !client.player.getMainHandItem().isEmpty(), TIMEOUT);
            context.waitTicks(2);
            check(cardHiddenBy(context, "weapon"), "holding a " + item + " hides the card");
        }
        world.getServer().runCommand("item replace entity @a weapon.mainhand with minecraft:shield");
        context.waitTicks(3);
        context.waitFor(client -> DEWIER.equals(LookAtCard.shownSlug()), TIMEOUT);
        check(true, "a shield is no weapon: the card shows");
        context.getInput().holdKey(o -> o.keyUse);
        context.waitTicks(4);
        boolean using = context.computeOnClient(client -> client.player.isUsingItem());
        boolean hidden = cardHiddenBy(context, "using");
        context.getInput().releaseKey(o -> o.keyUse);
        check(using && hidden, "using an item (raising the shield) hides the card (using " + using + ")");
        world.getServer().runCommand("item replace entity @a weapon.mainhand with minecraft:air");
        context.waitTicks(3);
        context.waitFor(client -> DEWIER.equals(LookAtCard.shownSlug()), TIMEOUT);

        // Taking damage: hidden for 5 s, then back.
        context.runOnClient(client -> client.player.hurtTime = 10);
        context.waitTicks(2);
        check(cardHiddenBy(context, "combat"), "taking damage hides the card");
        context.waitTicks(80);
        check(cardHiddenBy(context, "combat"), "still hidden 4 s after the hit");
        context.waitFor(client -> DEWIER.equals(LookAtCard.shownSlug()), 20 * 4);
        check(true, "the card comes back about 5 s after the hit");

        // Attacking (the loader's attack event).
        context.runOnClient(client -> ClientHooks.onAttack(client.player));
        context.waitTicks(2);
        check(cardHiddenBy(context, "combat"), "attacking hides the card");
        context.runOnClient(client -> LookAtCard.clearCombat());
        context.waitFor(client -> DEWIER.equals(LookAtCard.shownSlug()), TIMEOUT);

        // A player closer than 6 blocks is fight range.
        context.runOnClient(client -> {
            RemotePlayer p = (RemotePlayer) client.level.getPlayerByUUID(ENTHUSIAST);
            TestCompat.snap(p, p.getX(), p.getY(), client.player.getZ() + 4.0, 180f, 0f);
        });
        context.waitTicks(3);
        check(cardHiddenBy(context, "close"), "a player 4 blocks away gets no card");
        shot(context, "gui2-world-look-card-close");
        context.runOnClient(client -> {
            RemotePlayer p = (RemotePlayer) client.level.getPlayerByUUID(ENTHUSIAST);
            TestCompat.snap(p, p.getX(), p.getY(), client.player.getZ() + 8.0, 180f, 0f);
        });
        context.waitFor(client -> DEWIER.equals(LookAtCard.shownSlug()), TIMEOUT);
        waitImages(context);
        shot(context, "gui2-world-look-card");
    }

    private static boolean cardHiddenBy(ClientGameTestContext context, String why) {
        return context.computeOnClient(client -> LookAtCard.shownSlug() == null && why.equals(LookAtCard.hiddenBy()));
    }

    // ------------------------------------------------------------------ own tab list icon

    private void ownTabIcon(ClientGameTestContext context) {
        context.setScreen(() -> null);
        Component self = context.computeOnClient(client -> {
            PlayerInfo info = client.getConnection().getPlayerInfo(client.player.getUUID());
            return Badges.tabName(info, Component.literal("me"));
        });
        check(self != null && self.getString().contains(Badges.ENTHUSIAST_GLYPH), "your own tab list row shows your (gold) icon");
        context.getInput().holdKey(o -> o.keyPlayerList);
        context.waitTicks(5);
        shot(context, "gui2-world-tablist-self");
        context.getInput().releaseKey(o -> o.keyPlayerList);
        context.runOnClient(client -> Sharing.set(false, true));
        context.waitTicks(2);
        Component hidden = context.computeOnClient(client -> Badges.tabName(client.getConnection().getPlayerInfo(client.player.getUUID()), Component.literal("me")));
        check(hidden == null, "Show My Icon off: no icon on your own row");
        context.runOnClient(client -> Sharing.set(true, true));
    }

    // ------------------------------------------------------------------ helpers

    private static void clearToasts(Minecraft client) {
        //? if >=26.2 {
        client.gui.toastManager().clear();
        //?} elif >=1.21.2 {
        /*client.getToastManager().clear();
        *///?} else {
        /*client.getToasts().clear();
        *///?}
    }

    private static int guiScale(ClientGameTestContext context) {
        return context.computeOnClient(client -> (int) client.getWindow().getGuiScale());
    }

    private static int[] pixel(Path file, int x, int y) {
        try {
            BufferedImage img = ImageIO.read(file.toFile());
            int argb = img.getRGB(Math.max(0, Math.min(img.getWidth() - 1, x)), Math.max(0, Math.min(img.getHeight() - 1, y)));
            return new int[]{(argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF};
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    /** Share of sampled pixels in Mojang's loading red. */
    private static double brandShare(Path file) {
        return colorShare(file, BRAND);
    }

    /** Share of sampled pixels in the missing-texture magenta (a GUI sprite drawn mid-swap). */
    private static double missingShare(Path file) {
        return colorShare(file, MISSING);
    }

    private static double colorShare(Path file, int rgb) {
        try {
            BufferedImage img = ImageIO.read(file.toFile());
            int hits = 0;
            int total = 0;
            for (int y = 8; y < img.getHeight(); y += 16) {
                for (int x = 8; x < img.getWidth(); x += 16) {
                    int c = img.getRGB(x, y);
                    int dr = ((c >> 16) & 0xFF) - ((rgb >> 16) & 0xFF);
                    int dg = ((c >> 8) & 0xFF) - ((rgb >> 8) & 0xFF);
                    int db = (c & 0xFF) - (rgb & 0xFF);
                    if (dr * dr + dg * dg + db * db < 40 * 40) hits++;
                    total++;
                }
            }
            return total == 0 ? 0 : hits / (double) total;
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static String rgb(int[] c) {
        return "rgb " + c[0] + "," + c[1] + "," + c[2];
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }

    private static void clickGet(ClientGameTestContext context) {
        context.runOnClient(client -> {
            for (GuiEventListener c : Screens.current(client).children()) {
                if (c instanceof gg.texturepacks.mod.gui.pack.ProgressButton b) {
                    b.onPressForTest();
                    return;
                }
            }
            throw new AssertionError("no Get button");
        });
    }

    static ModCard card(PacksCore core, String slug, int fmt) {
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

    static void switchAccount(ClientGameTestContext context, String account) {
        context.runOnClient(client -> PacksClient.coreOrNull().auth().signOut());
        context.waitTicks(3);
        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, account);
        context.runOnClient(client -> PacksClient.coreOrNull().auth().signIn());
        context.waitFor(client -> PacksClient.coreOrNull().auth().state().phase == AuthService.Phase.SIGNED_IN
                && PacksClient.coreOrNull().auth().state().me != null, TIMEOUT);
    }

    static void removeInstall(ClientGameTestContext context, String slug) {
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
        });
        context.waitTicks(3);
    }

    static void waitApplied(ClientGameTestContext context) {
        context.waitTicks(2);
        context.waitFor(client -> !PackApplier.get().busy() && !Screens.hasOverlay(client), TIMEOUT);
        context.waitTicks(3);
    }

    /** No installs, nothing selected from an earlier run (test run dir only); signed out. */
    static void cleanState(ClientGameTestContext context) {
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
            core.editSettings(s -> {
                s.showIconsOnOthers = true;
                s.showMyIcon = true;
                s.sharePack = true;
                s.lookAtCard = true;
                s.streamerMode = false;
                s.autoSwitchProfiles = true;
                s.seamlessApply = true;
            });
            core.profiles().remove("singleplayer");
            for (String slug : new String[]{DEWIER, "bare-bones", FLXME, PRIVATE}) {
                GetFlow f = GetFlow.peek(slug);
                if (f != null) f.reset();
            }
            SafeMode.setForTest(false);
            LookAtCard.clearCombat();
        });
        context.waitTicks(5);
    }

    static void waitImages(ClientGameTestContext context) {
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

    private Path shot(ClientGameTestContext context, String name) {
        TestScreenshotOptions options = TestScreenshotOptions.of(mc + "-" + name).disableCounterPrefix();
        if (out != null) options = options.withDestinationDir(out);
        return context.takeScreenshot(options);
    }

    private static void setGuiScale(Minecraft client, int scale) {
        client.options.guiScale().set(scale);
        //? if >=26.1 {
        client.resizeGui();
        //?} else {
        /*client.resizeDisplay();
        *///?}
    }

    private static void hideHud(Minecraft client, boolean hidden) {
        //? if >=26.2 {
        if (client.gui.hud.isHidden() != hidden) client.gui.hud.toggle();
        //?} else {
        /*client.options.hideGui = hidden;
        *///?}
    }

    /** Looks straight at the Enthusiast in the middle of the row (eye height, 8 blocks). */
    static void lookAtMiddle(ClientGameTestContext context) {
        context.runOnClient(client -> {
            client.player.setYRot(0f);
            client.player.setXRot(0f);
            client.player.yRotO = 0f;
            client.player.xRotO = 0f;
            client.player.setYHeadRot(0f);
        });
        context.waitTicks(2);
    }

    /** Three Packs players and one other 8 blocks in front of us, and all four in the tab list. */
    static void addPlayers(Minecraft client) {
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
            addTabEntry(connection, profile);
        }
    }

    @SuppressWarnings("unchecked")
    static void addTabEntry(ClientPacketListener connection, GameProfile profile) {
        try {
            PlayerInfo info = new PlayerInfo(profile, false);
            Field map = ClientPacketListener.class.getDeclaredField("playerInfoMap");
            map.setAccessible(true);
            //? if >=1.21.9 {
            ((Map<UUID, PlayerInfo>) map.get(connection)).put(profile.id(), info);
            //?} else {
            /*((Map<UUID, PlayerInfo>) map.get(connection)).put(profile.getId(), info);
            *///?}
            Field listed = ClientPacketListener.class.getDeclaredField("listedPlayers");
            listed.setAccessible(true);
            ((Collection<PlayerInfo>) listed.get(connection)).add(info);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not add a tab list entry", e);
        }
    }
}
