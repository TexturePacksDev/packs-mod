package gg.texturepacks.mod.test;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.InputConstants;
import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.apply.RepositoryHook;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.fixtures.FixtureHttp;
import gg.texturepacks.mod.core.fixtures.FixtureSession;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.get.GetFlow;
import gg.texturepacks.mod.gui.LinkScreen;
import gg.texturepacks.mod.gui.PacksScreen;
import gg.texturepacks.mod.gui.PacksSettingsScreen;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.discover.DiscoverState;
import gg.texturepacks.mod.gui.pack.PackScreen;
import gg.texturepacks.mod.gui.pack.RecolorScreen;
import gg.texturepacks.mod.gui.tex.Textures;
import gg.texturepacks.mod.social.Badges;
import gg.texturepacks.mod.social.LookAtCard;
import gg.texturepacks.mod.social.Sharing;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.TitleScreen;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * M3 in the running game, fixture mode: the recolor popup (swatches, hex box, live preview, a
 * recolored Get), then a singleplayer world with three client-side remote players whose UUIDs
 * have fixture presence answers (fixtures/presence.json: an Enthusiast sharing Dewier 140k, a
 * member sharing Flxme 50k, a member sharing nothing) and one player who is not a Packs player.
 * Name tags, the tab list, the look-at card (and B opening the pack), the Players tab with a Get,
 * and the opt-outs, at GUI scale 2 and 3. Plus the M2 review points that need the game: other
 * versions' installs survive a Get, an applied pack can be updated, a replaced link screen frees
 * the Get, and the folder scan cost with 200 packs. Failures fail the run.
 */
@SuppressWarnings("UnstableApiUsage")
public class PacksM3GameTest implements FabricClientGameTest {
    private static final int TIMEOUT = 20 * 60;
    private static final String DEWIER = "dewier-140k";
    private static final UUID ENTHUSIAST = UUID.fromString("0a1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f11");
    private static final UUID MEMBER = UUID.fromString("0b1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f12");
    private static final UUID QUIET = UUID.fromString("0c1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f13");
    private static final UUID STRANGER = UUID.fromString("0d1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f14");

    private String mc;
    private Path out;

    @Override
    public void runTest(ClientGameTestContext context) {
        String only = System.getProperty("packs.gametest.only");
        if (only != null && !only.isEmpty() && !only.contains("m3")) return;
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
        FixtureHttp fixtures = (FixtureHttp) core.http().transport();

        // ---- Nothing on the title screen: no presence call while no world is open.
        int callsBefore = fixtures.presenceCalls.size();
        context.waitTicks(60);
        check(fixtures.presenceCalls.size() == callsBefore, "no presence call on the title screen");

        // ---- Sign in as a fixture member (recolor counts come from /me).
        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, "member");
        context.runOnClient(client -> PacksClient.coreOrNull().auth().signIn());
        context.waitFor(client -> PacksClient.coreOrNull().auth().state().phase == AuthService.Phase.SIGNED_IN
                && PacksClient.coreOrNull().auth().state().me != null, TIMEOUT);

        // ---- Review: a link screen replaced by another screen frees the Get (was stuck in Signing in).
        linkScreenReplaced(context, dewier);

        // ---- Recolor popup: swatches, hex, live preview; Get recolored counts one recolor.
        recolor(context, dewier, 2);
        recolor(context, dewier, 3);
        context.runOnClient(client -> setGuiScale(client, 2));
        recolorGet(context, dewier);

        // ---- Review: an install made for another game version survives a Get (shared .minecraft).
        String otherVersion = context.computeOnClient(client -> plantOtherVersion(PacksClient.coreOrNull(), fmt));

        // ---- Settings with every option.
        context.setScreen(() -> new PacksSettingsScreen(new TitleScreen()));
        context.waitTicks(10);
        shot(context, "gui2-settings");
        context.setScreen(TitleScreen::new);

        // ---- Review: the folder scan with 200 packs (the apply no longer pays for an extra one).
        scanCost(context);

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
            context.runOnClient(PacksM3GameTest::addPlayers);
            context.waitFor(client -> PacksClient.coreOrNull().presence().get(ENTHUSIAST) != null
                    && PacksClient.coreOrNull().presence().get(MEMBER) != null, TIMEOUT);
            context.waitTicks(10);
            String sent = fixtures.presenceCalls.toString();
            check(sent.contains(ENTHUSIAST.toString()) && sent.contains(STRANGER.toString()),
                    "players in the tab list and the world are looked up in one batch");
            check(fixtures.presenceCalls.stream().anyMatch(c -> c.startsWith("token ")),
                    "signed in and showing the icon: the heartbeat carries the token");
            check(context.computeOnClient(client -> PacksClient.coreOrNull().presence().get(STRANGER) == null),
                    "a player the server does not name is not a Packs player");

            for (int scale : new int[]{2, 3}) worldShots(context, scale);
            context.runOnClient(client -> setGuiScale(client, 2));

            // B with the card showing opens that pack's page; Back returns to the game.
            lookAtMiddle(context);
            context.waitFor(client -> DEWIER.equals(LookAtCard.shownSlug()), TIMEOUT);
            context.getInput().pressKey(InputConstants.KEY_B);
            context.waitFor(client -> Screens.current(client) instanceof PackScreen p && DEWIER.equals(p.card().slug), TIMEOUT);
            check(true, "B on the look-at card opens the shared pack's page");
            waitImages(context);
            shot(context, "gui2-world-pack-from-card");
            context.runOnClient(client -> Screens.current(client).onClose());
            context.waitFor(client -> Screens.current(client) == null, TIMEOUT);

            // F1 hides the card; the toggle turns it off.
            context.runOnClient(client -> hideHud(client, true));
            context.waitTicks(3);
            check(context.computeOnClient(client -> LookAtCard.shownSlug() == null), "F1 hides the look-at card");
            context.runOnClient(client -> hideHud(client, false));
            context.runOnClient(client -> PacksClient.coreOrNull().editSettings(s -> s.lookAtCard = false));
            context.waitTicks(3);
            check(context.computeOnClient(client -> LookAtCard.shownSlug() == null), "the Look-at Card setting turns it off");
            context.runOnClient(client -> PacksClient.coreOrNull().editSettings(s -> s.lookAtCard = true));

            // Icons on Players off: no icon in name tags and the tab list.
            context.runOnClient(client -> PacksClient.coreOrNull().editSettings(s -> s.showIconsOnOthers = false));
            boolean none = context.computeOnClient(client -> Badges.nameTag(client.level.getPlayerByUUID(ENTHUSIAST), Component.literal("x")) == null);
            check(none, "Icons on Players off: name tags stay vanilla");
            context.runOnClient(client -> PacksClient.coreOrNull().editSettings(s -> s.showIconsOnOthers = true));

            // Show My Icon off: lookups go out without the token from then on.
            context.runOnClient(client -> {
                Sharing.set(false, true);
                PacksClient.coreOrNull().presence().clear();
            });
            int mark = fixtures.presenceCalls.size();
            context.waitFor(client -> fixtures.presenceCalls.size() > mark, TIMEOUT);
            List<String> after = new ArrayList<>(fixtures.presenceCalls.subList(mark, fixtures.presenceCalls.size()));
            check(after.stream().allMatch(c -> c.startsWith("anonymous ")), "Show My Icon off: presence calls carry no token " + after.size());
            context.runOnClient(client -> Sharing.set(true, true));

            // Players tab: Get the pack a player shares, one reload, the other version's file stays.
            playersGet(context, otherVersion);

            // Review: an applied pack whose install is older than the server's offers Update.
            appliedUpdate(context, dewier);

            context.setScreen(() -> null);
        }
        System.clearProperty(FixtureSession.ACCOUNT_PROPERTY);
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(TitleScreen::new);
        System.out.println("[packs-gametest] M3 checks passed on " + mc);
    }

    // ------------------------------------------------------------------ scenarios

    private void linkScreenReplaced(ClientGameTestContext context, ModCard dewier) {
        context.runOnClient(client -> PacksClient.coreOrNull().auth().signOut());
        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, "link");
        System.setProperty("packs.fixtures.linkAfterMs", "600000");
        openPack(context, dewier);
        context.runOnClient(client -> GetFlow.of(dewier).reset());
        context.runOnClient(client -> GetFlow.of(dewier).start());
        context.waitFor(client -> Screens.current(client) instanceof LinkScreen, TIMEOUT);
        context.setScreen(TitleScreen::new);
        context.waitTicks(5);
        GetFlow.Stage stage = context.computeOnClient(client -> GetFlow.peek(DEWIER).stage());
        AuthService.Phase phase = context.computeOnClient(client -> PacksClient.coreOrNull().auth().state().phase);
        check(stage == GetFlow.Stage.IDLE && phase != AuthService.Phase.LINK_REQUIRED,
                "a replaced link screen cancels the link and frees the Get (" + stage + ", " + phase + ")");
        System.clearProperty("packs.fixtures.linkAfterMs");
        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, "member");
        context.runOnClient(client -> PacksClient.coreOrNull().auth().signIn());
        context.waitFor(client -> PacksClient.coreOrNull().auth().state().phase == AuthService.Phase.SIGNED_IN
                && PacksClient.coreOrNull().auth().state().me != null, TIMEOUT);
    }

    private void recolor(ClientGameTestContext context, ModCard dewier, int scale) {
        context.runOnClient(client -> setGuiScale(client, scale));
        openPack(context, dewier);
        context.clickScreenButton("packs.pack.recolor");
        context.waitFor(client -> Screens.current(client) instanceof RecolorScreen, TIMEOUT);
        waitImages(context);
        shot(context, "gui" + scale + "-recolor");
        context.runOnClient(client -> ((RecolorScreen) Screens.current(client)).pickForTest("red"));
        context.waitFor(client -> ((RecolorScreen) Screens.current(client)).previewReady(), TIMEOUT);
        waitImages(context);
        shot(context, "gui" + scale + "-recolor-red");
        if (scale == 2) {
            // A typed hex colour previews after the pause.
            context.runOnClient(client -> {
                for (var child : Screens.current(client).children()) {
                    if (child instanceof EditBox box) box.setValue("#2fd6e0");
                }
            });
            context.waitFor(client -> "2fd6e0".equals(((RecolorScreen) Screens.current(client)).color())
                    && ((RecolorScreen) Screens.current(client)).previewReady(), TIMEOUT);
            waitImages(context);
            shot(context, "gui2-recolor-hex");
        }
    }

    private void recolorGet(ClientGameTestContext context, ModCard dewier) {
        openPack(context, dewier);
        context.clickScreenButton("packs.pack.recolor");
        context.waitFor(client -> Screens.current(client) instanceof RecolorScreen, TIMEOUT);
        context.runOnClient(client -> ((RecolorScreen) Screens.current(client)).pickForTest("red"));
        context.waitFor(client -> ((RecolorScreen) Screens.current(client)).previewReady(), TIMEOUT);
        int before = context.computeOnClient(client -> PackApplier.get().reloads());
        context.runOnClient(client -> ((RecolorScreen) Screens.current(client)).pressGetForTest());
        context.waitFor(client -> GetFlow.peek(DEWIER, "red") != null && GetFlow.peek(DEWIER, "red").stage() == GetFlow.Stage.DONE, TIMEOUT);
        waitApplied(context);
        int after = context.computeOnClient(client -> PackApplier.get().reloads());
        Library.Entry red = context.computeOnClient(client -> PacksClient.coreOrNull().library().installed(DEWIER,
                PacksClient.coreOrNull().game().packFormat(), "red", PacksClient.coreOrNull().game().resourcePacksDir()));
        check(red != null && "recolored".equals(red.kind), "Get recolored installs the red file (" + (red == null ? null : red.file) + ")");
        check(after == before + 1, "a recolored Get applies with one reload (" + (after - before) + ")");
        check(context.computeOnClient(client -> Screens.current(client) instanceof PackScreen), "the popup closes once the pack is live");
        context.waitTicks(4);
        shot(context, "gui2-recolor-applied");
    }

    /** Installs of Dewier for another game version and a recolor: files the next Get must leave alone. */
    private static String plantOtherVersion(PacksCore core, int fmt) {
        try {
            Path src = Paths.get(System.getProperty("packs.api").substring("fixtures:".length()), "files", "dewier-140k-original.zip");
            String name = "Dewier 140k (other version).zip";
            Files.copy(src, core.game().resourcePacksDir().toPath().resolve(name), StandardCopyOption.REPLACE_EXISTING);
            Library.Entry e = new Library.Entry();
            e.slug = DEWIER;
            e.title = "Dewier 140k";
            e.file = name;
            e.fmt = fmt == 34 ? 15 : 34;
            e.kind = "converted";
            e.installedAt = System.currentTimeMillis();
            core.library().add(e);
            return name;
        } catch (IOException ex) {
            throw new AssertionError(ex);
        }
    }

    private void scanCost(ClientGameTestContext context) {
        Path dir = context.computeOnClient(client -> PacksClient.coreOrNull().game().resourcePacksDir().toPath());
        try {
            byte[] zip = tinyPack();
            for (int i = 0; i < 200; i++) Files.write(dir.resolve(String.format("zz-bench-%03d.zip", i)), zip);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        long[] ms = context.computeOnClient(client -> {
            long[] out = new long[2];
            long t0 = System.nanoTime();
            client.getResourcePackRepository().reload();
            out[0] = (System.nanoTime() - t0) / 1_000_000L;
            t0 = System.nanoTime();
            client.getResourcePackRepository().reload();
            out[1] = (System.nanoTime() - t0) / 1_000_000L;
            return out;
        });
        int packs = context.computeOnClient(client -> client.getResourcePackRepository().getAvailableIds().size());
        System.out.println("[packs-gametest] TIMING " + mc + " folder scan with " + packs + " packs: " + ms[0] + " ms first, "
                + ms[1] + " ms again (vanilla's own scan; a Get now costs one, not two). Repository hook active: "
                + context.computeOnClient(client -> RepositoryHook.active()));
        check(context.computeOnClient(client -> RepositoryHook.active()), "the repository hook is in place (a Get pays for one folder scan)");
        try {
            for (int i = 0; i < 200; i++) Files.deleteIfExists(dir.resolve(String.format("zz-bench-%03d.zip", i)));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        context.runOnClient(client -> client.getResourcePackRepository().reload());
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

    /** Name tags, the look-at card, the tab list and the Players tab at one GUI scale. */
    private void worldShots(ClientGameTestContext context, int scale) {
        context.runOnClient(client -> setGuiScale(client, scale));
        context.setScreen(() -> null);
        // Name tags without the card: the card setting is off for this shot.
        context.runOnClient(client -> PacksClient.coreOrNull().editSettings(s -> s.lookAtCard = false));
        lookAtMiddle(context);
        context.waitTicks(10);
        shot(context, "gui" + scale + "-world-nametags");
        Component tag = context.computeOnClient(client -> Badges.nameTag(client.level.getPlayerByUUID(ENTHUSIAST), Component.literal("Tenzing")));
        check(tag != null && tag.getString().contains(Badges.ENTHUSIAST_GLYPH), "the Enthusiast's name tag starts with the gold icon");
        Component member = context.computeOnClient(client -> Badges.nameTag(client.level.getPlayerByUUID(MEMBER), Component.literal("Mirela")));
        check(member != null && member.getString().contains(Badges.MEMBER_GLYPH), "a member's name tag starts with the green icon");
        check(context.computeOnClient(client -> Badges.nameTag(client.level.getPlayerByUUID(STRANGER), Component.literal("Inge")) == null),
                "a player who is not on Packs keeps the vanilla name tag");

        // The look-at card after 300 ms on the Enthusiast sharing Dewier.
        context.runOnClient(client -> PacksClient.coreOrNull().editSettings(s -> s.lookAtCard = true));
        context.waitFor(client -> DEWIER.equals(LookAtCard.shownSlug()), TIMEOUT);
        context.waitTicks(3);
        waitImages(context);
        shot(context, "gui" + scale + "-world-look-card");
        check(true, "looking at a Packs player who shares a pack shows the card");

        // Tab list held open.
        context.getInput().holdKey(o -> o.keyPlayerList);
        context.waitTicks(5);
        shot(context, "gui" + scale + "-world-tablist");
        context.getInput().releaseKey(o -> o.keyPlayerList);

        // Players tab.
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(null));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(2));
        context.waitFor(client -> ((PacksScreen) Screens.current(client)).players().rowCount() == 3, TIMEOUT);
        waitImages(context);
        shot(context, "gui" + scale + "-world-players");
        context.setScreen(() -> null);
        context.waitTicks(3);
    }

    private void playersGet(ClientGameTestContext context, String otherVersion) {
        context.setScreen(() -> new PacksScreen(null));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).selectTab(2));
        context.waitFor(client -> ((PacksScreen) Screens.current(client)).players().rowCount() == 3, TIMEOUT);
        int before = context.computeOnClient(client -> PackApplier.get().reloads());
        // The rows are sorted by name: Kofi (no pack), Mirela (Flxme), Tenzing (Dewier). Get on Tenzing's row.
        context.runOnClient(client -> clickRowGet(client, 2));
        context.waitFor(client -> GetFlow.peek(DEWIER) != null && GetFlow.peek(DEWIER).stage() == GetFlow.Stage.DONE, TIMEOUT);
        waitApplied(context);
        int after = context.computeOnClient(client -> PackApplier.get().reloads());
        check(after == before + 1, "Get from the Players tab applies with one reload (" + (after - before) + ")");
        context.waitTicks(25);
        waitImages(context);
        shot(context, "gui2-world-players-applied");
        boolean otherKept = context.computeOnClient(client -> new File(PacksClient.coreOrNull().game().resourcePacksDir(), otherVersion).isFile()
                && PacksClient.coreOrNull().library().byFile(otherVersion) != null);
        check(otherKept, "the install made for another game version is kept by the Get");
        boolean redKept = context.computeOnClient(client -> PacksClient.coreOrNull().library().allOf(DEWIER).stream()
                .anyMatch(e -> "red".equals(e.color) && new File(PacksClient.coreOrNull().game().resourcePacksDir(), e.file).isFile()));
        check(redKept, "the red recolor is kept by the Get of the plain pack");
        context.setScreen(() -> null);
    }

    private void appliedUpdate(ClientGameTestContext context, ModCard dewier) {
        // Make the applied install look older than the server's card.
        String oldFile = context.computeOnClient(client -> {
            PacksCore core = PacksClient.coreOrNull();
            Library.Entry e = core.library().installed(DEWIER, core.game().packFormat(), null, core.game().resourcePacksDir());
            e.updated = dewier.updated - 1000;
            try {
                core.library().add(e);
            } catch (IOException ex) {
                throw new AssertionError(ex);
            }
            return e.file;
        });
        openPackInWorld(context, dewier);
        context.waitTicks(5);
        String label = context.computeOnClient(client -> getButtonLabel(client));
        check(label.equals(Component.translatable("packs.get.update").getString()), "an applied but older pack offers Update, not Remove (" + label + ")");
        shot(context, "gui2-world-pack-applied-update");
        int before = context.computeOnClient(client -> PackApplier.get().reloads());
        context.runOnClient(client -> clickGet(client));
        context.waitTicks(2);
        context.waitFor(client -> GetFlow.peek(DEWIER).stage() == GetFlow.Stage.DONE, TIMEOUT);
        waitApplied(context);
        int after = context.computeOnClient(client -> PackApplier.get().reloads());
        String newFile = context.computeOnClient(client -> {
            PacksCore core = PacksClient.coreOrNull();
            Library.Entry e = core.library().installed(DEWIER, core.game().packFormat(), null, core.game().resourcePacksDir());
            return e == null ? null : e.file;
        });
        boolean selected = context.computeOnClient(client -> PackApplier.get().isSelected(newFile));
        check(after == before + 1 && newFile != null && !newFile.equals(oldFile) && selected,
                "Update downloads the new file and swaps it in with one reload (" + oldFile + " -> " + newFile + ")");
        context.waitTicks(10);
        boolean oldGone = context.computeOnClient(client -> PacksClient.coreOrNull().library().byFile(oldFile) == null);
        check(oldGone, "the replaced file leaves the library after the reload");
        context.runOnClient(client -> Screens.current(client).onClose());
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
        int id = 900_000;
        for (Object[] f : fakes) {
            GameProfile profile = new GameProfile((UUID) f[0], (String) f[1]);
            RemotePlayer p = new RemotePlayer(client.level, profile);
            p.setId(id++); // client-only entities: an id the server never hands out
            TestCompat.snap(p, x - (double) f[2], y, z + 8.0, 180f, 0f);
            p.setYHeadRot(180f);
            p.yBodyRot = 180f;
            p.yBodyRotO = 180f;
            client.level.addEntity(p);
            addTabEntry(connection, profile);
        }
    }

    @SuppressWarnings("unchecked")
    private static void addTabEntry(ClientPacketListener connection, GameProfile profile) {
        try {
            PlayerInfo info = new PlayerInfo(profile, false);
            Field map = ClientPacketListener.class.getDeclaredField("playerInfoMap");
            map.setAccessible(true);
            ((Map<UUID, PlayerInfo>) map.get(connection)).put(profileId(profile), info);
            Field listed = ClientPacketListener.class.getDeclaredField("listedPlayers");
            listed.setAccessible(true);
            ((Collection<PlayerInfo>) listed.get(connection)).add(info);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not add a tab list entry", e);
        }
    }

    private static UUID profileId(GameProfile profile) {
        //? if >=1.21.9 {
        return profile.id();
        //?} else {
        /*return profile.getId();
        *///?}
    }

    /** Looks straight at the Enthusiast in the middle of the row (eye height, 8 blocks: the card keeps away from players closer than 6). */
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

    private static void clickRowGet(Minecraft client, int row) {
        PacksScreen screen = (PacksScreen) Screens.current(client);
        for (var child : screen.children()) {
            if (child instanceof gg.texturepacks.mod.gui.players.PlayersPanel panel) {
                panel.pressGet(row);
                return;
            }
        }
        throw new AssertionError("no players panel");
    }

    private void openPackInWorld(ClientGameTestContext context, ModCard card) {
        context.setScreen(() -> new PacksScreen(null));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).openPack(card));
        context.waitFor(client -> Screens.current(client) instanceof PackScreen, TIMEOUT);
        context.waitTicks(4);
        waitImages(context);
    }

    private static String getButtonLabel(Minecraft client) {
        for (var child : Screens.current(client).children()) {
            if (child instanceof gg.texturepacks.mod.gui.pack.ProgressButton b) return b.getMessage().getString();
        }
        throw new AssertionError("no Get button");
    }

    private static void clickGet(Minecraft client) {
        for (var child : Screens.current(client).children()) {
            if (child instanceof gg.texturepacks.mod.gui.pack.ProgressButton b) {
                b.onPressForTest();
                return;
            }
        }
        throw new AssertionError("no Get button");
    }

    // ------------------------------------------------------------------ shared helpers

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
            for (String name : new String[]{"My Dewier copy.zip", "Dewier 140k (other version).zip"}) {
                File f = new File(core.game().resourcePacksDir(), name);
                if (f.isFile()) f.delete();
            }
            core.editSettings(s -> {
                s.showIconsOnOthers = true;
                s.showMyIcon = true;
                s.sharePack = true;
                s.lookAtCard = true;
                s.streamerMode = false;
            });
            for (String slug : new String[]{DEWIER, "bare-bones"}) {
                GetFlow f = GetFlow.peek(slug);
                if (f != null) f.reset();
            }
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
}
