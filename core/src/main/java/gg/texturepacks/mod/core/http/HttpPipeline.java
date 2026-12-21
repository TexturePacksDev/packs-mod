package gg.texturepacks.mod.core.http;

import com.google.gson.JsonObject;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.tasks.Clock;
import gg.texturepacks.mod.core.util.Io;
import gg.texturepacks.mod.core.util.Json;
import gg.texturepacks.mod.core.util.Log;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.zip.GZIPInputStream;

/**
 * The one HTTP policy layer every request goes through:
 * <ul>
 *   <li>User-Agent on every request, {@code Accept-Encoding: gzip} and gzip decoding for buffered
 *       answers;</li>
 *   <li>identity headers ({@code Authorization}, {@code X-Packs-Install}) only to identity hosts
 *       (api.texturepacks.gg), removed on every hop to any other host, redirects followed here;</li>
 *   <li>ETag revalidation with {@code If-None-Match} for public JSON, offline fallback to the
 *       stored body;</li>
 *   <li>single-flight: identical GETs in flight at the same time share one network call, and a
 *       caller waiting on a shared call never waits longer than that call's own timeouts;</li>
 *   <li>429 handling: one route (method plus route template, see {@link #gateKey}) is paused for
 *       {@code Retry-After} and further calls to it fail fast without touching the network. Quota
 *       answers (daily caps) are not rate limits and pause nothing, so a player at the cap can keep
 *       browsing;</li>
 *   <li>Cloudflare challenge and block pages become {@link ApiException#CLOUDFLARE}.</li>
 * </ul>
 */
public final class HttpPipeline {
    public static final String HEADER_INSTALL = "X-Packs-Install";
    /** Response header set on answers served from the local ETag store: "revalidated" or "offline". */
    public static final String HEADER_CACHE = "x-packs-cache";
    public static final String CACHE_OFFLINE = "offline";
    private static final String[] IDENTITY_HEADERS = {"Authorization", HEADER_INSTALL, "Cookie"};
    private static final int MAX_REDIRECTS = 5;
    private static final long MAX_GATE_MILLIS = 60L * 60 * 1000;
    /** 429 error codes that are daily quotas, not rate limits: they never pause a route. */
    private static final Set<String> QUOTA_ERRORS = new HashSet<String>(Arrays.asList(
            "daily-packs", "daily-recolors", "custom-colors"));
    /** Path segments kept verbatim in a route template; every other segment becomes {@code *}. */
    private static final Set<String> ROUTE_WORDS = new HashSet<String>(Arrays.asList(
            "config", "home", "packs", "filters", "batch", "identify", "prepare", "install", "recolor-preview",
            "auth", "challenge", "verify", "link", "logout", "me", "presence", "history", "likes", "minecraft", "img"));
    /** Extra time a caller sharing an identical GET waits beyond the request's own timeouts. */
    private static final long AWAIT_SLACK_MS = 5_000L;

    private final Http transport;
    private final String userAgent;
    private final Set<String> identityHosts;
    private final EtagStore etags;
    private final Clock clock;
    private final ConcurrentHashMap<String, CompletableFuture<HttpResponse>> inFlight =
            new ConcurrentHashMap<String, CompletableFuture<HttpResponse>>();
    private final ConcurrentHashMap<String, Long> blockedUntil = new ConcurrentHashMap<String, Long>();

    public HttpPipeline(Http transport, String userAgent, Set<String> identityHosts, EtagStore etags, Clock clock) {
        this.transport = transport;
        this.userAgent = userAgent;
        Set<String> hosts = new HashSet<String>();
        for (String h : identityHosts) hosts.add(h.toLowerCase(Locale.ROOT));
        this.identityHosts = Collections.unmodifiableSet(hosts);
        this.etags = etags == null ? EtagStore.NONE : etags;
        this.clock = clock;
    }

    public Http transport() {
        return transport;
    }

    public String userAgent() {
        return userAgent;
    }

    public boolean isIdentityHost(String host) {
        return identityHosts.contains(host);
    }

    /**
     * Executes a request with the policies above. Error statuses come back as responses (except
     * Cloudflare pages and fast-failed 429 gates, which throw). Transport failures throw
     * {@link ApiException} with code {@link ApiException#OFFLINE}.
     */
    public HttpResponse execute(final HttpRequest request) throws IOException {
        checkGate(request.method, request.url);
        if (!"GET".equals(request.method) || request.stream) {
            return run(request);
        }
        String inm = request.header("If-None-Match");
        String key = request.url + "|" + (request.header("Authorization") != null ? "auth" : "anon")
                + "|" + (inm != null ? inm : "");
        CompletableFuture<HttpResponse> mine = new CompletableFuture<HttpResponse>();
        CompletableFuture<HttpResponse> existing = inFlight.putIfAbsent(key, mine);
        if (existing != null) {
            return await(existing, request.connectTimeoutMs + (long) request.readTimeoutMs + AWAIT_SLACK_MS);
        }
        try {
            HttpResponse response = run(request);
            mine.complete(response);
            return response;
        } catch (IOException e) {
            mine.completeExceptionally(e);
            throw e;
        } catch (RuntimeException e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            inFlight.remove(key, mine);
        }
    }

    /** Waits for the identical request already in flight, never longer than its own timeouts allow. */
    private static HttpResponse await(CompletableFuture<HttpResponse> future, long timeoutMs) throws IOException {
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw ApiException.offline(new SocketTimeoutException("shared request timed out"));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("interrupted");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException) throw (IOException) cause;
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            throw new IOException(cause);
        }
    }

    /** Number of distinct GETs currently in flight (for tests and diagnostics). */
    public int inFlightCount() {
        return inFlight.size();
    }

    private HttpResponse run(HttpRequest original) throws IOException {
        EtagStore.Entry cached = null;
        HttpRequest.Builder builder = original.toBuilder().header("User-Agent", userAgent);
        if (!original.stream && original.header("Accept-Encoding") == null) {
            builder.header("Accept-Encoding", "gzip");
        }
        if (original.etag && "GET".equals(original.method)) {
            cached = etags.get(original.url);
            if (cached != null && cached.etag != null) builder.header("If-None-Match", cached.etag);
        }
        HttpRequest request = enforceIdentity(builder.build());

        HttpResponse response;
        try {
            response = followRedirects(request);
        } catch (ApiException e) {
            throw e;
        } catch (IOException e) {
            if (cached != null) {
                Log.debug("offline, serving cached " + original.url);
                return cachedResponse(cached, original.url, CACHE_OFFLINE);
            }
            throw ApiException.offline(e);
        }

        if (response.status == 304 && cached != null) {
            etags.touch(original.url);
            return cachedResponse(cached, original.url, "revalidated");
        }
        detectCloudflare(original, response);
        if (response.body != null && "gzip".equalsIgnoreCase(trim(response.header("content-encoding")))) {
            response = gunzip(response, original.maxBytes);
        }
        if (response.status == 429 && !isQuotaAnswer(response)) {
            int seconds = retryAfterSeconds(response.header("retry-after"), clock.now());
            if (seconds <= 0 && response.body != null && response.body.length > 0) {
                Integer bodyRetry = Json.integer(Json.parseObjectOrNull(new String(response.body, Json.UTF8)), "retryAfterSeconds");
                if (bodyRetry != null && bodyRetry > 0) seconds = bodyRetry;
            }
            pause(original.method, original.url, seconds <= 0 ? 30 : seconds);
        }
        if (original.etag && response.status == 200 && response.body != null) {
            String etag = response.header("etag");
            if (etag != null) etags.put(original.url, etag, response.body, response.header("content-type"));
        }
        return response;
    }

    private HttpResponse followRedirects(HttpRequest request) throws IOException {
        HttpRequest current = request;
        for (int hop = 0; ; hop++) {
            HttpResponse response = transport.send(current);
            if (!response.isRedirect()) return response;
            String location = response.header("location");
            response.close();
            if (location == null || hop >= MAX_REDIRECTS) {
                throw new ApiException(response.status, ApiException.BAD_RESPONSE, "Too many redirects", 0, null, null);
            }
            String next;
            try {
                next = URI.create(current.url).resolve(location.trim()).toString();
            } catch (IllegalArgumentException e) {
                throw ApiException.badResponse(response.status, e);
            }
            HttpRequest.Builder b = current.toBuilder().url(next).removeHeader("If-None-Match");
            if (response.status == 303 || ((response.status == 301 || response.status == 302) && !"GET".equals(current.method))) {
                b.method("GET").body(null, null).removeHeader("Content-Type");
            }
            current = enforceIdentity(b.build());
        }
    }

    /** Removes identity headers unless the request goes to an identity host over https (or a local test host). */
    HttpRequest enforceIdentity(HttpRequest request) {
        if (isIdentityHost(request.host()) && isTrustedScheme(request.url)) return request;
        boolean strip = false;
        for (String h : IDENTITY_HEADERS) {
            if (request.header(h) != null) strip = true;
        }
        if (!strip) return request;
        HttpRequest.Builder b = request.toBuilder();
        for (String h : IDENTITY_HEADERS) b.removeHeader(h);
        return b.build();
    }

    private static boolean isTrustedScheme(String url) {
        String lower = url.toLowerCase(Locale.ROOT);
        if (lower.startsWith("https://")) return true;
        return isLocalHttpPrefix(lower, "http://localhost") || isLocalHttpPrefix(lower, "http://127.0.0.1");
    }

    private static boolean isLocalHttpPrefix(String lowerUrl, String prefix) {
        if (!lowerUrl.startsWith(prefix)) return false;
        if (lowerUrl.length() == prefix.length()) return true;
        char next = lowerUrl.charAt(prefix.length());
        return next == ':' || next == '/';
    }

    /**
     * A Cloudflare challenge or block page: the {@code cf-mitigated} header, or an HTML answer to a
     * JSON call with status 403, 429 or 503 that carries Cloudflare's markers. A plain HTML error
     * page from an outage (502, 504 ...) is not a challenge: it stays an HTTP error so the UI offers
     * Retry instead of "Open in browser".
     */
    private void detectCloudflare(HttpRequest request, HttpResponse response) throws ApiException {
        if (response.header("cf-mitigated") != null) {
            response.close();
            throw ApiException.cloudflare(response.status);
        }
        if (!request.expectJson || response.status == 304 || !response.contentType().contains("text/html")) return;
        boolean challengeStatus = response.status == 403 || response.status == 429 || response.status == 503;
        if (challengeStatus && hasChallengeMarkers(response)) {
            response.close();
            throw ApiException.cloudflare(response.status);
        }
    }

    private static boolean hasChallengeMarkers(HttpResponse response) {
        String server = response.header("server");
        boolean cloudflare = response.header("cf-ray") != null
                || (server != null && server.toLowerCase(Locale.ROOT).contains("cloudflare"));
        if (!cloudflare) return false;
        if (response.body == null) return true;
        byte[] body = response.body;
        if ("gzip".equalsIgnoreCase(trim(response.header("content-encoding")))) {
            try {
                body = Io.readAll(new GZIPInputStream(new ByteArrayInputStream(body)), 256 * 1024);
            } catch (IOException e) {
                return true;
            }
        }
        String head = new String(body, 0, Math.min(body.length, 16 * 1024), Json.UTF8).toLowerCase(Locale.ROOT);
        return head.contains("challenge") || head.contains("cf-chl") || head.contains("just a moment")
                || head.contains("attention required") || head.contains("cf-error");
    }

    /** True for a 429 whose error code is a daily quota: the route keeps working for other calls. */
    private static boolean isQuotaAnswer(HttpResponse response) {
        if (response.body == null || response.body.length == 0) return false;
        JsonObject object = Json.parseObjectOrNull(new String(response.body, Json.UTF8));
        String code = Json.string(object, "error");
        return code != null && QUOTA_ERRORS.contains(code);
    }

    private void checkGate(String method, String url) throws ApiException {
        String key = gateKey(method, url);
        Long until = blockedUntil.get(key);
        if (until == null) return;
        long left = until - clock.now();
        if (left > 0) throw ApiException.rateLimited((int) ((left + 999) / 1000));
        blockedUntil.remove(key, until);
    }

    /** Pauses one route (method plus route template of {@code url}) for the given seconds. */
    public void pause(String method, String url, int seconds) {
        long millis = Math.min(MAX_GATE_MILLIS, Math.max(1, seconds) * 1000L);
        blockedUntil.put(gateKey(method, url), clock.now() + millis);
    }

    /**
     * Method, host and route template: the path after {@code /mod/v1} with every segment that is
     * not a fixed route word replaced by {@code *}, query dropped. So {@code GET /packs?q=a} and
     * {@code GET /packs?q=b} share a key, while {@code GET /packs/<slug>} and
     * {@code POST /packs/<slug>/install} each have their own. Image paths collapse to {@code img};
     * other hosts keep only their first path segment.
     */
    static String gateKey(String method, String url) {
        try {
            URI uri = URI.create(url);
            String path = uri.getPath() == null ? "" : uri.getPath();
            String[] parts = path.split("/");
            StringBuilder key = new StringBuilder();
            key.append(method == null ? "GET" : method).append(' ').append(String.valueOf(uri.getHost()));
            boolean api = parts.length > 2 && "mod".equals(parts[1]) && parts[2].startsWith("v");
            int start = api ? 3 : 1;
            for (int i = start; i < parts.length; i++) {
                String part = parts[i].toLowerCase(Locale.ROOT);
                if (part.isEmpty()) continue;
                if (!api) {
                    key.append('/').append(part);
                    break;
                }
                key.append('/').append(ROUTE_WORDS.contains(part) ? part : "*");
                if ("img".equals(part)) break;
            }
            return key.toString().toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return url;
        }
    }

    private static HttpResponse cachedResponse(EtagStore.Entry entry, String url, String why) {
        Map<String, String> headers = new LinkedHashMap<String, String>();
        if (entry.contentType != null) headers.put("content-type", entry.contentType);
        if (entry.etag != null) headers.put("etag", entry.etag);
        headers.put(HEADER_CACHE, why);
        return new HttpResponse(200, headers, entry.body, null, url, true);
    }

    private static HttpResponse gunzip(HttpResponse response, long maxBytes) throws IOException {
        GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(response.body));
        try {
            byte[] plain = Io.readAll(in, maxBytes);
            Map<String, String> headers = new LinkedHashMap<String, String>(response.headers);
            headers.remove("content-encoding");
            headers.remove("content-length");
            return new HttpResponse(response.status, headers, plain, null, response.url, response.fromCache);
        } finally {
            in.close();
        }
    }

    /** Parses Retry-After as seconds or an HTTP date. Returns 0 when absent or unparsable. */
    public static int retryAfterSeconds(String value) {
        return retryAfterSeconds(value, System.currentTimeMillis());
    }

    /** Parses Retry-After as seconds or an HTTP date relative to {@code nowMs}. Returns 0 when absent or unparsable. */
    public static int retryAfterSeconds(String value, long nowMs) {
        if (value == null) return 0;
        String v = value.trim();
        try {
            return (int) Math.max(0, Math.min(86_400d, Math.ceil(Double.parseDouble(v))));
        } catch (NumberFormatException ignored) {
            // fall through to the date form
        }
        SimpleDateFormat format = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("GMT"));
        try {
            long millis = format.parse(v).getTime() - nowMs;
            // Clamp: a date far in the future must not overflow into "retry now".
            return (int) Math.max(0, Math.min(86_400L, (millis + 999) / 1000));
        } catch (ParseException e) {
            return 0;
        }
    }

    private static String trim(String s) {
        return s == null ? null : s.trim();
    }
}
