package gg.texturepacks.mod.core;

import com.google.gson.JsonObject;
import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.ModConfig;
import gg.texturepacks.mod.core.auth.Iso;
import gg.texturepacks.mod.core.fixtures.FixtureHttp;
import gg.texturepacks.mod.core.http.EtagStore;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.http.HttpRequest;
import gg.texturepacks.mod.core.http.HttpResponse;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.install.LibraryScan;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.presence.PresenceService;
import gg.texturepacks.mod.core.tasks.Clock;
import gg.texturepacks.mod.core.testutil.FakeHttp;
import gg.texturepacks.mod.core.testutil.ManualClock;
import gg.texturepacks.mod.core.util.Hashing;
import gg.texturepacks.mod.core.util.Json;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Core changes of M3 and the M2 review fixes that live in the core. */
class M3CoreTest {

    // ------------------------------------------------------------------ Iso (hand parser)

    @Test
    void isoParsesTheApiShapesWithoutFormatters() throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSX", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        long expected = f.parse("2026-11-08T12:34:56.789Z").getTime();
        assertEquals(expected, Iso.parseMillis("2026-11-08T12:34:56.789Z", -1));
        assertEquals(expected - 789, Iso.parseMillis("2026-11-08T12:34:56Z", -1));
        assertEquals(expected - 789, Iso.parseMillis("2026-11-08T14:34:56+02:00", -1), "an offset is the same instant");
        assertEquals(expected - 789, Iso.parseMillis("2026-11-08T11:34:56-0100", -1));
        assertEquals(expected, Iso.parseMillis(" 2026-11-08T12:34:56.789123Z ", -1), "micro seconds are cut to millis");
        assertEquals(0L, Iso.parseMillis("1970-01-01T00:00:00Z", -1));
        assertEquals(951782400000L, Iso.parseMillis("2000-02-29T00:00:00Z", -1), "leap day");
        assertEquals(-1L, Iso.parseMillis("2026-13-08T12:34:56Z", -1));
        assertEquals(-1L, Iso.parseMillis("not a date", -1));
        assertEquals(-1L, Iso.parseMillis("2026-11-08T12:34:56", -1), "a zone is required");
        assertEquals(-1L, Iso.parseMillis(null, -1));
    }

    // ------------------------------------------------------------------ error codes

    @Test
    void serverErrorCodesAreOnlyKeptWhenPlain() {
        ApiException ok = ApiException.fromResponse(429, "{\"error\":\"daily-packs\"}".getBytes(Json.UTF8), 0);
        assertEquals("daily-packs", ok.code);
        ApiException lookup = ApiException.fromResponse(400, "{\"error\":\"${jndi:ldap://x}\"}".getBytes(Json.UTF8), 0);
        assertEquals(ApiException.HTTP, lookup.code, "anything but kebab-case words is replaced");
        ApiException upper = ApiException.fromResponse(429, "{\"error\":\"Daily Packs\"}".getBytes(Json.UTF8), 0);
        assertEquals(ApiException.RATE_LIMITED, upper.code);
    }

    // ------------------------------------------------------------------ presence opt-out

    @Test
    void hiddenIconMeansNoTokenOnAnyPresenceCall() {
        ManualClock clock = new ManualClock();
        final List<HttpRequest> seen = new ArrayList<HttpRequest>();
        FakeHttp fake = new FakeHttp(r -> {
            seen.add(r);
            return FakeHttp.json(200, "{\"ttl\":300,\"users\":{}}");
        });
        HttpPipeline http = new HttpPipeline(fake, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, clock);
        ApiClient api = new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install");
        api.setTokenProvider(new ApiClient.TokenProvider() {
            @Override
            public String token() {
                return "secret-token";
            }

            @Override
            public void onUnauthorized(String token) {
            }
        });
        final boolean[] showMine = {false};
        PresenceService presence = new PresenceService(api, clock, Runnable::run, MainThread.DIRECT, clock, new PresenceService.Preferences() {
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

            @Override
            public boolean showMyIcon() {
                return showMine[0];
            }
        });
        presence.setConfig(ModConfig.defaults());
        presence.setOwnPack("flxme-50k");
        UUID other = UUID.fromString("0f1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f01");
        presence.onWorldJoin();
        presence.get(other);
        clock.advance(1_000);
        assertEquals(1, seen.size(), "the lookup still goes out");
        assertNull(seen.get(0).header("Authorization"), "without the token: the server cannot refresh our presence");
        assertFalse(new String(seen.get(0).body, Json.UTF8).contains("flxme-50k"), "and no pack is shared");
        clock.advance(200_000);
        assertEquals(1, seen.size(), "no heartbeat while the icon is hidden");

        showMine[0] = true;
        presence.onWorldJoin();
        clock.advance(10_000);
        HttpRequest beat = seen.get(seen.size() - 1);
        assertNotNull(beat.header("Authorization"), "shown again: the heartbeat carries the token");
        assertTrue(new String(beat.body, Json.UTF8).contains("flxme-50k"));
    }

    // ------------------------------------------------------------------ library scan

    @Test
    void scanHandsOverTheListingFirstAndReusesInstallHashes() throws Exception {
        File game = Files.createTempDirectory("scan2").toFile();
        File packs = new File(game, "resourcepacks");
        packs.mkdirs();
        byte[] ours = packZip("{\"pack\":{\"pack_format\":97}}");
        byte[] theirs = packZip("{\"pack\":{\"pack_format\":34}}");
        Files.write(new File(packs, "Ours.zip").toPath(), ours);
        Files.write(new File(packs, "Theirs.zip").toPath(), theirs);
        Library library = new Library(new File(game, "packs/library.json"));
        Library.Entry entry = new Library.Entry();
        entry.slug = "ours";
        entry.title = "Ours";
        entry.file = "Ours.zip";
        entry.fmt = 97;
        entry.size = ours.length;
        // Not the file's real hash: proves the scan takes the install record's hash instead of reading the zip.
        entry.sha256 = "ab" + Hashing.sha256Hex(ours).substring(2);
        library.add(entry);
        final AtomicInteger calls = new AtomicInteger();
        FakeHttp fake = new FakeHttp(r -> {
            calls.incrementAndGet();
            if (r.url.endsWith("/packs/batch")) return FakeHttp.json(200, "{\"items\":[]}");
            return FakeHttp.json(200, "{\"matches\":{}}");
        });
        HttpPipeline http = new HttpPipeline(fake, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, Clock.SYSTEM);
        ApiClient api = new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install-1");
        LibraryScan scan = new LibraryScan(packs, library, api, new File(game, "packs/hashes.json"));
        final List<List<LibraryScan.Item>> listed = new ArrayList<List<LibraryScan.Item>>();
        final int[] callsAtListing = {-1};
        List<LibraryScan.Item> items = scan.scan(true, 1_000L, partial -> {
            listed.add(partial);
            callsAtListing[0] = calls.get();
        });
        assertEquals(1, listed.size());
        assertEquals(0, callsAtListing[0], "the listing comes before any request");
        assertEquals(2, listed.get(0).size());
        assertEquals("Ours.zip", listed.get(0).get(0).file, "Packs installs first in the listing too");
        assertEquals(entry.sha256, listed.get(0).get(0).sha256, "an install's hash is known at once");
        assertNull(listed.get(0).get(1).sha256, "a new player zip is not hashed yet in the listing");
        assertEquals(entry.sha256, items.get(0).sha256, "and never re-hashed");
        assertEquals(Hashing.sha256Hex(theirs), items.get(1).sha256);
        assertTrue(listed.get(0).get(1) != items.get(1), "the listing is a snapshot, not the scan's own items");
    }

    private static byte[] packZip(String mcmeta) throws java.io.IOException {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(bytes);
        zip.putNextEntry(new java.util.zip.ZipEntry("pack.mcmeta"));
        zip.write(mcmeta.getBytes(Json.UTF8));
        zip.closeEntry();
        zip.close();
        return bytes.toByteArray();
    }

    // ------------------------------------------------------------------ fixtures

    @Test
    void fixturePresenceAnswersOnlyTheAskedPlayersAndRecolorPreviewIsAStrip() throws Exception {
        File fixtures = new File(System.getProperty("user.dir")).getParentFile().toPath().resolve("fixtures").toFile();
        if (!new File(fixtures, "presence.json").isFile()) fixtures = new File("fixtures");
        FixtureHttp http = new FixtureHttp(fixtures, "api.texturepacks.gg", 0);
        JsonObject all = Json.parseObjectOrNull(new String(Files.readAllBytes(new File(fixtures, "presence.json").toPath()), Json.UTF8));
        String first = all.getAsJsonObject("users").entrySet().iterator().next().getKey();
        HttpRequest ask = HttpRequest.method("POST", "https://api.texturepacks.gg/mod/v1/presence")
                .body(("{\"uuids\":[\"" + first + "\",\"00000000-0000-4000-8000-000000000000\"]}").getBytes(Json.UTF8), "application/json").build();
        HttpResponse answer = http.send(ask);
        JsonObject users = Json.parseObjectOrNull(new String(answer.body, Json.UTF8)).getAsJsonObject("users");
        assertEquals(1, users.entrySet().size());
        assertTrue(users.has(first));

        HttpResponse strip = http.send(HttpRequest.method("GET",
                "https://api.texturepacks.gg/mod/v1/packs/dewier-140k/recolor-preview?color=red&size=32").build());
        assertEquals(200, strip.status);
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(strip.body));
        assertEquals(256, image.getWidth());
        assertEquals(32, image.getHeight());
        HttpResponse bad = http.send(HttpRequest.method("GET",
                "https://api.texturepacks.gg/mod/v1/packs/dewier-140k/recolor-preview?color=nope&size=32").build());
        assertEquals(400, bad.status);
    }
}
