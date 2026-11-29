package gg.texturepacks.mod.core.http;

import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.cache.DiskCache;
import gg.texturepacks.mod.core.cache.DiskEtagStore;
import gg.texturepacks.mod.core.testutil.FakeHttp;
import gg.texturepacks.mod.core.testutil.ManualClock;
import gg.texturepacks.mod.core.util.Json;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpPipelineTest {
    private static final String API = "https://api.texturepacks.gg/mod/v1";
    private final ManualClock clock = new ManualClock();

    private HttpPipeline pipeline(FakeHttp fake, EtagStore etags) {
        return new HttpPipeline(fake, "PacksMod/test (Minecraft 26.3; fabric; +https://texturepacks.gg)",
                Collections.singleton("api.texturepacks.gg"), etags, clock);
    }

    private static HttpRequest apiGet(String path) {
        return HttpRequest.get(API + path).header("Authorization", "Bearer secret")
                .header(HttpPipeline.HEADER_INSTALL, "install-1").expectJson(true).build();
    }

    @Test
    void sendsUserAgentAndGzipAndIdentityOnlyToTheApi() throws Exception {
        FakeHttp fake = new FakeHttp(r -> FakeHttp.json(200, "{}"));
        HttpPipeline http = pipeline(fake, null);
        http.execute(apiGet("/me"));
        HttpRequest sent = fake.last();
        assertTrue(sent.header("User-Agent").startsWith("PacksMod/"));
        assertEquals("gzip", sent.header("Accept-Encoding"));
        assertEquals("Bearer secret", sent.header("Authorization"));
        assertEquals("install-1", sent.header(HttpPipeline.HEADER_INSTALL));

        http.execute(HttpRequest.get("https://images.example.com/x.png").header("Authorization", "Bearer secret")
                .header(HttpPipeline.HEADER_INSTALL, "install-1").build());
        HttpRequest other = fake.last();
        assertNull(other.header("Authorization"), "token must never reach another host");
        assertNull(other.header(HttpPipeline.HEADER_INSTALL));
        assertTrue(other.header("User-Agent").startsWith("PacksMod/"));

        http.execute(HttpRequest.get("http://api.texturepacks.gg/mod/v1/me").header("Authorization", "Bearer secret").build());
        assertNull(fake.last().header("Authorization"), "never over plain http");
    }

    @Test
    void identityHeadersAreStrippedOnRedirectToAnotherHost() throws Exception {
        FakeHttp fake = new FakeHttp(r -> {
            if (r.url.startsWith(API)) {
                Map<String, String> h = new LinkedHashMap<String, String>();
                h.put("Location", "https://r2.example.com/file.zip?sig=1");
                return HttpResponse.buffered(302, h, new byte[0], r.url);
            }
            return FakeHttp.bytes(200, new byte[]{1, 2, 3}, "application/zip");
        });
        HttpResponse response = pipeline(fake, null).execute(apiGet("/packs/x/file"));
        assertEquals(200, response.status);
        assertEquals(2, fake.requests.size());
        assertEquals("Bearer secret", fake.requests.get(0).header("Authorization"));
        assertNull(fake.requests.get(1).header("Authorization"));
        assertNull(fake.requests.get(1).header(HttpPipeline.HEADER_INSTALL));
        assertEquals("https://r2.example.com/file.zip?sig=1", fake.requests.get(1).url);
    }

    @Test
    void etagRevalidationServesStoredBodyOn304() throws Exception {
        DiskEtagStore etags = new DiskEtagStore(new DiskCache(Files.createTempDirectory("etag").toFile(), 1 << 20), clock);
        FakeHttp fake = new FakeHttp(r -> "\"v1\"".equals(r.header("If-None-Match"))
                ? HttpResponse.buffered(304, null, new byte[0], r.url)
                : FakeHttp.json(200, "{\"sections\":[]}", "\"v1\""));
        HttpPipeline http = pipeline(fake, etags);
        HttpRequest get = HttpRequest.get(API + "/home?fmt=97").etag(true).expectJson(true).build();

        HttpResponse first = http.execute(get);
        assertFalse(first.fromCache);
        assertNull(fake.last().header("If-None-Match"));

        HttpResponse second = http.execute(get);
        assertEquals("\"v1\"", fake.last().header("If-None-Match"));
        assertEquals(200, second.status);
        assertTrue(second.fromCache);
        assertEquals("{\"sections\":[]}", second.text());
    }

    @Test
    void offlineFallsBackToStoredBody() throws Exception {
        DiskEtagStore etags = new DiskEtagStore(new DiskCache(Files.createTempDirectory("etag").toFile(), 1 << 20), clock);
        FakeHttp fake = new FakeHttp(r -> FakeHttp.json(200, "{\"a\":1}", "\"e\""));
        HttpPipeline http = pipeline(fake, etags);
        HttpRequest get = HttpRequest.get(API + "/filters").etag(true).build();
        http.execute(get);
        fake.setHandler(r -> {
            throw new java.net.UnknownHostException("api.texturepacks.gg");
        });
        HttpResponse offline = http.execute(get);
        assertTrue(offline.fromCache);
        assertEquals("offline", offline.header("x-packs-cache"));

        ApiException e = assertThrows(ApiException.class, () -> http.execute(HttpRequest.get(API + "/config").etag(true).build()));
        assertTrue(e.isOffline());
    }

    @Test
    void identicalGetsInFlightShareOneCall() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        FakeHttp fake = new FakeHttp(r -> {
            entered.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            return FakeHttp.json(200, "{\"n\":1}");
        });
        final HttpPipeline http = pipeline(fake, null);
        final HttpRequest get = HttpRequest.get(API + "/home?fmt=97").build();
        final List<HttpResponse> results = Collections.synchronizedList(new ArrayList<HttpResponse>());
        List<Thread> threads = new ArrayList<Thread>();
        for (int i = 0; i < 5; i++) {
            Thread t = new Thread(() -> {
                try {
                    results.add(http.execute(get));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            threads.add(t);
            t.start();
            if (i == 0) assertTrue(entered.await(5, TimeUnit.SECONDS));
        }
        // Give the followers time to join the in-flight call, then let it finish.
        long deadline = System.currentTimeMillis() + 2000;
        while (System.currentTimeMillis() < deadline && http.inFlightCount() != 1) Thread.sleep(5);
        Thread.sleep(100);
        release.countDown();
        for (Thread t : threads) t.join(5000);
        assertEquals(5, results.size());
        assertEquals(1, fake.calls.get(), "five identical GETs, one network call");
        assertEquals(0, http.inFlightCount());

        // A different URL is not coalesced, and a finished call is not reused.
        http.execute(get);
        assertEquals(2, fake.calls.get());
    }

    @Test
    void rateLimitPausesTheRouteGroupWithoutTouchingTheNetwork() throws Exception {
        FakeHttp fake = new FakeHttp(r -> FakeHttp.withHeader(
                FakeHttp.json(429, "{\"error\":\"rate-limited\",\"retryAfterSeconds\":20}"), "Retry-After", "20"));
        HttpPipeline http = pipeline(fake, null);
        HttpResponse first = http.execute(apiGet("/packs?q=a"));
        assertEquals(429, first.status);
        ApiException e = assertThrows(ApiException.class, () -> http.execute(apiGet("/packs?q=b")));
        assertTrue(e.isRateLimited());
        assertEquals(20, e.retryAfterSeconds);
        assertEquals(1, fake.calls.get(), "the second call failed fast");

        fake.setHandler(r -> FakeHttp.json(200, "{}"));
        assertEquals(200, http.execute(apiGet("/config")).status, "other route groups keep working");
        clock.advance(21_000);
        assertEquals(200, http.execute(apiGet("/packs?q=c")).status);
    }

    @Test
    void cloudflarePagesBecomeAnError() throws Exception {
        FakeHttp fake = new FakeHttp(r -> FakeHttp.withHeader(
                FakeHttp.bytes(403, "<html>Just a moment...</html>".getBytes("UTF-8"), "text/html; charset=UTF-8"), "cf-ray", "8a1"));
        HttpPipeline http = pipeline(fake, null);
        ApiException html = assertThrows(ApiException.class, () -> http.execute(apiGet("/home?fmt=1")));
        assertTrue(html.isCloudflare());

        // An outage page (502 HTML from the CDN) is an HTTP error, not a challenge: the UI offers Retry.
        fake.setHandler(r -> FakeHttp.withHeader(
                FakeHttp.bytes(502, "<html>Bad gateway</html>".getBytes("UTF-8"), "text/html"), "cf-ray", "8a2"));
        assertEquals(502, http.execute(apiGet("/home?fmt=2")).status);

        fake.setHandler(r -> FakeHttp.withHeader(FakeHttp.json(403, "{}"), "cf-mitigated", "challenge"));
        ApiException challenge = assertThrows(ApiException.class, () -> http.execute(apiGet("/packs/x/install")));
        assertTrue(challenge.isCloudflare());
    }

    @Test
    void gzipBodiesAreDecoded() throws Exception {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        GZIPOutputStream gz = new GZIPOutputStream(raw);
        gz.write("{\"ok\":true}".getBytes("UTF-8"));
        gz.close();
        final byte[] compressed = raw.toByteArray();
        FakeHttp fake = new FakeHttp(r -> FakeHttp.withHeader(FakeHttp.bytes(200, compressed, "application/json"), "Content-Encoding", "gzip"));
        HttpResponse response = pipeline(fake, null).execute(apiGet("/config"));
        assertArrayEquals("{\"ok\":true}".getBytes(Json.UTF8), response.body);
        assertNull(response.header("content-encoding"));
    }

    @Test
    void retryAfterParsesSecondsAndDates() {
        assertEquals(30, HttpPipeline.retryAfterSeconds("30"));
        assertEquals(0, HttpPipeline.retryAfterSeconds("garbage"));
        assertEquals(0, HttpPipeline.retryAfterSeconds(null));
        assertEquals(86_400, HttpPipeline.retryAfterSeconds("Wed, 21 Oct 2099 07:28:00 GMT"), "clamped, never overflows");
        assertEquals(86_400, HttpPipeline.retryAfterSeconds("99999999999"));
        assertEquals(0, HttpPipeline.retryAfterSeconds("Thu, 01 Jan 1970 00:00:00 GMT"));
    }

    @Test
    void gateKeysAreMethodPlusRouteTemplate() {
        assertEquals("get api.texturepacks.gg/packs", HttpPipeline.gateKey("GET", API + "/packs?q=x"));
        assertEquals("get api.texturepacks.gg/packs/*", HttpPipeline.gateKey("GET", API + "/packs/abc"));
        assertEquals("post api.texturepacks.gg/packs/*/install", HttpPipeline.gateKey("POST", API + "/packs/abc/install"));
        assertEquals("post api.texturepacks.gg/packs/*/prepare", HttpPipeline.gateKey("POST", API + "/packs/abc/prepare"));
        assertEquals("post api.texturepacks.gg/packs/batch", HttpPipeline.gateKey("POST", API + "/packs/batch"));
        assertEquals("post api.texturepacks.gg/presence", HttpPipeline.gateKey("POST", API + "/presence"));
        assertEquals("get api.texturepacks.gg/img", HttpPipeline.gateKey("GET", API + "/img/320/published/1/a.jpg"));
        assertEquals("get images.example.com/a", HttpPipeline.gateKey("GET", "https://images.example.com/a/b.png"));
    }

    @Test
    void quotaAnswersDoNotPauseBrowsing() throws Exception {
        FakeHttp fake = new FakeHttp(r -> r.url.endsWith("/install")
                ? FakeHttp.withHeader(FakeHttp.json(429, "{\"error\":\"daily-packs\",\"limit\":50,\"retryAfterSeconds\":30000}"), "Retry-After", "30000")
                : FakeHttp.json(200, "{}"));
        HttpPipeline http = pipeline(fake, null);
        HttpRequest install = HttpRequest.post(API + "/packs/abc/install", "{}".getBytes("UTF-8"), "application/json").expectJson(true).build();
        assertEquals(429, http.execute(install).status);
        assertEquals(429, http.execute(install).status, "a quota answer is not a gate: the next call still reaches the server");
        assertEquals(200, http.execute(apiGet("/packs?q=a")).status, "browsing keeps working at the cap");
        assertEquals(200, http.execute(apiGet("/packs/abc")).status);
        assertEquals(4, fake.calls.get());
    }

    @Test
    void aRateLimitedInstallDoesNotPauseTheList() throws Exception {
        FakeHttp fake = new FakeHttp(r -> r.url.endsWith("/prepare")
                ? FakeHttp.withHeader(FakeHttp.json(429, "{\"error\":\"rate-limited\",\"retryAfterSeconds\":60}"), "Retry-After", "60")
                : FakeHttp.json(200, "{}"));
        HttpPipeline http = pipeline(fake, null);
        HttpRequest prepare = HttpRequest.post(API + "/packs/abc/prepare", "{}".getBytes("UTF-8"), "application/json").expectJson(true).build();
        assertEquals(429, http.execute(prepare).status);
        assertThrows(ApiException.class, () -> http.execute(prepare), "the same route is paused");
        assertEquals(200, http.execute(apiGet("/packs?q=a")).status, "the list is another route");
        HttpRequest otherPrepare = HttpRequest.post(API + "/packs/xyz/prepare", "{}".getBytes("UTF-8"), "application/json").expectJson(true).build();
        assertThrows(ApiException.class, () -> http.execute(otherPrepare), "same route template, other pack");
    }

    @Test
    void aCallerSharingAStalledRequestGivesUp() throws Exception {
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch entered = new CountDownLatch(1);
        FakeHttp fake = new FakeHttp(r -> {
            entered.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return FakeHttp.json(200, "{}");
        });
        final HttpPipeline http = pipeline(fake, null);
        final HttpRequest slow = HttpRequest.get(API + "/home?fmt=1").timeouts(100, 200).expectJson(true).build();
        Thread owner = new Thread(() -> {
            try {
                http.execute(slow);
            } catch (Exception ignored) {
                // the owner finishes when released
            }
        });
        owner.start();
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        long start = System.nanoTime();
        ApiException e = assertThrows(ApiException.class, () -> http.execute(slow));
        long waited = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertTrue(e.isOffline());
        assertTrue(waited < 9_000, "bounded by the request's timeouts plus slack, waited " + waited + " ms");
        release.countDown();
        owner.join(5_000);
    }
}
