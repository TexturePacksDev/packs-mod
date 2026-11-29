package gg.texturepacks.mod.core;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.dto.ModConfig;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.auth.TokenStore;
import gg.texturepacks.mod.core.http.EtagStore;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.http.HttpRequest;
import gg.texturepacks.mod.core.install.SeeThrough;
import gg.texturepacks.mod.core.platform.GameInfo;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.platform.MinecraftSession;
import gg.texturepacks.mod.core.presence.PresenceService;
import gg.texturepacks.mod.core.testutil.FakeHttp;
import gg.texturepacks.mod.core.testutil.ManualClock;
import gg.texturepacks.mod.core.util.Json;
import gg.texturepacks.mod.core.util.Log;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M5: the M4 review fixes in the core. A renewed sign-in announces us at once, a renewal for an
 * account that is no longer linked forgets the saved sign-in, sign-in and renewal never run two
 * Mojang joins side by side, the config refreshes when stale and retries after a failure, the
 * see-through check reads models and blockstates (texture alpha only where the game uses it), and
 * diagnostics hide the game and home folders.
 */
class M5CoreTest {
    private static final UUID PLAYER = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");
    private final ManualClock clock = new ManualClock();

    @TempDir
    File temp;

    private static final class Session implements MinecraftSession {
        final List<String> joined = Collections.synchronizedList(new ArrayList<String>());

        @Override
        public UUID profileId() {
            return PLAYER;
        }

        @Override
        public String name() {
            return "Notch";
        }

        @Override
        public boolean isOnlineAccount() {
            return true;
        }

        @Override
        public void joinServer(String serverId) {
            joined.add(serverId);
        }
    }

    private static final GameInfo GAME = new GameInfo() {
        @Override
        public String modVersion() {
            return "0.1.0";
        }

        @Override
        public String mcVersion() {
            return "26.3";
        }

        @Override
        public int packFormat() {
            return 97;
        }

        @Override
        public String loader() {
            return "fabric";
        }

        @Override
        public String loaderVersion() {
            return "0.20.1";
        }

        @Override
        public File gameDir() {
            return new File(".");
        }
    };

    /** A background executor that runs only when the test says so (a slow Mojang handshake). */
    private static final class Held implements Executor {
        final List<Runnable> queued = Collections.synchronizedList(new ArrayList<Runnable>());

        @Override
        public void execute(Runnable command) {
            queued.add(command);
        }

        void runAll() {
            while (!queued.isEmpty()) queued.remove(0).run();
        }
    }

    private AuthService auth(FakeHttp fake, Session session, TokenStore store, Executor background) {
        HttpPipeline http = new HttpPipeline(fake, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, clock);
        ApiClient api = new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install-1");
        AuthService auth = new AuthService(api, session, GAME, "install-1", store, background, MainThread.DIRECT, clock);
        api.setTokenProvider(auth);
        return auth;
    }

    private static FakeHttp server(final String verifyStatusAndBody) {
        final int status = Integer.parseInt(verifyStatusAndBody.substring(0, 3));
        final String body = verifyStatusAndBody.substring(4);
        return new FakeHttp(r -> {
            if (r.url.contains("/auth/challenge")) return FakeHttp.json(200, "{\"challengeId\":\"chal_renew1\",\"expiresIn\":30}");
            if (r.url.contains("/auth/verify")) return FakeHttp.json(status, body);
            if (r.url.contains("/me")) return FakeHttp.json(200, "{\"user\":{\"username\":\"flxme\"}}");
            if (r.url.contains("/presence")) return FakeHttp.json(200, "{\"ttl\":300,\"users\":{}}");
            return FakeHttp.json(404, "{}");
        });
    }

    private static final String SIGNED_IN = "200 {\"state\":\"signed-in\",\"token\":\"fresh\",\"expiresAt\":\"2099-01-01T00:00:00Z\",\"me\":{}}";
    private static final String LINK_REQUIRED = "200 {\"state\":\"link-required\",\"link\":{\"code\":\"KQ7M2XRD\","
            + "\"url\":\"https://texturepacks.gg/link/KQ7M2XRD\",\"expiresAt\":\"2099-01-01T00:00:00Z\",\"pollToken\":\"poll_x\"}}";

    private static int count(FakeHttp fake, String part) {
        int n = 0;
        synchronized (fake.requests) {
            for (HttpRequest r : fake.requests) if (r.url.contains(part)) n++;
        }
        return n;
    }

    // ------------------------------------------------------------------ renewal announces at once

    @Test
    void aRenewalThatEndsAfterTheFirstHeartbeatAnnouncesAtOnce() {
        FakeHttp fake = server(SIGNED_IN);
        TokenStore store = TokenStore.inMemory();
        store.put(PLAYER.toString(), new TokenStore.Saved("old", clock.now() - 1000)); // expired: renewal needs Mojang
        Held slowAuth = new Held();
        final AuthService auth = auth(fake, new Session(), store, slowAuth);
        HttpPipeline http = new HttpPipeline(fake, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, clock);
        ApiClient api = new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install-1");
        api.setTokenProvider(auth);
        final PresenceService presence = new PresenceService(api, clock, Runnable::run, MainThread.DIRECT, clock, new PresenceService.Preferences() {
            @Override
            public boolean showIconsOnOthers() {
                return true;
            }

            @Override
            public boolean sharePack() {
                return true;
            }

            @Override
            public boolean signedIn() {
                return auth.state().phase == AuthService.Phase.SIGNED_IN && auth.hasToken();
            }
        });
        presence.setConfig(ModConfig.defaults());
        presence.setOwnPack("bare-bones");
        // The same wiring as PacksCore: a sign-in announces when a heartbeat had to skip.
        auth.addListener(state -> {
            if (state.phase == AuthService.Phase.SIGNED_IN && auth.hasToken()) presence.onSignedIn();
        });

        // World join: the renewal starts (held: Mojang is slow), the first heartbeat comes first.
        CompletableFuture<AuthService.State> renewal = auth.restoreOrRenew();
        presence.onWorldJoin();
        clock.advance(300);
        assertEquals(0, count(fake, "/presence"), "no token yet: the heartbeat skipped");

        slowAuth.runAll(); // the handshake finishes a moment later
        assertTrue(renewal.isDone());
        assertEquals(AuthService.Phase.SIGNED_IN, auth.state().phase);
        assertEquals(1, count(fake, "/presence"), "announced at once, not at the next heartbeat 90 s later");
        HttpRequest call = null;
        for (HttpRequest r : fake.requests) if (r.url.contains("/presence")) call = r;
        assertNotNull(call);
        assertEquals("Bearer fresh", call.headers.get("Authorization"));
        assertTrue(new String(call.body, Json.UTF8).contains("bare-bones"));

        // A sign-in while nothing was skipped sends nothing extra.
        presence.onSignedIn();
        clock.advance(PresenceService.MIN_CALL_INTERVAL_MS + 100);
        assertEquals(1, count(fake, "/presence"));
        presence.onWorldLeave();
    }

    // ------------------------------------------------------------------ unlinked accounts are forgotten

    @Test
    void aSilentRenewalForAnUnlinkedAccountForgetsTheSavedSignIn() throws Exception {
        FakeHttp fake = server(LINK_REQUIRED);
        TokenStore store = TokenStore.inMemory();
        store.put(PLAYER.toString(), new TokenStore.Saved("old", clock.now() - 1000));
        Session session = new Session();
        AuthService auth = auth(fake, session, store, Runnable::run);
        assertEquals(AuthService.Phase.SIGNED_OUT, auth.restoreOrRenew().get().phase);
        assertNull(store.get(PLAYER.toString()), "the saved sign-in is gone");
        assertEquals(1, session.joined.size());
        int calls = fake.calls.get();
        // The next world join leaves the account alone: no challenge, no Mojang join, no new link code.
        assertEquals(AuthService.Phase.SIGNED_OUT, auth.restoreOrRenew().get().phase);
        assertEquals(calls, fake.calls.get());
        assertEquals(1, session.joined.size());
    }

    @Test
    void aDisabledAccountIsForgottenButAMojangHiccupKeepsTheSignIn() throws Exception {
        FakeHttp disabled = server("403 {\"error\":\"account-unavailable\",\"message\":\"disabled\"}");
        TokenStore store = TokenStore.inMemory();
        store.put(PLAYER.toString(), new TokenStore.Saved("old", clock.now() - 1000));
        assertEquals(AuthService.Phase.SIGNED_OUT, auth(disabled, new Session(), store, Runnable::run).restoreOrRenew().get().phase);
        assertNull(store.get(PLAYER.toString()));

        FakeHttp busy = server("503 {\"error\":\"mojang-unavailable\",\"message\":\"later\",\"retryAfterSeconds\":5}");
        TokenStore kept = TokenStore.inMemory();
        kept.put(PLAYER.toString(), new TokenStore.Saved("old", clock.now() - 1000));
        assertEquals(AuthService.Phase.SIGNED_OUT, auth(busy, new Session(), kept, Runnable::run).restoreOrRenew().get().phase);
        assertNotNull(kept.get(PLAYER.toString()), "a passing outage keeps the saved sign-in for the next join");
    }

    @Test
    void aCloudflareChallengeDuringARenewalKeepsTheSavedSignIn() throws Exception {
        // A managed challenge on the API answers 403 with cf-mitigated: it says nothing about the account.
        FakeHttp challenge = new FakeHttp(r -> {
            if (r.url.contains("/auth/challenge")) return FakeHttp.json(200, "{\"challengeId\":\"chal_renew1\",\"expiresIn\":30}");
            if (r.url.contains("/auth/verify")) return FakeHttp.withHeader(FakeHttp.json(403, "{}"), "cf-mitigated", "challenge");
            return FakeHttp.json(404, "{}");
        });
        TokenStore store = TokenStore.inMemory();
        store.put(PLAYER.toString(), new TokenStore.Saved("old", clock.now() + 10 * 60_000L)); // still valid, near expiry
        AuthService auth = auth(challenge, new Session(), store, Runnable::run);
        auth.restoreOrRenew().get();
        assertNotNull(store.get(PLAYER.toString()), "a Cloudflare 403 never forgets the sign-in");
        assertEquals("old", auth.token(), "the still valid token keeps working");

        // An HTML block page with Cloudflare's markers is the same.
        FakeHttp blocked = new FakeHttp(r -> {
            if (r.url.contains("/auth/challenge")) {
                return FakeHttp.withHeader(FakeHttp.bytes(403, "<html>Attention Required</html>".getBytes(Json.UTF8), "text/html"), "cf-ray", "8a1b2c3d4e5f-AMS");
            }
            return FakeHttp.json(404, "{}");
        });
        TokenStore kept = TokenStore.inMemory();
        kept.put(PLAYER.toString(), new TokenStore.Saved("old", clock.now() - 1000));
        assertEquals(AuthService.Phase.SIGNED_OUT, auth(blocked, new Session(), kept, Runnable::run).restoreOrRenew().get().phase);
        assertNotNull(kept.get(PLAYER.toString()), "kept for the next join");

        // A plain 403 without the account-unavailable code (a backend "forbidden") keeps it too.
        FakeHttp forbidden = server("403 {\"error\":\"forbidden\",\"message\":\"no\"}");
        TokenStore third = TokenStore.inMemory();
        third.put(PLAYER.toString(), new TokenStore.Saved("old", clock.now() - 1000));
        auth(forbidden, new Session(), third, Runnable::run).restoreOrRenew().get();
        assertNotNull(third.get(PLAYER.toString()));
    }

    // ------------------------------------------------------------------ one handshake at a time

    @Test
    void aSignInDuringARenewalWaitsForItAndJoinsMojangOnce() throws Exception {
        FakeHttp fake = server(SIGNED_IN);
        TokenStore store = TokenStore.inMemory();
        store.put(PLAYER.toString(), new TokenStore.Saved("old", clock.now() - 1000));
        Session session = new Session();
        Held held = new Held();
        AuthService auth = auth(fake, session, store, held);
        CompletableFuture<AuthService.State> renewal = auth.restoreOrRenew();
        assertTrue(renewal == auth.restoreOrRenew(), "a second world join shares the renewal");
        assertTrue(renewal == auth.restore(), "restore waits for it too");
        CompletableFuture<AuthService.State> signIn = auth.signIn(); // a Get right after joining
        assertFalse(signIn.isDone());
        held.runAll();
        assertTrue(signIn.isDone());
        assertEquals(AuthService.Phase.SIGNED_IN, signIn.get().phase);
        assertEquals(1, session.joined.size(), "one Mojang join for both");
        assertEquals(1, count(fake, "/auth/challenge"));
        assertEquals("fresh", auth.token());
    }

    @Test
    void aTokenNearExpiryDoesNotStartASecondHandshakeNextToTheRenewal() {
        FakeHttp fake = server(SIGNED_IN);
        TokenStore store = TokenStore.inMemory();
        store.put(PLAYER.toString(), new TokenStore.Saved("old", clock.now() + 10 * 60_000L)); // 10 minutes left
        Session session = new Session();
        Held held = new Held();
        AuthService auth = auth(fake, session, store, held);
        auth.restoreOrRenew();
        held.queued.remove(0).run(); // renew(): signs in with the old token, then the handshake runs inline
        // The renewal ran its handshake inside that task; nothing else was queued for a second one.
        assertEquals(1, session.joined.size());
        assertEquals("fresh", auth.token());
        held.runAll();
        assertEquals(1, session.joined.size());
    }

    // ------------------------------------------------------------------ config

    @Test
    void theConfigIsFetchedAgainWhenStaleAndRetriedAfterAFailure() throws Exception {
        File game = new File(temp, "game");
        GameInfo info = new GameInfo() {
            @Override
            public String modVersion() {
                return "0.1.0";
            }

            @Override
            public String mcVersion() {
                return "26.3";
            }

            @Override
            public int packFormat() {
                return 97;
            }

            @Override
            public String loader() {
                return "fabric";
            }

            @Override
            public String loaderVersion() {
                return "0.20.1";
            }

            @Override
            public File gameDir() {
                return game;
            }
        };
        final boolean[] offline = {true};
        final String body = "{\"minModVersion\":\"0.1.0\",\"features\":{\"presence\":true,\"recolor\":false,\"enthusiasts\":true,\"install\":true}}";
        FakeHttp fake = new FakeHttp(r -> {
            if (offline[0]) throw new IOException("offline");
            return FakeHttp.json(200, body, "\"c1\"");
        });
        PacksCore core = new PacksCore(info, new Session(), MainThread.DIRECT, fake, null,
                ApiTarget.parse("https://api.texturepacks.gg"), clock);
        try {
            core.refreshConfigIfStale();
            waitFor(() -> fake.calls.get() >= 1);
            Thread.sleep(50);
            assertTrue(core.config().features.recolor, "offline: still the defaults");
            core.refreshConfigIfStale();
            Thread.sleep(50);
            assertEquals(1, fake.calls.get(), "no retry within 30 s");
            offline[0] = false;
            clock.advance(31_000);
            core.refreshConfigIfStale();
            waitFor(() -> !core.config().features.recolor);
            int calls = fake.calls.get();
            core.refreshConfigIfStale();
            Thread.sleep(50);
            assertEquals(calls, fake.calls.get(), "fresh: no request");
            clock.advance(PacksCore.CONFIG_MAX_AGE_MS + 1000);
            core.refreshConfigIfStale();
            waitFor(() -> fake.calls.get() > calls);
            Thread.sleep(50);
            // Offline again with the config saved: the saved copy is served, but it is not fresh,
            // so the next try comes 30 s later (not 5 minutes later).
            offline[0] = true;
            clock.advance(PacksCore.CONFIG_MAX_AGE_MS + 1000);
            final int beforeFail = fake.calls.get();
            core.refreshConfigIfStale();
            waitFor(() -> fake.calls.get() > beforeFail);
            Thread.sleep(50);
            assertFalse(core.config().features.recolor, "the saved copy stays in use");
            final int afterFail = fake.calls.get();
            clock.advance(31_000);
            core.refreshConfigIfStale();
            waitFor(() -> fake.calls.get() > afterFail);
        } finally {
            core.shutdown();
        }
    }

    private static void waitFor(java.util.function.BooleanSupplier done) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (!done.getAsBoolean()) {
            if (System.currentTimeMillis() > end) throw new AssertionError("timed out");
            Thread.sleep(10);
        }
    }

    // ------------------------------------------------------------------ see-through by models

    private File zip(String name, String[] paths, String[] texts) throws IOException {
        File f = new File(temp, name);
        ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(f));
        try {
            zip.putNextEntry(new ZipEntry("pack.mcmeta"));
            zip.write("{\"pack\":{\"pack_format\":34,\"description\":\"test\"}}".getBytes(Json.UTF8));
            zip.closeEntry();
            for (int i = 0; i < paths.length; i++) {
                zip.putNextEntry(new ZipEntry(paths[i]));
                zip.write(texts[i].getBytes(Json.UTF8));
                zip.closeEntry();
            }
        } finally {
            zip.close();
        }
        return f;
    }

    private static final String FULL_CUBE = "{\"elements\":[{\"from\":[0,0,0],\"to\":[16,16,16],\"faces\":{"
            + "\"down\":{\"texture\":\"#all\"},\"up\":{\"texture\":\"#all\"},\"north\":{\"texture\":\"#all\"},"
            + "\"south\":{\"texture\":\"#all\"},\"west\":{\"texture\":\"#all\"},\"east\":{\"texture\":\"#all\"}}}]}";

    @Test
    void xrayModelsAndBlockstatesAreFoundOnEveryVersion() throws Exception {
        assertTrue(SeeThrough.solidBlocks().contains("stone"));
        assertTrue(SeeThrough.solidBlocks().contains("deepslate"));
        assertFalse(SeeThrough.solidBlocks().contains("snow"), "snow layers are not full blocks");
        assertFalse(SeeThrough.solidBlocks().contains("glass"));

        // Blockstate pointing stone at a model with no elements (the pack's own).
        File empty = zip("xray-blockstate.zip",
                new String[]{"assets/minecraft/blockstates/stone.json", "assets/minecraft/models/block/xray_air.json"},
                new String[]{"{\"variants\":{\"\":{\"model\":\"minecraft:block/xray_air\"}}}", "{\"parent\":\"block/block\"}"});
        SeeThrough.Report r = SeeThrough.check(empty, false);
        assertEquals(Collections.singletonList("stone"), r.seeThrough);

        // The block model itself replaced: no elements at all.
        File model = zip("xray-model.zip", new String[]{"assets/minecraft/models/block/deepslate.json"},
                new String[]{"{\"textures\":{\"particle\":\"block/deepslate\"}}"});
        assertEquals(Collections.singletonList("deepslate"), SeeThrough.check(model, false).seeThrough);

        // A cube with its faces left out (multipart and weighted lists are read too).
        File faces = zip("xray-faces.zip",
                new String[]{"assets/minecraft/blockstates/dirt.json", "assets/minecraft/models/block/hollow.json"},
                new String[]{"{\"multipart\":[{\"apply\":[{\"model\":\"block/hollow\"},{\"model\":\"block/dirt\"}]}]}",
                        "{\"elements\":[{\"from\":[0,0,0],\"to\":[16,16,16],\"faces\":{\"up\":{\"texture\":\"#all\"}}}]}"});
        assertEquals(Collections.singletonList("dirt"), SeeThrough.check(faces, false).seeThrough);

        // Not flagged: 3D ores sticking out of the block, a custom full cube, vanilla templates,
        // the old 1.8 model naming, a snow layer pack, an empty variants list.
        File fine = zip("fine.zip", new String[]{
                "assets/minecraft/models/block/diamond_ore.json",
                "assets/minecraft/blockstates/stone.json",
                "assets/minecraft/models/block/my_cube.json",
                "assets/minecraft/blockstates/netherrack.json",
                "assets/minecraft/blockstates/snow.json",
                "assets/minecraft/blockstates/tuff.json",
        }, new String[]{
                "{\"elements\":[{\"from\":[-0.5,-0.5,-0.5],\"to\":[16.5,16.5,16.5],\"faces\":{\"down\":{},\"up\":{},\"north\":{},\"south\":{},\"west\":{},\"east\":{}}}]}",
                "{\"variants\":{\"\":[{\"model\":\"block/my_cube\"},{\"model\":\"stone\",\"y\":90}]}}",
                FULL_CUBE,
                "{\"variants\":{\"\":{\"model\":\"minecraft:block/cube_all\"}}}",
                "{\"variants\":{\"layers=1\":{\"model\":\"block/snow_height2\"}}}",
                "{\"variants\":{}}",
        });
        assertFalse(SeeThrough.check(fine, false).flagged(), String.valueOf(SeeThrough.check(fine, false).seeThrough));
    }

    @Test
    void solidBlocksPointedAtVanillaModelsThatAreNotCubesAreFound() throws Exception {
        // Vanilla water, barrier and light models have no elements: stone draws nothing but still culls.
        File water = zip("xray-water.zip", new String[]{"assets/minecraft/blockstates/stone.json"},
                new String[]{"{\"variants\":{\"\":{\"model\":\"minecraft:block/water\"}}}"});
        assertEquals(Collections.singletonList("stone"), SeeThrough.check(water, false).seeThrough);
        File barrier = zip("xray-barrier.zip", new String[]{"assets/minecraft/blockstates/deepslate.json"},
                new String[]{"{\"variants\":{\"axis=y\":{\"model\":\"block/barrier\"},\"axis=x\":{\"model\":\"block/light_15\"}}}"});
        assertEquals(Collections.singletonList("deepslate"), SeeThrough.check(barrier, false).seeThrough);

        // A block model that builds on a vanilla model without a full cube.
        File cross = zip("xray-cross.zip", new String[]{"assets/minecraft/models/block/stone.json"},
                new String[]{"{\"parent\":\"minecraft:block/cross\",\"textures\":{\"cross\":\"block/stone\"}}"});
        assertEquals(Collections.singletonList("stone"), SeeThrough.check(cross, false).seeThrough);
        File slab = zip("xray-slab.zip", new String[]{"assets/minecraft/models/block/dirt.json"},
                new String[]{"{\"parent\":\"block/slab\",\"textures\":{\"bottom\":\"block/dirt\",\"top\":\"block/dirt\",\"side\":\"block/dirt\"}}"});
        assertEquals(Collections.singletonList("dirt"), SeeThrough.check(slab, false).seeThrough);

        // The templates replaced, the block models left alone: vanilla stone.json builds on cube_all,
        // which the pack empties, and every ore keeps a full cube of its own.
        File template = zip("xray-template.zip", new String[]{
                "assets/minecraft/models/block/cube_all.json",
                "assets/minecraft/models/block/diamond_ore.json",
        }, new String[]{
                "{\"parent\":\"block/block\"}",
                FULL_CUBE,
        });
        SeeThrough.Report r = SeeThrough.check(template, false);
        assertTrue(r.seeThrough.contains("stone"), String.valueOf(r.seeThrough));
        assertFalse(r.seeThrough.contains("diamond_ore"), String.valueOf(r.seeThrough));
        File column = zip("xray-cube.zip", new String[]{"assets/minecraft/models/block/cube.json"},
                new String[]{"{\"parent\":\"block/block\",\"elements\":[]}"});
        assertTrue(SeeThrough.check(column, false).flagged(), "the cube every template builds on, emptied");

        // Not flagged: templates replaced by full cubes (a pack that only changes UV or tint).
        File remodel = zip("remodel.zip", new String[]{
                "assets/minecraft/models/block/cube_all.json",
                "assets/minecraft/models/block/cube_column.json",
                "assets/minecraft/blockstates/stone.json",
        }, new String[]{
                "{\"parent\":\"block/cube\",\"textures\":{\"particle\":\"#all\",\"down\":\"#all\",\"up\":\"#all\",\"north\":\"#all\",\"east\":\"#all\",\"south\":\"#all\",\"west\":\"#all\"}}",
                FULL_CUBE,
                "{\"variants\":{\"\":{\"model\":\"minecraft:block/granite\"}}}",
        });
        assertFalse(SeeThrough.check(remodel, false).flagged(), String.valueOf(SeeThrough.check(remodel, false).seeThrough));
    }

    private static byte[] png(int alpha) throws IOException {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) img.setRGB(x, y, (alpha << 24) | 0x777777);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    @Test
    void clearTexturesCountOnlyWhereTheGameDrawsThemSeeThrough() throws Exception {
        File f = new File(temp, "clear-stone.zip");
        ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(f));
        zip.putNextEntry(new ZipEntry("pack.mcmeta"));
        zip.write("{\"pack\":{\"pack_format\":34,\"description\":\"test\"}}".getBytes(Json.UTF8));
        zip.closeEntry();
        zip.putNextEntry(new ZipEntry("assets/minecraft/textures/block/stone.png"));
        zip.write(png(0));
        zip.closeEntry();
        zip.close();
        assertTrue(SeeThrough.check(f, true).flagged(), "26.1 and newer pick the layer from the texture: see-through");
        assertFalse(SeeThrough.check(f, false).flagged(), "older versions draw solid blocks opaque: not x-ray");
    }

    // ------------------------------------------------------------------ diagnostics

    @Test
    void diagnosticsHideTheGameAndHomeFolders() throws Exception {
        String home = System.getProperty("user.home");
        File game = new File(temp, "minecraft");
        Log.setGameDir(game);
        try {
            String gamePath = game.getCanonicalPath();
            String text = Log.redact("could not read " + gamePath + File.separator + "packs" + File.separator + "x.json and "
                    + home + File.separator + "Downloads" + " or " + gamePath.replace('\\', '/') + "/resourcepacks");
            assertFalse(text.contains(home), text);
            assertFalse(text.toLowerCase(java.util.Locale.ROOT).contains(home.toLowerCase(java.util.Locale.ROOT).replace('\\', '/')), text);
            assertTrue(text.contains("<game>"), text);
            assertTrue(text.contains("~"), text);
        } finally {
            Log.setGameDir(null);
        }
    }
}
