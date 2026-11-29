package gg.texturepacks.mod.core.api;

import com.google.gson.JsonParseException;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.InstallDtos;
import gg.texturepacks.mod.core.api.dto.ModConfig;
import gg.texturepacks.mod.core.api.dto.Normalizable;
import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.core.http.EtagStore;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.http.HttpRequest;
import gg.texturepacks.mod.core.http.HttpResponse;
import gg.texturepacks.mod.core.util.Json;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Every {@code /mod/v1} call of docs/API.md. Methods block: call them on a worker thread
 * ({@code PacksExecutors.api}). Failures throw {@link ApiException}.
 */
public final class ApiClient {
    public static final String DEFAULT_BASE = "https://api.texturepacks.gg";
    private static final String JSON = "application/json; charset=utf-8";
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9._~-]{1,512}");

    /** Supplies the mod token and learns when the server rejected it. */
    public interface TokenProvider {
        /** The current token, or null when signed out. */
        String token();

        /** The server answered 401 to a call made with {@code token}. */
        void onUnauthorized(String token);
    }

    /** A stored (possibly stale) body read from the ETag cache without network. */
    public static final class Stored<T> {
        public final T value;
        public final long storedAt;
        public final String etag;

        Stored(T value, long storedAt, String etag) {
            this.value = value;
            this.storedAt = storedAt;
            this.etag = etag;
        }
    }

    /** A parsed body plus whether it came from the local cache (304 or offline). */
    public static final class Fetched<T> {
        public final T value;
        public final boolean fromCache;
        public final String etag;
        /** True when the network failed and the stored body was served instead (not a confirmation). */
        public final boolean offline;

        Fetched(T value, boolean fromCache, String etag, boolean offline) {
            this.value = value;
            this.fromCache = fromCache;
            this.etag = etag;
            this.offline = offline;
        }
    }

    private final String base;
    private final HttpPipeline http;
    private final EtagStore etags;
    private final String installId;
    private volatile TokenProvider tokens;

    public ApiClient(String base, HttpPipeline http, EtagStore etags, String installId) {
        this.base = trimSlash(base == null ? DEFAULT_BASE : base);
        this.http = http;
        this.etags = etags == null ? EtagStore.NONE : etags;
        this.installId = installId;
    }

    public void setTokenProvider(TokenProvider provider) {
        this.tokens = provider;
    }

    public String base() {
        return base;
    }

    public HttpPipeline http() {
        return http;
    }

    /** Absolute URL of a /mod/v1 path ({@code "/home?fmt=75"}). */
    public String url(String path) {
        return base + "/mod/v1" + path;
    }

    // ---------------------------------------------------------------- catalog (public)

    public ModConfig config() throws ApiException {
        return get(configPath(), ModConfig.class).normalized();
    }

    public static String configPath() {
        return "/config";
    }

    public Catalog.Home home(int fmt) throws ApiException {
        return get(homePath(fmt), Catalog.Home.class);
    }

    public static String homePath(int fmt) {
        return "/home?fmt=" + fmt;
    }

    public Catalog.Page packs(PackQuery query) throws ApiException {
        return get(packsPath(query), Catalog.Page.class);
    }

    public static String packsPath(PackQuery query) {
        return "/packs" + query.toQueryString();
    }

    public Catalog.Filters filters() throws ApiException {
        return get(filtersPath(), Catalog.Filters.class);
    }

    public static String filtersPath() {
        return "/filters";
    }

    public Catalog.Detail pack(String slug, int fmt) throws ApiException {
        return get(packPath(slug, fmt), Catalog.Detail.class);
    }

    public static String packPath(String slug, int fmt) {
        return "/packs/" + slug(slug) + "?fmt=" + fmt;
    }

    public Catalog.Cards batch(List<String> slugs) throws ApiException {
        return batch(slugs, true);
    }

    /**
     * @param identity false sends no install id (and never a token): cards of packs other players
     *                 share are a public read the server must not tie to this install
     */
    public Catalog.Cards batch(List<String> slugs, boolean identity) throws ApiException {
        Map<String, Object> body = new HashMap<String, Object>();
        body.put("slugs", slugs.size() > 100 ? slugs.subList(0, 100) : slugs);
        HttpRequest.Builder request = baseRequest("POST", "/packs/batch", identity).body(Json.toBytes(body), JSON);
        return execute(request, Catalog.Cards.class, false);
    }

    public Catalog.Identify identify(List<String> sha256) throws ApiException {
        Map<String, Object> body = new HashMap<String, Object>();
        body.put("sha256", sha256.size() > 100 ? sha256.subList(0, 100) : sha256);
        return send("POST", "/packs/identify", body, Catalog.Identify.class, false);
    }

    /** URL of the server-side recolor preview strip (8 tiles). */
    public String recolorPreviewUrl(String slug, String color, int size) {
        return url("/packs/" + slug(slug) + "/recolor-preview?color=" + PackQuery.encode(color) + "&size=" + size);
    }

    // ---------------------------------------------------------------- install

    /** Starts server-side preparation for this format. Never costs the daily cap. Token optional. */
    public InstallDtos.Prepare prepare(String slug, int fmt, String color) throws ApiException {
        return send("POST", "/packs/" + slug(slug) + "/prepare", new InstallDtos.Request(fmt, color, null),
                InstallDtos.Prepare.class, true);
    }

    /** Asks for a download link, long-polling up to {@code waitSeconds} while the file is prepared. */
    public InstallDtos.Install install(String slug, int fmt, String color, int waitSeconds) throws ApiException {
        int wait = Math.max(0, Math.min(25, waitSeconds));
        HttpRequest.Builder request = jsonRequest("POST", "/packs/" + slug(slug) + "/install",
                new InstallDtos.Request(fmt, color, wait)).timeouts(10_000, (wait + 15) * 1000);
        return execute(request, InstallDtos.Install.class, true);
    }

    // ---------------------------------------------------------------- auth

    public AuthDtos.Challenge authChallenge(AuthDtos.ChallengeRequest body) throws ApiException {
        return send("POST", "/auth/challenge", body, AuthDtos.Challenge.class, false);
    }

    public AuthDtos.Result authVerify(String challengeId) throws ApiException {
        return send("POST", "/auth/verify", new AuthDtos.VerifyRequest(challengeId), AuthDtos.Result.class, false);
    }

    /** Long poll of the browser link step; returns early when the state changes. */
    public AuthDtos.Result authLinkPoll(String pollToken, int waitSeconds) throws ApiException {
        if (!TOKEN.matcher(pollToken).matches()) throw new IllegalArgumentException("bad poll token");
        int wait = Math.max(0, Math.min(25, waitSeconds));
        HttpRequest.Builder request = baseRequest("GET", "/auth/link/" + pollToken + "?wait=" + wait)
                .timeouts(10_000, (wait + 15) * 1000);
        return execute(request, AuthDtos.Result.class, false);
    }

    /** Revokes the session of {@code token} on the server. */
    public void authLogout(String token) throws ApiException {
        HttpRequest.Builder request = jsonRequest("POST", "/auth/logout", new HashMap<String, Object>());
        if (token != null) request.header("Authorization", "Bearer " + token);
        executeRaw(request.build(), token);
    }

    // ---------------------------------------------------------------- me (token)

    public AuthDtos.Me me() throws ApiException {
        return execute(baseRequest("GET", "/me"), AuthDtos.Me.class, true);
    }

    public AuthDtos.PresenceSettings putPresenceSettings(boolean visible, boolean sharePack) throws ApiException {
        return send("PUT", "/me/presence", new AuthDtos.PresenceSettings(visible, sharePack), AuthDtos.PresenceSettings.class, true);
    }

    public AuthDtos.PackState mePack(String slug) throws ApiException {
        return execute(baseRequest("GET", "/me/packs/" + slug(slug)), AuthDtos.PackState.class, true);
    }

    public void setLiked(String slug, boolean liked) throws ApiException {
        HttpRequest.Builder request = baseRequest(liked ? "PUT" : "DELETE", "/me/likes/" + slug(slug));
        String token = attachToken(request);
        executeRaw(request.build(), token);
    }

    /**
     * {@code GET /mod/v1/me/likes?limit=} with the caller's own ETag (the list differs per account,
     * so it never goes through the shared ETag store). A 304 answers with a null value.
     */
    public Fetched<Catalog.Cards> likes(int limit, String etag) throws ApiException {
        HttpRequest.Builder builder = baseRequest("GET", "/me/likes?limit=" + Math.max(1, Math.min(200, limit)));
        if (etag != null) builder.header("If-None-Match", etag);
        String token = attachToken(builder);
        HttpResponse response;
        try {
            response = http.execute(builder.build());
        } catch (ApiException e) {
            throw e;
        } catch (IOException e) {
            throw ApiException.offline(e);
        }
        if (response.status == 304) return new Fetched<Catalog.Cards>(null, true, etag, false);
        if (!response.ok()) {
            executeRawCheck(response, token);
        }
        return new Fetched<Catalog.Cards>(parse(response, Catalog.Cards.class), false, response.header("etag"), false);
    }

    public Catalog.Cards history(int limit) throws ApiException {
        return execute(baseRequest("GET", "/me/history?limit=" + Math.max(1, Math.min(100, limit))), Catalog.Cards.class, true);
    }

    // ---------------------------------------------------------------- presence

    /** Announces our pack (with a token) and looks up which of {@code uuids} are visible Packs players. */
    public PresenceDtos.Response presence(List<String> uuids, String packSlug) throws ApiException {
        return presence(uuids, packSlug, true);
    }

    /**
     * @param announce false sends no identity at all (no token, no install id): a plain lookup the
     *                 server cannot tie to this player or install, which never refreshes our own
     *                 presence (signed out, or "Show my Packs icon" off)
     */
    public PresenceDtos.Response presence(List<String> uuids, String packSlug, boolean announce) throws ApiException {
        PresenceDtos.Request body = new PresenceDtos.Request(uuids,
                packSlug == null || !announce ? null : new PresenceDtos.PackRef(packSlug));
        HttpRequest.Builder request = baseRequest("POST", "/presence", announce).body(Json.toBytes(body), JSON);
        PresenceDtos.Response response = execute(request, PresenceDtos.Response.class, announce);
        if (response.users == null) response.users = Collections.emptyMap();
        return response;
    }

    // ---------------------------------------------------------------- generic

    /** GET with ETag revalidation; parses the body. */
    public <T> T get(String path, Class<T> type) throws ApiException {
        return fetch(path, type).value;
    }

    /** GET with ETag revalidation, telling whether the body came from the local cache. */
    public <T> Fetched<T> fetch(String path, Class<T> type) throws ApiException {
        HttpRequest request = baseRequest("GET", path).etag(true).build();
        HttpResponse response = executeRaw(request, null);
        boolean offline = response.fromCache && HttpPipeline.CACHE_OFFLINE.equals(response.header(HttpPipeline.HEADER_CACHE));
        return new Fetched<T>(parse(response, type), response.fromCache, response.header("etag"), offline);
    }

    /** Reads the last stored body of a public GET path from disk, without network. */
    public <T> Stored<T> stored(String path, Class<T> type) {
        EtagStore.Entry entry = etags.get(url(path));
        if (entry == null) return null;
        try {
            return new Stored<T>(normalize(Json.parse(entry.body, type)), entry.storedAt, entry.etag);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private <T> T send(String method, String path, Object body, Class<T> type, boolean auth) throws ApiException {
        return execute(jsonRequest(method, path, body), type, auth);
    }

    private <T> T execute(HttpRequest.Builder builder, Class<T> type, boolean auth) throws ApiException {
        String token = auth ? attachToken(builder) : null;
        HttpResponse response = executeRaw(builder.build(), token);
        return parse(response, type);
    }

    private String attachToken(HttpRequest.Builder builder) {
        TokenProvider provider = tokens;
        String token = provider == null ? null : provider.token();
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return token;
    }

    private HttpResponse executeRaw(HttpRequest request, String token) throws ApiException {
        HttpResponse response;
        try {
            response = http.execute(request);
        } catch (ApiException e) {
            throw e;
        } catch (IOException e) {
            throw ApiException.offline(e);
        }
        if (response.ok()) return response;
        executeRawCheck(response, token);
        return response;
    }

    /** Throws the ApiException of a failed response (and reports a refused token). */
    private void executeRawCheck(HttpResponse response, String token) throws ApiException {
        int retryAfter = HttpPipeline.retryAfterSeconds(response.header("retry-after"));
        ApiException error = ApiException.fromResponse(response.status, response.body, retryAfter);
        if (error.isUnauthorized() && token != null) {
            TokenProvider provider = tokens;
            if (provider != null) provider.onUnauthorized(token);
        }
        throw error;
    }

    private static <T> T parse(HttpResponse response, Class<T> type) throws ApiException {
        if (type == null || type == Void.class) return null;
        if (response.body == null || response.body.length == 0) {
            throw ApiException.badResponse(response.status, null);
        }
        try {
            return normalize(Json.parse(response.body, type));
        } catch (JsonParseException e) {
            throw ApiException.badResponse(response.status, e);
        } catch (RuntimeException e) {
            throw ApiException.badResponse(response.status, e);
        }
    }

    private static <T> T normalize(T value) {
        if (value == null) throw new JsonParseException("empty body");
        if (value instanceof Normalizable) ((Normalizable) value).normalize();
        return value;
    }

    private HttpRequest.Builder baseRequest(String method, String path) {
        return baseRequest(method, path, true);
    }

    /** @param identity false leaves out the install id (anonymous presence lookups, shared pack cards) */
    private HttpRequest.Builder baseRequest(String method, String path, boolean identity) {
        HttpRequest.Builder b = HttpRequest.method(method, url(path)).expectJson(true)
                .header("Accept", "application/json");
        if (identity && installId != null) b.header(HttpPipeline.HEADER_INSTALL, installId);
        return b;
    }

    private HttpRequest.Builder jsonRequest(String method, String path, Object body) {
        return baseRequest(method, path).body(Json.toBytes(body), JSON);
    }

    /**
     * The slug for a path. Cards with a bad slug never get this far ({@code Catalog.cards} drops
     * them), so this only throws on a programming error, and callers on the render thread check
     * {@link gg.texturepacks.mod.core.api.dto.ModCard#isValidSlug} first.
     */
    static String slug(String slug) {
        if (!gg.texturepacks.mod.core.api.dto.ModCard.isValidSlug(slug)) throw new IllegalArgumentException("bad slug");
        return slug;
    }

    private static String trimSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }
}
