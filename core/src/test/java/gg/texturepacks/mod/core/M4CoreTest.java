package gg.texturepacks.mod.core;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.api.dto.ModConfig;
import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.auth.TokenStore;
import gg.texturepacks.mod.core.fixtures.FixtureHttp;
import gg.texturepacks.mod.core.http.EtagStore;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.http.HttpRequest;
import gg.texturepacks.mod.core.install.PackImport;
import gg.texturepacks.mod.core.install.SeeThrough;
import gg.texturepacks.mod.core.platform.GameInfo;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.platform.MinecraftSession;
import gg.texturepacks.mod.core.presence.PresenceService;
import gg.texturepacks.mod.core.state.JsonFile;
import gg.texturepacks.mod.core.state.Profiles;
import gg.texturepacks.mod.core.state.Recents;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M4: the M3 review fixes in the core (presence keeps our shared pack and never drops a
 * heartbeat, anonymous lookups carry no identity, silent sign-in renewal on world join, the config
 * from disk at start) and the QoL pieces that live in the core (see-through check, drag and drop
 * import, recently viewed cards, server profile keys, redacted diagnostics).
 */
class M4CoreTest {
    private final ManualClock clock = new ManualClock();

    @TempDir
    File temp;

    private static File fixtures() {
        File f = new File(System.getProperty("user.dir")).getParentFile().toPath().resolve("fixtures").toFile();
        return new File(f, "presence.json").isFile() ? f : new File("fixtures");
    }

    private ApiClient client(gg.texturepacks.mod.core.http.Http transport, final String token) {
        HttpPipeline http = new HttpPipeline(transport, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, clock);
        ApiClient api = new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install-m4");
        api.setTokenProvider(new ApiClient.TokenProvider() {
            @Override
            public String token() {
                return token;
            }

            @Override
            public void onUnauthorized(String t) {
            }
        });
        return api;
    }

    private PresenceService presence(ApiClient api, final boolean signedIn) {
        PresenceService service = new PresenceService(api, clock, Runnable::run, MainThread.DIRECT, clock, new PresenceService.Preferences() {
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
                return signedIn;
            }
        });
        service.setConfig(ModConfig.defaults());
        return service;
    }

    // ------------------------------------------------------------------ presence (review, blocking)

    @Test
    void ourSharedPackSurvivesOurOwnLookups() {
        FixtureHttp server = new FixtureHttp(fixtures(), "api.texturepacks.gg", 0);
        UUID me = UUID.fromString(server.fixturePlayerUuid());
        // This game: signed in as the fixture member, sharing Flxme 50k.
        PresenceService mine = presence(client(server, "fixture-member"), true);
        mine.setOwnPack("flxme-50k");
        mine.onWorldJoin();
        clock.advance(300);
        assertEquals(1, server.presenceCalls.size(), "the first heartbeat went out");
        assertTrue(server.presenceCalls.get(0).contains("flxme-50k"));

        // A new player shows up: our lookup carries the token, so it must carry the pack too.
        mine.get(UUID.fromString("0b1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f12"));
        clock.advance(PresenceService.MIN_CALL_INTERVAL_MS + 300);
        assertEquals(2, server.presenceCalls.size(), "the lookup went out");
        assertTrue(server.presenceCalls.get(1).startsWith("token "));
        assertTrue(server.presenceCalls.get(1).contains("\"pack\":{\"slug\":\"flxme-50k\"}"), server.presenceCalls.get(1));

        // Another player's game (signed out) still sees our pack after our lookup.
        PresenceService theirs = presence(client(server, null), false);
        assertNull(theirs.get(me));
        clock.advance(300);
        PresenceDtos.User seen = theirs.get(me);
        assertNotNull(seen, "we are a Packs player for others");
        assertNotNull(seen.pack, "our shared pack was not erased by our own lookup");
        assertEquals("flxme-50k", seen.pack.slug);
        assertEquals("Flxme 50k", seen.pack.title);
        mine.onWorldLeave();
    }

    @Test
    void aHeartbeatThatMeetsTheSpacingIsSentLaterNotDropped() {
        final List<String> bodies = new ArrayList<String>();
        FakeHttp fake = new FakeHttp(r -> {
            bodies.add(new String(r.body, Json.UTF8));
            return FakeHttp.json(200, "{\"ttl\":300,\"users\":{}}");
        });
        PresenceService service = presence(client(fake, "jwt"), true);
        service.setOwnPack("bare-bones");
        // A lookup goes out first...
        service.get(UUID.fromString("0b1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f12"));
        clock.advance(300);
        assertEquals(1, fake.calls.get());
        // ...then the world join's heartbeat lands inside the 6 s spacing.
        service.onWorldJoin();
        clock.advance(300);
        assertEquals(1, fake.calls.get(), "spacing: not yet");
        assertTrue(service.heartbeatDue(), "the heartbeat waits, it is not dropped");
        clock.advance(PresenceService.MIN_CALL_INTERVAL_MS);
        assertEquals(2, fake.calls.get(), "the heartbeat went out as soon as the spacing allowed (not 90 s later)");
        assertTrue(bodies.get(1).contains("bare-bones"));
        assertFalse(service.heartbeatDue());
        // And the regular heartbeat follows.
        clock.advance(90_000);
        assertEquals(3, fake.calls.get());
        service.onWorldLeave();
    }

    @Test
    void aHeartbeatDuringACallInFlightIsSentAfterIt() {
        final List<Runnable> queued = new ArrayList<Runnable>();
        FakeHttp fake = new FakeHttp(r -> FakeHttp.json(200, "{\"ttl\":300,\"users\":{}}"));
        ApiClient api = client(fake, "jwt");
        // A background executor that runs only when the test says so: the call stays in flight.
        Executor held = queued::add;
        PresenceService service = new PresenceService(api, clock, held, MainThread.DIRECT, clock, new PresenceService.Preferences() {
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
                return true;
            }
        });
        service.setConfig(ModConfig.defaults());
        service.get(UUID.fromString("0b1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f12"));
        clock.advance(300);
        assertEquals(1, queued.size(), "the lookup is in flight");
        service.onWorldJoin();
        clock.advance(10_000);
        assertTrue(service.heartbeatDue());
        queued.remove(0).run(); // the lookup answers
        assertEquals(1, fake.calls.get());
        clock.advance(PresenceService.MIN_CALL_INTERVAL_MS);
        // The in-flight lookup announced us already (token on), so the due heartbeat was satisfied
        // only if it went out after: run what was queued.
        while (!queued.isEmpty()) queued.remove(0).run();
        assertTrue(fake.calls.get() >= 2, "the heartbeat followed the call that was in flight");
        assertFalse(service.heartbeatDue());
        service.onWorldLeave();
    }

    @Test
    void anonymousLookupsCarryNoIdentityHeaders() {
        final List<HttpRequest> seen = new ArrayList<HttpRequest>();
        FakeHttp fake = new FakeHttp(r -> {
            seen.add(r);
            return FakeHttp.json(200, "{\"ttl\":300,\"users\":{}}");
        });
        PresenceService anonymous = presence(client(fake, null), false);
        anonymous.get(UUID.fromString("0b1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f12"));
        clock.advance(300);
        assertEquals(1, seen.size());
        assertNull(seen.get(0).header("Authorization"));
        assertNull(seen.get(0).header("X-Packs-Install"), "no install id on a lookup that does not announce us");
        assertFalse(new String(seen.get(0).body, Json.UTF8).contains("pack\":{"));

        PresenceService signed = presence(client(fake, "jwt"), true);
        signed.get(UUID.fromString("0c1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f13"));
        clock.advance(300);
        assertEquals("Bearer jwt", seen.get(1).header("Authorization"));
        assertEquals("install-m4", seen.get(1).header("X-Packs-Install"));
    }

    // ------------------------------------------------------------------ sign-in renewal on world join

    private static final UUID PLAYER = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");

    private static final class Session implements MinecraftSession {
        final List<String> joined = new ArrayList<String>();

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

    private AuthService auth(FakeHttp fake, Session session, TokenStore store) {
        HttpPipeline http = new HttpPipeline(fake, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, clock);
        ApiClient api = new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install-1");
        AuthService auth = new AuthService(api, session, GAME, "install-1", store, Runnable::run, MainThread.DIRECT, clock);
        api.setTokenProvider(auth);
        return auth;
    }

    private static FakeHttp handshakeServer(final String verifyAnswer) {
        return new FakeHttp(r -> {
            if (r.url.contains("/auth/challenge")) return FakeHttp.json(200, "{\"challengeId\":\"chal_renew1\",\"expiresIn\":30}");
            if (r.url.contains("/auth/verify")) return FakeHttp.json(200, verifyAnswer);
            if (r.url.contains("/me")) return FakeHttp.json(200, "{\"user\":{\"username\":\"flxme\"}}");
            return FakeHttp.json(404, "{}");
        });
    }

    @Test
    void worldJoinRenewsAnExpiredSignInSilently() throws Exception {
        FakeHttp fake = handshakeServer("{\"state\":\"signed-in\",\"token\":\"fresh\",\"expiresAt\":\"2099-01-01T00:00:00Z\",\"me\":{}}");
        TokenStore store = TokenStore.inMemory();
        store.put(PLAYER.toString(), new TokenStore.Saved("old", clock.now() - 1000)); // expired a second ago
        Session session = new Session();
        AuthService auth = auth(fake, session, store);
        // restore() alone keeps it signed out (the bug: the icon vanished a day after the last sign-in).
        assertEquals(AuthService.Phase.SIGNED_OUT, auth.restore().get().phase);
        AuthService.State state = auth.restoreOrRenew().get();
        assertEquals(AuthService.Phase.SIGNED_IN, state.phase);
        assertEquals("fresh", auth.token());
        assertEquals(1, session.joined.size(), "one Mojang join, no browser");
    }

    @Test
    void worldJoinRenewsATokenNearExpiryAndKeepsTheOldOneMeanwhile() throws Exception {
        FakeHttp fake = handshakeServer("{\"state\":\"signed-in\",\"token\":\"fresh\",\"expiresAt\":\"2099-01-01T00:00:00Z\",\"me\":{}}");
        TokenStore store = TokenStore.inMemory();
        store.put(PLAYER.toString(), new TokenStore.Saved("old", clock.now() + 10 * 60_000L)); // 10 minutes left
        AuthService auth = auth(fake, new Session(), store);
        assertEquals(AuthService.Phase.SIGNED_IN, auth.restoreOrRenew().get().phase);
        assertEquals("fresh", store.get(PLAYER.toString()).token);
    }

    @Test
    void worldJoinNeverStartsALinkOrAnErrorAndLeavesNewAccountsAlone() throws Exception {
        FakeHttp link = handshakeServer("{\"state\":\"link-required\",\"link\":{\"code\":\"KQ7M2XRD\",\"url\":\"https://texturepacks.gg/link/KQ7M2XRD\","
                + "\"expiresAt\":\"2099-01-01T00:00:00Z\",\"pollToken\":\"poll_x\"}}");
        TokenStore store = TokenStore.inMemory();
        store.put(PLAYER.toString(), new TokenStore.Saved("old", clock.now() - 1000));
        AuthService auth = auth(link, new Session(), store);
        AuthService.State state = auth.restoreOrRenew().get();
        assertEquals(AuthService.Phase.SIGNED_OUT, state.phase, "no link screen state from a world join");
        for (HttpRequest r : link.requests) assertFalse(r.url.contains("/auth/link/"), "no link poll");

        FakeHttp untouched = handshakeServer("{}");
        Session session = new Session();
        AuthService fresh = auth(untouched, session, TokenStore.inMemory());
        assertEquals(AuthService.Phase.SIGNED_OUT, fresh.restoreOrRenew().get().phase);
        assertEquals(0, untouched.calls.get(), "an account never signed in here is left alone");
        assertTrue(session.joined.isEmpty());
    }

    // ------------------------------------------------------------------ config from disk at start

    @Test
    void theLastServerConfigIsUsedFromTheStart() throws Exception {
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
        final String body = "{\"minModVersion\":\"0.1.0\",\"features\":{\"presence\":false,\"recolor\":false,\"enthusiasts\":true,\"install\":true},"
                + "\"limits\":{\"free\":{\"packs\":40,\"recolors\":4},\"member\":{\"packs\":250,\"recolors\":50}}}";
        FakeHttp fake = new FakeHttp(r -> FakeHttp.withHeader(FakeHttp.json(200, body), "ETag", "\"c1\""));
        ApiTarget target = ApiTarget.parse("https://api.texturepacks.gg");
        PacksCore first = new PacksCore(info, new Session(), MainThread.DIRECT, fake, null, target, clock);
        assertTrue(first.config().features.presence, "defaults before any answer");
        first.refreshConfigNow();
        assertFalse(first.config().features.recolor);
        first.shutdown();

        FakeHttp offline = new FakeHttp(r -> {
            throw new IOException("offline");
        });
        PacksCore second = new PacksCore(info, new Session(), MainThread.DIRECT, offline, null, target, clock);
        assertFalse(second.config().features.recolor, "the saved config applies at start, before any request");
        assertFalse(second.config().features.presence);
        assertEquals(40, second.config().limits.free.packs);
        assertEquals(0, offline.calls.get(), "reading it made no request");
        second.shutdown();
    }

    // ------------------------------------------------------------------ see-through

    private static byte[] png(int size, int alpha) throws IOException {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) img.setRGB(x, y, (alpha << 24) | 0x777777);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private File zip(String name, String[] paths, byte[][] contents) throws IOException {
        File f = new File(temp, name);
        ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(f));
        try {
            zip.putNextEntry(new ZipEntry("pack.mcmeta"));
            zip.write("{\"pack\":{\"pack_format\":34,\"description\":\"test\"}}".getBytes(Json.UTF8));
            zip.closeEntry();
            for (int i = 0; i < paths.length; i++) {
                zip.putNextEntry(new ZipEntry(paths[i]));
                zip.write(contents[i]);
                zip.closeEntry();
            }
        } finally {
            zip.close();
        }
        return f;
    }

    @Test
    void seeThroughPacksAreFoundAndNormalPacksAreNot() throws Exception {
        assertTrue(SeeThrough.solidTextures().contains("stone"));
        assertTrue(SeeThrough.solidTextures().contains("deepslate"));
        assertFalse(SeeThrough.solidTextures().contains("glass"), "glass is see-through in vanilla too");
        assertFalse(SeeThrough.solidTextures().contains("oak_leaves"));

        File xray = zip("xray.zip", new String[]{"assets/minecraft/textures/block/stone.png", "assets/minecraft/textures/block/dirt.png"},
                new byte[][]{png(16, 0), png(16, 255)});
        SeeThrough.Report flagged = SeeThrough.check(xray);
        assertTrue(flagged.flagged());
        assertEquals(Collections.singletonList("stone"), flagged.seeThrough);

        // A clear glass texture is fine (glass is not on the solid list), so is a big opaque stone.
        File normal = zip("normal.zip", new String[]{"assets/minecraft/textures/block/glass.png", "assets/minecraft/textures/block/stone.png"},
                new byte[][]{png(16, 0), png(512, 255)});
        assertFalse(SeeThrough.check(normal).flagged());

        // A quarter or less of see-through pixels is not flagged (ore speckles, cracks).
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) img.setRGB(x, y, (y < 4 ? 0 : 0xFF) << 24 | 0x333333);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        File quarter = zip("quarter.zip", new String[]{"assets/minecraft/textures/block/deepslate.png"}, new byte[][]{out.toByteArray()});
        assertFalse(SeeThrough.check(quarter).flagged());

        // Old folder name (textures/blocks) of 1.12 and older packs counts too.
        File legacy = zip("legacy.zip", new String[]{"assets/minecraft/textures/blocks/stone.png"}, new byte[][]{png(16, 10)});
        assertTrue(SeeThrough.check(legacy).flagged());
    }

    // ------------------------------------------------------------------ drag and drop import

    @Test
    void droppedPacksAreCopiedUnderAFreeNameAndOthersAreSkipped() throws Exception {
        File packs = new File(temp, "resourcepacks");
        packs.mkdirs();
        File drop = new File(temp, "Downloads");
        drop.mkdirs();
        File pack = zip("My Pack.zip", new String[0], new byte[0][]);
        File dropped = new File(drop, "My Pack.zip");
        java.nio.file.Files.copy(pack.toPath(), dropped.toPath());
        // The player already has a file of that name: it must stay untouched.
        File existing = new File(packs, "My Pack.zip");
        java.nio.file.Files.write(existing.toPath(), "mine".getBytes(Json.UTF8));
        File text = new File(drop, "notes.txt");
        java.nio.file.Files.write(text.toPath(), "hello".getBytes(Json.UTF8));
        File fakeZip = new File(drop, "fake.zip");
        java.nio.file.Files.write(fakeZip.toPath(), "not a zip".getBytes(Json.UTF8));

        PackImport.Result result = PackImport.importZips(Arrays.asList(dropped, text, fakeZip), packs);
        assertEquals(Collections.singletonList("My Pack (2).zip"), result.imported);
        assertEquals(2, result.skipped);
        assertEquals("mine", new String(java.nio.file.Files.readAllBytes(existing.toPath()), Json.UTF8));
        assertTrue(dropped.isFile(), "a copy, never a move");
        assertEquals(dropped.length(), new File(packs, "My Pack (2).zip").length());
        String[] left = packs.list();
        assertEquals(2, left.length, "no temporary files left: " + Arrays.toString(left));
    }

    // ------------------------------------------------------------------ recents, profiles, diagnostics

    @Test
    void recentlyViewedKeepsTheFullestCardAndProfilesNormaliseAddresses() {
        Executor direct = Runnable::run;
        Recents recents = new Recents(new JsonFile<Recents.Data>(new File(temp, "recents.json"), Recents.Data.class, direct));
        ModCard full = new ModCard();
        full.slug = "flxme-50k";
        full.title = "Flxme 50k";
        full.thumb = "https://api.texturepacks.gg/mod/v1/img/320/x.jpg";
        full.updated = 5;
        recents.push(full);
        ModCard stub = new ModCard();
        stub.slug = "flxme-50k";
        stub.title = "Flxme 50k";
        recents.push(stub);
        assertEquals("https://api.texturepacks.gg/mod/v1/img/320/x.jpg", recents.card("flxme-50k").thumb, "a stub never replaces the full card");
        ModCard other = new ModCard();
        other.slug = "bare-bones";
        other.title = "Bare Bones";
        recents.push(other);
        assertEquals("bare-bones", recents.cards(12).get(0).slug, "newest first");
        assertEquals(2, recents.cards(12).size());
        ModCard bad = new ModCard();
        bad.slug = "../x";
        recents.push(bad);
        assertEquals(2, recents.cards(12).size(), "bad slugs are never kept");

        assertEquals("play.example.net", Profiles.key(" Play.Example.NET:25565 "));
        assertEquals("play.example.net:25570", Profiles.key("play.example.net:25570"));
        assertNull(Profiles.key("  "));
        Profiles profiles = new Profiles(new JsonFile<Profiles.Data>(new File(temp, "profiles.json"), Profiles.Data.class, direct));
        profiles.put(Profiles.key("play.example.net"), "Example", Arrays.asList("vanilla", "file/Dewier 140k.zip"), 1);
        assertEquals(Arrays.asList("vanilla", "file/Dewier 140k.zip"), profiles.get("play.example.net").stack);
        assertEquals("Example", profiles.get("play.example.net").name);
    }

    @Test
    void diagnosticsNeverCarryTokensOrCodes() {
        assertEquals("Authorization: Bearer <hidden>", Log.redact("Authorization: Bearer eyJhbGciOi.abc.def"));
        assertEquals("token=<hidden> rest", Log.redact("token=abcdef123456 rest"));
        assertEquals("\"pollToken\":\"<hidden>\"", Log.redact("\"pollToken\":\"pt_1234567890\""));
        assertEquals("<hidden> in a message", Log.redact("eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.sig_part in a message"));
        assertEquals("nothing secret here", Log.redact("nothing secret here"));
        Log.warn("could not save: code=KQ7M2XRD");
        String last = Log.recentProblems().get(Log.recentProblems().size() - 1);
        assertTrue(last.contains("code=<hidden>"), last);
        assertFalse(last.contains("KQ7M2XRD"));
    }
}
