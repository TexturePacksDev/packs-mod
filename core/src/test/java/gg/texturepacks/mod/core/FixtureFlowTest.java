package gg.texturepacks.mod.core;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModConfig;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.auth.TokenStore;
import gg.texturepacks.mod.core.fixtures.FixtureHttp;
import gg.texturepacks.mod.core.fixtures.FixtureSession;
import gg.texturepacks.mod.core.http.EtagStore;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.install.Installer;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.platform.GameInfo;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.platform.MinecraftSession;
import gg.texturepacks.mod.core.tasks.Clock;
import gg.texturepacks.mod.core.util.Hashing;
import gg.texturepacks.mod.core.util.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The fixture server's sign-in and install paths (what the dev client and the gametests use),
 * plus the safety rules for server strings: bad slugs never reach a path, untrusted links fall
 * back to texturepacks.gg.
 */
class FixtureFlowTest {
    @AfterEach
    void clearAccount() {
        System.clearProperty(FixtureSession.ACCOUNT_PROPERTY);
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

    private static final MinecraftSession DEV = new MinecraftSession() {
        @Override
        public UUID profileId() {
            return UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");
        }

        @Override
        public String name() {
            return "Dev";
        }

        @Override
        public boolean isOnlineAccount() {
            return false;
        }

        @Override
        public void joinServer(String serverId) {
            throw new AssertionError("the dev session never joins");
        }
    };

    private static File fixtureDir() throws Exception {
        File dir = Files.createTempDirectory("fixtures").toFile();
        new File(dir, "files").mkdirs();
        new File(dir, "packs").mkdirs();
        Files.write(new File(dir, "me-member.json").toPath(), ("{\"user\":{\"username\":\"flxme\"},\"minecraft\":{\"uuid\":\"$UUID\",\"name\":\"$NAME\"},"
                + "\"membership\":{\"active\":true},\"limits\":{\"resetsAt\":\"$RESETS_AT\",\"packs\":{\"used\":3,\"limit\":250}}}").getBytes("UTF-8"));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream zip = new ZipOutputStream(bytes);
        zip.putNextEntry(new ZipEntry("pack.mcmeta"));
        zip.write("{\"pack\":{\"pack_format\":97,\"description\":\"t\"}}".getBytes("UTF-8"));
        zip.closeEntry();
        zip.close();
        Files.write(new File(dir, "files/test-pack-97.zip").toPath(), bytes.toByteArray());
        Files.write(new File(dir, "packs/test-pack.json").toPath(), "{\"card\":{\"slug\":\"test-pack\",\"title\":\"Test Pack\"}}".getBytes("UTF-8"));
        return dir;
    }

    @Test
    void fixtureAccountSignsInThroughTheHandshakeAndInstallsARealZip() throws Exception {
        File fixtures = fixtureDir();
        File game = Files.createTempDirectory("game").toFile();
        HttpPipeline http = new HttpPipeline(new FixtureHttp(fixtures, "api.texturepacks.gg", 0), "PacksMod/test",
                Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, Clock.SYSTEM);
        ApiClient api = new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install-1");
        FixtureSession session = new FixtureSession(DEV);
        Executor direct = Runnable::run;
        AuthService auth = new AuthService(api, session, GAME, "install-1", TokenStore.inMemory(), direct, MainThread.DIRECT, Clock.SYSTEM);
        api.setTokenProvider(auth);

        // No fixture account: offline like the dev client, browse only.
        assertEquals(AuthService.Phase.OFFLINE_ACCOUNT, auth.signIn().get(5, TimeUnit.SECONDS).phase);

        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, "member");
        AuthService.State state = auth.signIn().get(5, TimeUnit.SECONDS);
        assertEquals(AuthService.Phase.SIGNED_IN, state.phase, String.valueOf(state));
        assertTrue(state.me.isMember());
        assertEquals("Dev", state.me.minecraft.name);
        assertEquals(1, session.joins().size());
        assertEquals(AuthService.serverIdFor("x").length() > 0, true);

        Library library = new Library(new File(game, "packs/library.json"));
        Installer installer = new Installer(api, http, library, new File(game, "resourcepacks"), null, MainThread.DIRECT, Clock.SYSTEM);
        Installer.Job job = installer.installNow("test-pack", "Test Pack", 97, null, 1L, null);
        assertEquals(Installer.Phase.DONE, job.phase(), String.valueOf(job.failure()));
        File installed = new File(game, "resourcepacks/Test Pack.zip");
        assertTrue(installed.isFile());
        assertEquals(Hashing.sha256Hex(new File(fixtures, "files/test-pack-97.zip")), job.result().sha256);
        assertEquals("converted", job.result().kind);
    }

    @Test
    void cappedAndLinkAccountsAnswerLikeTheServer() throws Exception {
        File fixtures = fixtureDir();
        HttpPipeline http = new HttpPipeline(new FixtureHttp(fixtures, "api.texturepacks.gg", 0), "PacksMod/test",
                Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, Clock.SYSTEM);
        ApiClient api = new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install-1");
        AuthService auth = new AuthService(api, new FixtureSession(DEV), GAME, "install-1", TokenStore.inMemory(),
                Runnable::run, MainThread.DIRECT, Clock.SYSTEM);
        api.setTokenProvider(auth);

        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, "capped");
        assertEquals(AuthService.Phase.SIGNED_IN, auth.signIn().get(5, TimeUnit.SECONDS).phase);
        try {
            api.install("test-pack", 97, null, 0);
            throw new AssertionError("capped account must get 429");
        } catch (ApiException e) {
            assertEquals(429, e.status);
            assertEquals("daily-packs", e.code);
            assertEquals(250, e.intField("memberLimit", 0));
            assertNotNull(e.stringField("resetsAt"));
        }
        auth.signOut().get(5, TimeUnit.SECONDS);

        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, "link");
        System.setProperty("packs.fixtures.linkAfterMs", "0");
        try {
            AuthService.State linked = auth.signIn().get(5, TimeUnit.SECONDS);
            // LINK_REQUIRED comes first; the poll then signs in (the fixture approves at once).
            assertTrue(linked.phase == AuthService.Phase.LINK_REQUIRED || linked.phase == AuthService.Phase.SIGNED_IN);
            AuthService.State end = auth.awaitTerminal().get(10, TimeUnit.SECONDS);
            assertEquals(AuthService.Phase.SIGNED_IN, end.phase);
        } finally {
            System.clearProperty("packs.fixtures.linkAfterMs");
        }
    }

    @Test
    void badSlugsAreDroppedAndUntrustedLinksFallBack() {
        Catalog.Page page = Json.parse("{\"items\":[{\"slug\":\"ok-pack\"},{\"slug\":\"../etc\"},{\"slug\":\"a b\"},{\"slug\":\""
                + new String(new char[201]).replace('\0', 'a') + "\"},{\"slug\":\"" + new String(new char[200]).replace('\0', 'b') + "\"}]}", Catalog.Page.class);
        page.normalize();
        assertEquals(2, page.items.size());
        assertEquals("ok-pack", page.items.get(0).slug);

        ModConfig config = Json.parse("{\"links\":{\"site\":\"http://texturepacks.gg\",\"enthusiasts\":\"https://evil.example/enthusiasts\","
                + "\"privacy\":\"https://texturepacks.gg/privacy/\"}}", ModConfig.class).normalized();
        assertEquals("https://texturepacks.gg", config.links.site);
        assertEquals("https://texturepacks.gg/enthusiasts", config.links.enthusiasts);
        assertEquals("https://texturepacks.gg/privacy", config.links.privacy);
        ModConfig nulls = Json.parse("{\"links\":{\"site\":null}}", ModConfig.class).normalized();
        assertEquals("https://texturepacks.gg", nulls.links.site);
        assertTrue(ModConfig.isTrustedLink("https://www.texturepacks.gg/packs/a"));
        assertFalse(ModConfig.isTrustedLink("https://texturepacks.gg.evil.com/"));
        assertFalse(ModConfig.isTrustedLink("https://user@texturepacks.gg/"));
        assertFalse(ModConfig.isTrustedLink("javascript:alert(1)"));
    }
}
