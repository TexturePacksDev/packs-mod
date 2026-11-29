package gg.texturepacks.mod.core.fixtures;

import com.google.gson.reflect.TypeToken;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.http.Http;
import gg.texturepacks.mod.core.http.HttpRequest;
import gg.texturepacks.mod.core.http.HttpResponse;
import gg.texturepacks.mod.core.util.Hashing;
import gg.texturepacks.mod.core.util.Io;
import gg.texturepacks.mod.core.util.Json;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Serves {@code /mod/v1} from recorded files, for UI work and screenshot tests without a backend
 * ({@code -Dpacks.api=fixtures:<dir>}). Layout of {@code dir} (see fixtures/README.md):
 * {@code config.json, home.json, filters.json, cards.json, packs/<slug>.json, img/<w>/<key>.<ext>},
 * optional {@code me.json} and {@code presence.json}. The pack list is filtered, sorted and paged
 * here like the real server would. Everything else answers like a signed-out server would.
 * Nothing in fixture mode touches the network.
 */
public final class FixtureHttp implements Http {
    private static final Pattern IMG = Pattern.compile("img/(\\d+)/([A-Za-z0-9/_-]+)\\.(jpg|png)");
    private static final Pattern SLUG = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");
    private static final int[] WIDTHS = {64, 128, 240, 320, 480, 640, 960, 1280};

    private final File dir;
    private final String apiHost;
    private final long latencyMs;
    private volatile List<ModCard> cards;

    public FixtureHttp(File dir, String apiHost, long latencyMs) {
        this.dir = dir;
        this.apiHost = apiHost.toLowerCase(Locale.ROOT);
        this.latencyMs = Math.max(0, latencyMs);
    }

    public File dir() {
        return dir;
    }

    @Override
    public HttpResponse send(HttpRequest request) throws IOException {
        if (latencyMs > 0) {
            try {
                Thread.sleep(latencyMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted");
            }
        }
        URI uri = URI.create(request.url);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getRawPath() == null ? "" : uri.getRawPath();
        // Every API call is logged, also those the offline switch below drops (tests: a Retry tried again).
        if (path.startsWith("/mod/v1/") && !path.startsWith("/mod/v1/img/") && !path.startsWith("/mod/v1/_files/")) {
            logRequest(request.method + " " + path.substring("/mod/v1/".length()) + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery()));
        }
        // -Dpacks.fixtures.offline=true: every request fails like a dropped connection (offline mode tests).
        if (Boolean.getBoolean("packs.fixtures.offline")) throw new IOException("fixture server offline");
        if (!host.equals(apiHost) || !path.startsWith("/mod/v1/")) {
            return error(404, "not-found", "Not in fixtures", request);
        }
        String route = path.substring("/mod/v1/".length());
        Map<String, String> query = query(uri.getRawQuery());
        String auth = request.header("Authorization");
        boolean signedIn = auth != null && auth.startsWith("Bearer fixture-");
        String method = request.method;

        if (route.startsWith("img/") && "GET".equals(method)) {
            if (flakyImages && uri.getRawQuery() != null && uri.getRawQuery().contains("flaky")) {
                flakyImageCalls.incrementAndGet();
                throw new java.net.SocketTimeoutException("fixture image timeout (flaky link)");
            }
            return image(route, request);
        }
        if (route.startsWith("_files/") && "GET".equals(method)) return packFile(route.substring("_files/".length()), request);
        if ("GET".equals(method)) {
            if (route.equals("config")) return file("config.json", "{}", request);
            if (route.equals("home")) return file("home.json", "{\"sections\":[]}", request);
            if (route.equals("filters")) return file(System.getProperty("packs.fixtures.filters", "filters.json"), "{\"resolutions\":[],\"tags\":[],\"sorts\":[\"popular\",\"trending\",\"new\",\"liked\"]}", request);
            if (route.equals("packs")) return json(200, Json.GSON.toJson(list(query)), request);
            if (route.startsWith("packs/") && route.indexOf('/', 6) < 0) {
                String slug = route.substring(6);
                if (!SLUG.matcher(slug).matches()) return error(404, "not-found", "Unknown pack", request);
                File f = new File(new File(dir, "packs"), slug + ".json");
                if (!f.isFile()) return error(404, "not-found", "Unknown pack", request);
                return json(200, detailWithRelated(slug, new String(read(f), Json.UTF8)), request);
            }
            if (route.equals("me")) {
                if (!signedIn) return error(401, "sign-in-required", "Sign in first", request);
                return me(auth, request);
            }
            if (route.startsWith("me/packs/")) {
                if (!signedIn) return error(401, "sign-in-required", "Sign in first", request);
                boolean liked = likesOf(auth).contains(route.substring("me/packs/".length()));
                return json(200, "{\"liked\":" + liked + ",\"downloadedAt\":null}", request);
            }
            if (route.equals("me/likes")) {
                // -Dpacks.fixtures.likesMissing=true: an older backend without the list route.
                if (Boolean.getBoolean("packs.fixtures.likesMissing")) return error(404, "not-found", "Unknown route", request);
                if (!signedIn) return error(401, "sign-in-required", "Sign in first", request);
                return json(200, Json.GSON.toJson(likedCards(auth, query)), request);
            }
            if (route.startsWith("me/history")) {
                if (!signedIn) return error(401, "sign-in-required", "Sign in first", request);
                return json(200, "{\"items\":[]}", request);
            }
            if (route.startsWith("auth/link/")) return linkPoll(request);
            if (route.startsWith("packs/") && route.endsWith("/recolor-preview")) {
                return recolorPreview(route.substring(6, route.length() - "/recolor-preview".length()), query, request);
            }
        }
        if ("PUT".equals(method) || "DELETE".equals(method)) {
            if (!signedIn) return error(401, "sign-in-required", "Sign in first", request);
            if (route.equals("me/presence")) return json(200, request.body == null ? "{}" : new String(request.body, Json.UTF8), request);
            if (route.startsWith("me/likes/")) {
                String slug = route.substring("me/likes/".length());
                if (!SLUG.matcher(slug).matches()) return error(404, "not-found", "Unknown pack", request);
                // -Dpacks.fixtures.likeFails=true: the server refuses likes (revert tests).
                if (Boolean.getBoolean("packs.fixtures.likeFails")) return error(503, "unavailable", "Try again later", request);
                List<String> liked = likesOf(auth);
                synchronized (liked) {
                    liked.remove(slug);
                    if ("PUT".equals(method)) liked.add(0, slug);
                }
                likeCalls.add(method + " " + slug);
                return HttpResponse.buffered(204, null, new byte[0], request.url);
            }
        }
        if ("POST".equals(method)) {
            if (route.equals("packs/batch")) return json(200, Json.GSON.toJson(batch(request)), request);
            if (route.equals("packs/identify")) return json(200, Json.GSON.toJson(identify(request)), request);
            if (route.startsWith("packs/") && route.endsWith("/prepare")) return json(200, "{\"state\":\"ready\"}", request);
            if (route.startsWith("packs/") && route.endsWith("/install")) {
                catalogCalls.add("install " + route.substring(6, route.length() - "/install".length()));
                return install(route.substring(6, route.length() - "/install".length()), signedIn ? auth : null, request);
            }
            if (route.equals("presence")) return presence(request);
            if (route.equals("auth/challenge")) return challenge(request);
            if (route.equals("auth/verify")) return verify(request);
            if (route.equals("auth/logout")) return HttpResponse.buffered(204, null, new byte[0], request.url);
        }
        return error(404, "not-found", "Not in fixtures", request);
    }

    // ------------------------------------------------------------------ sign-in (fixture accounts)

    private volatile long linkStartedAt;
    private volatile String playerUuid = "5f1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f00";
    private volatile String playerName = "PacksDev";

    private HttpResponse challenge(HttpRequest request) {
        if (request.body != null) {
            com.google.gson.JsonObject body = Json.parseObjectOrNull(new String(request.body, Json.UTF8));
            String uuid = Json.string(body, "uuid");
            String name = Json.string(body, "name");
            if (uuid != null && uuid.matches("[0-9a-fA-F-]{32,36}")) playerUuid = uuid;
            if (name != null && name.matches("[A-Za-z0-9_]{1,16}")) playerName = name;
        }
        String id = "fixture" + Long.toHexString(System.nanoTime()) + "abcdefgh";
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("challengeId", id);
        out.put("serverId", Hashing.minecraftDigest("texturepacks.gg/mod:" + id));
        out.put("expiresIn", 30);
        return json(200, Json.GSON.toJson(out), request);
    }

    private HttpResponse verify(HttpRequest request) throws IOException {
        String account = FixtureSession.account();
        if ("offline".equals(account) || "refused".equals(account)) {
            return error(401, "not-verified", "Minecraft could not confirm this account", request);
        }
        if ("link".equals(account)) {
            linkStartedAt = System.currentTimeMillis();
            Map<String, Object> link = new LinkedHashMap<String, Object>();
            link.put("code", "KQ7M2XRD");
            link.put("url", "https://texturepacks.gg/link/KQ7M2XRD");
            link.put("expiresAt", iso(System.currentTimeMillis() + 10 * 60_000L));
            link.put("pollToken", "fixture-poll-token");
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            out.put("state", "link-required");
            out.put("link", link);
            return json(200, Json.GSON.toJson(out), request);
        }
        return signedIn(account, request);
    }

    private HttpResponse linkPoll(HttpRequest request) throws IOException {
        // -Dpacks.fixtures.linkDenied=true: the player declined the link on the site (Try again tests).
        if (Boolean.getBoolean("packs.fixtures.linkDenied")) return json(200, "{\"state\":\"denied\"}", request);
        long after = Long.getLong("packs.fixtures.linkAfterMs", 6000L);
        long left = linkStartedAt + after - System.currentTimeMillis();
        if (left > 0) {
            sleep(Math.min(left, 1000L));
            return json(200, "{\"state\":\"pending\"}", request);
        }
        return signedIn("free", request);
    }

    private HttpResponse signedIn(String account, HttpRequest request) throws IOException {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("state", "signed-in");
        out.put("token", "fixture-" + account);
        out.put("expiresAt", iso(System.currentTimeMillis() + 24 * 3600_000L));
        out.put("me", Json.parseObjectOrNull(meText(account)));
        return json(200, Json.GSON.toJson(out), request);
    }

    private HttpResponse me(String auth, HttpRequest request) throws IOException {
        String account = auth.substring("Bearer fixture-".length());
        return json(200, meText(account), request);
    }

    /** {@code me-<account>.json}, falling back to {@code me.json}. */
    private String meText(String account) throws IOException {
        File f = new File(dir, "me-" + account + ".json");
        if (!f.isFile()) f = new File(dir, "me.json");
        String text = f.isFile() ? new String(read(f), Json.UTF8) : "{}";
        // Limits reset at the next UTC midnight, like the server's.
        long day = 24 * 3600_000L;
        return text.replace("\"$RESETS_AT\"", "\"" + iso((System.currentTimeMillis() / day + 1) * day) + "\"")
                .replace("\"$UUID\"", "\"" + playerUuid + "\"")
                .replace("\"$NAME\"", "\"" + playerName + "\"");
    }

    // ------------------------------------------------------------------ presence and recolor previews

    /** Slugs served as {@code exclusive: true} in batch answers (tests: listed but never handed out). */
    public final java.util.Set<String> exclusiveSlugs = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String, Boolean>());
    /** Every batch and install call answered (tests count them), as "batch a,b" or "install slug". */
    public final List<String> catalogCalls = new java.util.concurrent.CopyOnWriteArrayList<String>();
    private final java.util.concurrent.atomic.AtomicLong requestSeq = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.ConcurrentLinkedDeque<Object[]> requests = new java.util.concurrent.ConcurrentLinkedDeque<Object[]>();

    private void logRequest(String line) {
        requests.addLast(new Object[]{requestSeq.incrementAndGet(), line});
        while (requests.size() > 2000) requests.pollFirst();
    }

    /** The number of API calls answered so far (images and pack files not counted; tests). */
    public long requestSeq() {
        return requestSeq.get();
    }

    /** The API calls answered after {@code seq}, oldest first, as "METHOD route[?query]" (tests). */
    public List<String> requestsAfter(long seq) {
        List<String> out = new ArrayList<String>();
        for (Object[] r : requests) {
            if ((Long) r[0] > seq) out.add((String) r[1]);
        }
        return out;
    }

    /** "PUT slug" / "DELETE slug" per like call (tests). */
    public final List<String> likeCalls = new java.util.concurrent.CopyOnWriteArrayList<String>();
    /** Liked slugs per fixture account, newest first (like the backend's list). */
    private final Map<String, List<String>> likes = new java.util.concurrent.ConcurrentHashMap<String, List<String>>();

    /** The liked slugs of the account behind {@code auth} ("Bearer fixture-<account>"). */
    public List<String> likesOf(String auth) {
        String account = auth == null ? "" : auth.substring(Math.min(auth.length(), "Bearer fixture-".length()));
        List<String> list = likes.get(account);
        if (list == null) {
            likes.putIfAbsent(account, java.util.Collections.synchronizedList(new ArrayList<String>()));
            list = likes.get(account);
        }
        return list;
    }

    /** Server side likes of a fixture account by name ("member"), for tests. */
    public List<String> likesOfAccount(String account) {
        return likesOf("Bearer fixture-" + account);
    }

    private Catalog.Cards likedCards(String auth, Map<String, String> query) {
        int limit = 200;
        try {
            if (query.get("limit") != null) limit = Math.max(1, Math.min(200, Integer.parseInt(query.get("limit"))));
        } catch (NumberFormatException ignored) {
        }
        Map<String, ModCard> bySlug = new HashMap<String, ModCard>();
        for (ModCard c : cards()) bySlug.put(c.slug, c);
        Catalog.Cards out = new Catalog.Cards();
        List<String> liked = likesOf(auth);
        synchronized (liked) {
            for (String slug : liked) {
                if (out.items.size() >= limit) break;
                ModCard c = bySlug.get(slug);
                if (c != null) out.items.add(c);
            }
        }
        return out;
    }

    /** Extra Packs players for presence answers (tests), lower-case uuid to the user's JSON. */
    public final Map<String, String> extraPresence = new java.util.concurrent.ConcurrentHashMap<String, String>();

    /** Every presence call the fixture server answered, newest last (tests read what was sent). */
    public final List<String> presenceCalls = new java.util.concurrent.CopyOnWriteArrayList<String>();

    /**
     * Live presence entries written by tokened calls, by Minecraft uuid (lower case). Like the
     * backend (mod-presence.service.ts), every call with a token rewrites the caller's entry, and
     * the entry names a pack only when that call's body carried one.
     */
    private final Map<String, com.google.gson.JsonObject> livePresence = new java.util.concurrent.ConcurrentHashMap<String, com.google.gson.JsonObject>();

    /**
     * {@code presence.json} holds every fixture Packs player; like the server, the answer only
     * names the players the request asked about. A call with a fixture token first rewrites the
     * signed-in account's own entry (the last challenged uuid), as the backend does.
     */
    private HttpResponse presence(HttpRequest request) throws IOException {
        String sent = request.body == null ? "{}" : new String(request.body, Json.UTF8);
        String auth = request.header("Authorization");
        presenceCalls.add((auth != null ? "token " : "anonymous ") + (request.header("X-Packs-Install") != null ? "install " : "") + sent);
        com.google.gson.JsonObject body = Json.parseObjectOrNull(sent);
        java.util.Set<String> asked = new java.util.HashSet<String>();
        if (body != null && body.has("uuids") && body.get("uuids").isJsonArray()) {
            for (com.google.gson.JsonElement e : body.getAsJsonArray("uuids")) {
                if (e.isJsonPrimitive()) asked.add(e.getAsString().toLowerCase(Locale.ROOT));
            }
        }
        if (auth != null && auth.startsWith("Bearer fixture-")) refreshOwnPresence(auth.substring("Bearer fixture-".length()), body);
        File f = new File(dir, "presence.json");
        com.google.gson.JsonObject all = f.isFile() ? Json.parseObjectOrNull(new String(read(f), Json.UTF8)) : null;
        com.google.gson.JsonObject users = new com.google.gson.JsonObject();
        if (all != null && all.has("users") && all.get("users").isJsonObject()) {
            for (Map.Entry<String, com.google.gson.JsonElement> e : all.getAsJsonObject("users").entrySet()) {
                if (asked.contains(e.getKey().toLowerCase(Locale.ROOT))) users.add(e.getKey(), e.getValue());
            }
        }
        for (Map.Entry<String, com.google.gson.JsonObject> e : livePresence.entrySet()) {
            if (asked.contains(e.getKey())) users.add(e.getKey(), e.getValue());
        }
        for (Map.Entry<String, String> e : extraPresence.entrySet()) {
            if (asked.contains(e.getKey())) users.add(e.getKey(), Json.parseObjectOrNull(e.getValue()));
        }
        com.google.gson.JsonObject out = new com.google.gson.JsonObject();
        out.addProperty("ttl", 300);
        out.add("users", users);
        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.put("Content-Type", "application/json; charset=utf-8");
        headers.put("Cache-Control", "private, no-store");
        return HttpResponse.buffered(200, headers, out.toString().getBytes(Json.UTF8), request.url);
    }

    /** The signed-in account's entry, rewritten on every tokened call (the pack only when sent and shared). */
    private void refreshOwnPresence(String account, com.google.gson.JsonObject body) throws IOException {
        com.google.gson.JsonObject me = Json.parseObjectOrNull(meText(account));
        com.google.gson.JsonObject settings = me != null && me.has("presence") && me.get("presence").isJsonObject() ? me.getAsJsonObject("presence") : null;
        boolean visible = settings == null || !settings.has("visible") || settings.get("visible").getAsBoolean();
        boolean share = settings == null || !settings.has("sharePack") || settings.get("sharePack").getAsBoolean();
        if (!visible) return;
        boolean enthusiast = me != null && me.has("membership") && me.get("membership").isJsonObject()
                && me.getAsJsonObject("membership").has("active") && me.getAsJsonObject("membership").get("active").getAsBoolean();
        com.google.gson.JsonObject entry = new com.google.gson.JsonObject();
        entry.addProperty("t", enthusiast ? "enthusiast" : "member");
        entry.addProperty("c", enthusiast ? "gold" : null);
        String slug = null;
        if (body != null && body.has("pack") && body.get("pack").isJsonObject()) slug = Json.string(body.getAsJsonObject("pack"), "slug");
        if (share && slug != null && SLUG.matcher(slug).matches()) {
            com.google.gson.JsonObject pack = new com.google.gson.JsonObject();
            pack.addProperty("slug", slug);
            for (ModCard c : cards()) {
                if (slug.equals(c.slug)) {
                    pack.addProperty("title", c.title);
                    pack.addProperty("icon", c.icon);
                }
            }
            entry.add("pack", pack);
        }
        livePresence.put(playerUuid.toLowerCase(Locale.ROOT), entry);
    }

    /** The uuid the fixture server treats as the signed-in player (tests). */
    public String fixturePlayerUuid() {
        return playerUuid;
    }

    /** The site's recolor targets (packs-backend pack-colors.ts), for the fixture strip. */
    private static final Map<String, Integer> SITE_COLORS = new LinkedHashMap<String, Integer>();

    static {
        SITE_COLORS.put("red", 0xe0302a);
        SITE_COLORS.put("orange", 0xf07a1a);
        SITE_COLORS.put("yellow", 0xf2d22e);
        SITE_COLORS.put("lime", 0x7fdc2c);
        SITE_COLORS.put("green", 0x2a9d3c);
        SITE_COLORS.put("cyan", 0x2fd6e0);
        SITE_COLORS.put("blue", 0x2f5fe8);
        SITE_COLORS.put("purple", 0x8b3ee0);
        SITE_COLORS.put("pink", 0xf06cc0);
        SITE_COLORS.put("brown", 0x8a5a32);
        SITE_COLORS.put("white", 0xececec);
        SITE_COLORS.put("gray", 0x8a8a8a);
        SITE_COLORS.put("black", 0x2a2a2a);
    }

    /**
     * {@code GET packs/<slug>/recolor-preview?color=&size=}: the pack's eight recorded item tiles,
     * tinted towards the colour with a simple gradient map (the real server runs its recolor
     * engine), side by side in one PNG strip of {@code 8 * size} by {@code size}.
     */
    private HttpResponse recolorPreview(String slug, Map<String, String> q, HttpRequest request) throws IOException {
        if (!SLUG.matcher(slug).matches()) return error(404, "not-found", "Unknown pack", request);
        String color = q.containsKey("color") ? q.get("color").toLowerCase(Locale.ROOT).trim() : "";
        if (color.startsWith("#")) color = color.substring(1);
        Integer rgb = SITE_COLORS.get(color);
        if (rgb == null && color.matches("[0-9a-f]{6}")) rgb = Integer.parseInt(color, 16);
        if (rgb == null) return error(400, "bad-color", "Unknown colour", request);
        int size = parseInt(q.get("size"), 32);
        if (size != 16 && size != 32 && size != 64) return error(400, "bad-request", "Bad size", request);
        long delay = Long.getLong("packs.fixtures.previewMs", 0L);
        if (delay > 0) sleep(delay);
        File detail = new File(new File(dir, "packs"), slug + ".json");
        if (!detail.isFile()) return error(404, "not-found", "Unknown pack", request);
        com.google.gson.JsonObject d = Json.parseObjectOrNull(new String(read(detail), Json.UTF8));
        java.awt.image.BufferedImage strip = new java.awt.image.BufferedImage(8 * size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        if (d != null && d.has("items") && d.get("items").isJsonArray()) {
            int i = 0;
            for (com.google.gson.JsonElement e : d.getAsJsonArray("items")) {
                if (i >= 8 || !e.isJsonPrimitive()) break;
                String url = e.getAsString();
                int at = url.indexOf("/mod/v1/");
                java.util.regex.Matcher m = at < 0 ? null : IMG.matcher(url.substring(at + "/mod/v1/".length()));
                if (m != null && m.matches()) {
                    File f = new File(dir, "img/" + m.group(1) + "/" + m.group(2) + "." + m.group(3));
                    java.awt.image.BufferedImage tile = f.isFile() ? javax.imageio.ImageIO.read(f) : null;
                    if (tile != null) drawTinted(strip, tile, i * size, size, rgb);
                }
                i++;
            }
        }
        java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(strip, "png", png);
        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.put("Content-Type", "image/png");
        headers.put("Cache-Control", "public, max-age=86400");
        return HttpResponse.buffered(200, headers, png.toByteArray(), request.url);
    }

    private static void drawTinted(java.awt.image.BufferedImage strip, java.awt.image.BufferedImage tile, int x0, int size, int rgb) {
        int tr = (rgb >> 16) & 0xFF, tg = (rgb >> 8) & 0xFF, tb = rgb & 0xFF;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int argb = tile.getRGB(x * tile.getWidth() / size, y * tile.getHeight() / size);
                int a = argb >>> 24;
                if (a == 0) continue;
                int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
                double l = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0;
                int or, og, ob;
                if (l < 0.5) {
                    double k = l * 2;
                    or = (int) (tr * k);
                    og = (int) (tg * k);
                    ob = (int) (tb * k);
                } else {
                    double k = (l - 0.5) * 2;
                    or = (int) (tr + (255 - tr) * k);
                    og = (int) (tg + (255 - tg) * k);
                    ob = (int) (tb + (255 - tb) * k);
                }
                strip.setRGB(x0 + x, y, (a << 24) | (or << 16) | (og << 8) | ob);
            }
        }
    }

    // ------------------------------------------------------------------ installs (real zips from fixtures/files)

    private final Map<String, String> fileHashes = new java.util.concurrent.ConcurrentHashMap<String, String>();
    private final Map<String, Long> firstInstallAt = new java.util.concurrent.ConcurrentHashMap<String, Long>();

    private HttpResponse install(String slug, String auth, HttpRequest request) throws IOException {
        if (!SLUG.matcher(slug).matches()) return error(404, "not-found", "Unknown pack", request);
        // Pack Enthusiasts private packs, as the backend refuses them (API.md, Install): 403
        // enthusiasts-only with member, unlockable (a weekly pick is free) and nextPickAt.
        // -Dpacks.fixtures.pick=used: this week's pick is spent (next one in three days).
        ModCard privateCard = null;
        for (ModCard c : cards()) {
            if (slug.equals(c.slug) && c.enthusiast) privateCard = c;
        }
        if (privateCard != null) {
            boolean member = false;
            if (auth != null) {
                String account = auth.substring("Bearer fixture-".length());
                com.google.gson.JsonObject me = Json.parseObjectOrNull(meText(account));
                member = me != null && me.has("membership") && me.get("membership").isJsonObject()
                        && me.getAsJsonObject("membership").has("active") && me.getAsJsonObject("membership").get("active").getAsBoolean();
            }
            boolean pickUsed = "used".equals(System.getProperty("packs.fixtures.pick"));
            com.google.gson.JsonObject out = new com.google.gson.JsonObject();
            out.addProperty("error", "enthusiasts-only");
            out.addProperty("message", "unlock this pack first");
            out.addProperty("unlockable", member && !pickUsed);
            out.addProperty("member", member);
            if (member && pickUsed) out.addProperty("nextPickAt", iso(System.currentTimeMillis() + 3 * 24 * 3600_000L));
            else out.add("nextPickAt", com.google.gson.JsonNull.INSTANCE);
            return json(403, out.toString(), request);
        }
        if (auth != null && auth.endsWith("-capped")) {
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            out.put("error", "daily-packs");
            out.put("message", "Daily limit reached");
            out.put("limit", 50);
            out.put("memberLimit", 250);
            out.put("member", false);
            long day = 24 * 3600_000L;
            long resets = (System.currentTimeMillis() / day + 1) * day;
            out.put("resetsAt", iso(resets));
            out.put("retryAfterSeconds", (resets - System.currentTimeMillis()) / 1000);
            return json(429, Json.GSON.toJson(out), request);
        }
        Map<String, Object> body = request.body == null ? new HashMap<String, Object>()
                : Json.<Map<String, Object>>parse(new String(request.body, Json.UTF8), new TypeToken<Map<String, Object>>() {
                }.getType());
        int fmt = body.get("fmt") instanceof Number ? ((Number) body.get("fmt")).intValue() : 0;
        int wait = body.get("wait") instanceof Number ? ((Number) body.get("wait")).intValue() : 0;
        String color = body.get("color") instanceof String ? ((String) body.get("color")).toLowerCase(Locale.ROOT) : null;
        if (color != null && auth == null) {
            return error(401, "sign-in-required", "Sign in first", request);
        }
        if (color != null && !SITE_COLORS.containsKey(color) && !color.matches("[0-9a-f]{6}")) {
            return error(400, "bad-color", "Unknown colour", request);
        }
        File files = new File(dir, "files");
        File zip = new File(files, slug + "-" + fmt + ".zip");
        if (!zip.isFile() && fmt == 1) zip = new File(files, slug + "-original.zip");
        if (!zip.isFile()) zip = new File(files, slug + ".zip");
        if (!zip.isFile()) return error(404, "not-found", "No fixture file for " + slug + " (fixtures/files)", request);

        // -Dpacks.fixtures.prepareMs: the server "converts" for that long after the first ask.
        long prepareMs = Long.getLong("packs.fixtures.prepareMs", 0L);
        Long first = firstInstallAt.get(slug);
        if (first == null) {
            firstInstallAt.put(slug, System.currentTimeMillis());
            first = firstInstallAt.get(slug);
        }
        long left = first + prepareMs - System.currentTimeMillis();
        if (left > 0 && wait > 0) {
            sleep(Math.min(left, wait * 1000L));
            left = first + prepareMs - System.currentTimeMillis();
        }
        if (left > 0) {
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            out.put("state", "processing");
            out.put("position", 1);
            out.put("etaSeconds", (int) Math.max(1, (left + 999) / 1000));
            out.put("retryAfterMs", 500);
            return json(200, Json.GSON.toJson(out), request);
        }
        String sha = fileHashes.get(zip.getName());
        if (sha == null) {
            sha = Hashing.sha256Hex(zip);
            fileHashes.put(zip.getName(), sha);
        }
        String title = slug;
        File detail = new File(new File(dir, "packs"), slug + ".json");
        if (detail.isFile()) {
            com.google.gson.JsonObject d = Json.parseObjectOrNull(new String(read(detail), Json.UTF8));
            com.google.gson.JsonObject card = d == null || !d.has("card") ? null : d.getAsJsonObject("card");
            String t = card == null ? null : Json.string(card, "title");
            if (t != null) title = t;
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("state", "ready");
        out.put("url", "https://" + apiHost + "/mod/v1/_files/" + zip.getName());
        // A recolor hands out the same fixture zip under the recolored name (the real server
        // runs its recolor engine); it counts against the recolor limit there, not here.
        out.put("fileName", color == null ? title + ".zip" : title + " " + color + ".zip");
        out.put("size", zip.length());
        out.put("sha256", sha);
        out.put("fmt", fmt);
        out.put("kind", color != null ? "recolored" : zip.getName().equals(slug + ".zip") ? "base" : "converted");
        return json(200, Json.GSON.toJson(out), request);
    }

    /** Clears the simulated preparation clocks (tests that want "Preparing" again). */
    public void resetPreparation() {
        firstInstallAt.clear();
    }

    /** A fixture zip as a stream, throttled to {@code -Dpacks.fixtures.bandwidth} bytes a second when set. */
    private HttpResponse packFile(String name, HttpRequest request) throws IOException {
        if (!name.matches("[A-Za-z0-9._-]{1,200}\\.zip") || name.contains("..")) return error(404, "not-found", "Bad file", request);
        File f = new File(new File(dir, "files"), name);
        if (!f.isFile()) return error(404, "not-found", "Missing file", request);
        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.put("Content-Type", "application/zip");
        headers.put("Accept-Ranges", "bytes");
        // Range requests like the presigned R2 links (a resumed download asks for the rest).
        long from = 0;
        String range = request.header("Range");
        java.util.regex.Matcher m = range == null ? null : java.util.regex.Pattern.compile("bytes=([0-9]+)-").matcher(range.trim());
        int status = 200;
        if (m != null && m.matches()) {
            from = Long.parseLong(m.group(1));
            if (from >= f.length()) {
                headers.put("Content-Range", "bytes */" + f.length());
                return HttpResponse.buffered(416, headers, new byte[0], request.url);
            }
            status = 206;
            headers.put("Content-Range", "bytes " + from + "-" + (f.length() - 1) + "/" + f.length());
        }
        rangeRequests.add(range == null ? "full" : range);
        headers.put("Content-Length", String.valueOf(f.length() - from));
        long bandwidth = Long.getLong("packs.fixtures.bandwidth", 0L);
        InputStream in = new FileInputStream(f);
        if (from > 0) Io.skipFully(in, from);
        if (bandwidth > 0) in = new Throttled(in, bandwidth);
        // -Dpacks.fixtures.dropAt=<bytes>: the first download of each file breaks off after that
        // many bytes, like a dropped mobile connection (resume tests).
        long dropAt = Long.getLong("packs.fixtures.dropAt", 0L);
        if (dropAt > 0 && from == 0 && dropped.add(name)) in = new Dropping(in, dropAt);
        if (!request.stream) {
            try {
                return HttpResponse.buffered(status, headers, Io.readAll(in, 1L << 30), request.url);
            } finally {
                in.close();
            }
        }
        return new HttpResponse(status, headers, null, in, request.url, false);
    }

    /**
     * While true, image URLs carrying {@code flaky} in their query time out like a slow 3G link
     * (P2 round 2: a screenshot must never leave the gallery for that). Tests turn it off again.
     */
    public volatile boolean flakyImages;
    public final java.util.concurrent.atomic.AtomicInteger flakyImageCalls = new java.util.concurrent.atomic.AtomicInteger();

    /** The Range header of every fixture download ("full" without one), for resume tests. */
    public final List<String> rangeRequests = java.util.Collections.synchronizedList(new ArrayList<String>());
    private final java.util.Set<String> dropped = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String, Boolean>());

    /** Forgets which files already broke off once (-Dpacks.fixtures.dropAt). */
    public void resetDrops() {
        dropped.clear();
    }

    /** A stream that fails with a connection reset after a number of bytes. */
    private static final class Dropping extends java.io.FilterInputStream {
        private long left;

        Dropping(InputStream in, long after) {
            super(in);
            this.left = after;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (left <= 0) throw new java.net.SocketException("Connection reset (fixture drop)");
            int n = super.read(b, off, (int) Math.min(len, left));
            if (n > 0) left -= n;
            return n;
        }

        @Override
        public int read() throws IOException {
            if (left <= 0) throw new java.net.SocketException("Connection reset (fixture drop)");
            int c = super.read();
            if (c >= 0) left--;
            return c;
        }
    }

    /** Slows a stream to a byte rate (download progress in screenshots and manual tests). */
    private static final class Throttled extends java.io.FilterInputStream {
        private final long bytesPerSecond;
        private final long start = System.nanoTime();
        private long sent;

        Throttled(InputStream in, long bytesPerSecond) {
            super(in);
            this.bytesPerSecond = bytesPerSecond;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, (int) Math.min(len, Math.max(1024, bytesPerSecond / 20)));
            if (n > 0) {
                sent += n;
                long due = sent * 1000L / bytesPerSecond;
                long elapsed = (System.nanoTime() - start) / 1_000_000L;
                if (due > elapsed) sleep(due - elapsed);
            }
            return n;
        }
    }

    private Catalog.Identify identify(HttpRequest request) {
        Catalog.Identify out = new Catalog.Identify();
        out.matches = new HashMap<String, ModCard>();
        if (request.body == null) return out;
        Map<String, List<String>> body = Json.parse(new String(request.body, Json.UTF8),
                new TypeToken<Map<String, List<String>>>() {
                }.getType());
        List<String> hashes = body.get("sha256");
        if (hashes == null) return out;
        for (ModCard c : cards()) {
            if (c.sha256 != null && hashes.contains(c.sha256.toLowerCase(Locale.ROOT))) {
                out.matches.put(c.sha256.toLowerCase(Locale.ROOT), c);
            }
        }
        return out;
    }

    private static void sleep(long ms) throws IOException {
        try {
            Thread.sleep(Math.max(0, ms));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new java.io.InterruptedIOException("interrupted");
        }
    }

    private static String iso(long millis) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(millis));
    }

    // ------------------------------------------------------------------ catalog

    private Catalog.Page list(Map<String, String> q) {
        List<ModCard> all = new ArrayList<ModCard>(cards());
        String text = q.containsKey("q") ? q.get("q").toLowerCase(Locale.ROOT).trim() : "";
        List<String> res = split(q.get("res"));
        List<String> tags = split(q.get("tags"));
        String enthusiast = q.get("enthusiast");
        int fmt = parseInt(q.get("fmt"), 0);
        List<ModCard> hits = new ArrayList<ModCard>();
        for (ModCard c : all) {
            if (fmt > 0 && c.fmt != fmt) continue;
            if (!text.isEmpty() && !matches(c, text)) continue;
            if (!res.isEmpty() && !res.contains(String.valueOf(c.res))) continue;
            if (!tags.isEmpty() && !c.tagsOrEmpty().containsAll(tags)) continue;
            if ("only".equals(enthusiast) && !c.enthusiast) continue;
            if ("hide".equals(enthusiast) && c.enthusiast) continue;
            hits.add(c);
        }
        String sort = q.containsKey("sort") ? q.get("sort") : "popular";
        Collections.sort(hits, comparator(sort));
        int limit = clamp(parseInt(q.get("limit"), 24), 1, 100);
        int offset = clamp(parseInt(q.get("cursor"), 0), 0, hits.size());
        Catalog.Page page = new Catalog.Page();
        page.items = new ArrayList<ModCard>(hits.subList(offset, Math.min(hits.size(), offset + limit)));
        page.total = hits.size();
        page.next = offset + limit < hits.size() ? String.valueOf(offset + limit) : null;
        return page;
    }

    private static boolean matches(ModCard c, String text) {
        if (c.title != null && c.title.toLowerCase(Locale.ROOT).contains(text)) return true;
        if (c.authorName().toLowerCase(Locale.ROOT).contains(text)) return true;
        for (String t : c.tagsOrEmpty()) {
            if (t.toLowerCase(Locale.ROOT).contains(text)) return true;
        }
        return false;
    }

    private static Comparator<ModCard> comparator(String sort) {
        if ("new".equals(sort)) {
            return new Comparator<ModCard>() {
                @Override
                public int compare(ModCard a, ModCard b) {
                    return Long.compare(b.updated, a.updated);
                }
            };
        }
        if ("liked".equals(sort)) {
            return new Comparator<ModCard>() {
                @Override
                public int compare(ModCard a, ModCard b) {
                    return a.likes != b.likes ? Long.compare(b.likes, a.likes) : Long.compare(b.downloads, a.downloads);
                }
            };
        }
        return new Comparator<ModCard>() {
            @Override
            public int compare(ModCard a, ModCard b) {
                return Long.compare(b.downloads, a.downloads);
            }
        };
    }

    private Catalog.Cards batch(HttpRequest request) {
        Map<String, ModCard> bySlug = new HashMap<String, ModCard>();
        for (ModCard c : cards()) bySlug.put(c.slug, c);
        Catalog.Cards out = new Catalog.Cards();
        if (request.body != null) {
            Map<String, List<String>> body = Json.parse(new String(request.body, Json.UTF8),
                    new TypeToken<Map<String, List<String>>>() {
                    }.getType());
            List<String> slugs = body.get("slugs");
            if (slugs != null) {
                catalogCalls.add("batch " + String.join(",", slugs));
                for (String s : slugs) {
                    ModCard c = bySlug.get(s);
                    if (c == null) continue;
                    if (exclusiveSlugs.contains(s)) {
                        c = Json.parse(Json.GSON.toJson(c), ModCard.class);
                        c.exclusive = true;
                    }
                    out.items.add(c);
                }
            }
        }
        return out;
    }

    /** The live API hands out 8 related packs (fixtures/README.md); the old recordings have 0 to 2. */
    public static final int RELATED = 8;

    /**
     * A recorded pack detail with its related list filled up to {@value #RELATED} from the other
     * fixture packs (same resolution first, then the rest, in cards.json order), as the live API
     * answers since its texture-look related packs went live. The recordings are older and mostly
     * have none. A pack without screenshots keeps its recorded list (live gives bare packs none).
     * {@code -Dpacks.fixtures.related=recorded} serves the recorded lists unchanged.
     */
    private String detailWithRelated(String slug, String body) {
        if ("recorded".equals(System.getProperty("packs.fixtures.related"))) return body;
        com.google.gson.JsonObject detail;
        try {
            detail = Json.GSON.fromJson(body, com.google.gson.JsonObject.class);
        } catch (RuntimeException e) {
            return body;
        }
        if (detail == null) return body;
        com.google.gson.JsonArray shots = detail.has("screenshots") && detail.get("screenshots").isJsonArray() ? detail.getAsJsonArray("screenshots") : null;
        boolean hasShot = false;
        if (shots != null) {
            for (com.google.gson.JsonElement e : shots) {
                if (e != null && e.isJsonObject() && e.getAsJsonObject().has("w480") && !e.getAsJsonObject().get("w480").isJsonNull()) hasShot = true;
            }
        }
        if (!hasShot) return body;
        com.google.gson.JsonArray related = detail.has("related") && detail.get("related").isJsonArray() ? detail.getAsJsonArray("related") : new com.google.gson.JsonArray();
        if (related.size() >= RELATED) return body;
        java.util.Set<String> taken = new java.util.HashSet<String>();
        taken.add(slug);
        for (com.google.gson.JsonElement e : related) {
            if (e.isJsonObject() && e.getAsJsonObject().has("slug")) taken.add(e.getAsJsonObject().get("slug").getAsString());
        }
        int res = 0;
        for (ModCard c : cards()) {
            if (slug.equals(c.slug)) res = c.res;
        }
        for (int pass = 0; pass < 2 && related.size() < RELATED; pass++) {
            for (ModCard c : cards()) {
                if (related.size() >= RELATED) break;
                if (c.slug == null || taken.contains(c.slug) || (pass == 0) != (c.res == res)) continue;
                taken.add(c.slug);
                related.add(Json.GSON.toJsonTree(c));
            }
        }
        detail.add("related", related);
        return Json.GSON.toJson(detail);
    }

    private List<ModCard> cards() {
        List<ModCard> c = cards;
        if (c != null) return c;
        try {
            String text = Io.readTextOrNull(new File(dir, "cards.json"), 16L * 1024 * 1024);
            c = text == null ? new ArrayList<ModCard>()
                    : Json.<List<ModCard>>parse(text, new TypeToken<List<ModCard>>() {
                    }.getType());
        } catch (IOException e) {
            c = new ArrayList<ModCard>();
        }
        cards = c;
        return c;
    }

    // ------------------------------------------------------------------ files

    private HttpResponse image(String route, HttpRequest request) throws IOException {
        java.util.regex.Matcher m = IMG.matcher(route);
        if (!m.matches() || route.contains("..")) return error(404, "not-found", "Bad image path", request);
        int w = Integer.parseInt(m.group(1));
        String key = m.group(2);
        String ext = m.group(3);
        File f = new File(dir, "img/" + w + "/" + key + "." + ext);
        if (!f.isFile()) {
            // Recorded fixtures keep only a few widths: serve the closest one we have.
            f = null;
            int best = Integer.MAX_VALUE;
            for (int candidate : WIDTHS) {
                File c = new File(dir, "img/" + candidate + "/" + key + "." + ext);
                if (c.isFile() && Math.abs(candidate - w) < best) {
                    best = Math.abs(candidate - w);
                    f = c;
                }
            }
            if (f == null) return error(404, "not-found", "Image not recorded", request);
        }
        byte[] body = read(f);
        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.put("Content-Type", "png".equals(ext) ? "image/png" : "image/jpeg");
        headers.put("Cache-Control", "public, max-age=31536000, immutable");
        headers.put("ETag", "\"" + Hashing.sha256Hex(body).substring(0, 32) + "\"");
        return HttpResponse.buffered(200, headers, body, request.url);
    }

    private HttpResponse file(String name, String fallback, HttpRequest request) throws IOException {
        File f = new File(dir, name);
        String body = f.isFile() ? new String(read(f), Json.UTF8) : fallback;
        if (body == null) return error(404, "not-found", "Not in fixtures", request);
        return json(200, body, request);
    }

    private static HttpResponse json(int status, String body, HttpRequest request) {
        byte[] bytes = body.getBytes(Json.UTF8);
        String etag = "\"" + Hashing.sha256Hex(bytes).substring(0, 32) + "\"";
        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.put("Content-Type", "application/json; charset=utf-8");
        if (status == 200) {
            headers.put("ETag", etag);
            headers.put("Cache-Control", "public, max-age=30, s-maxage=60, stale-while-revalidate=300");
            if (etag.equals(request.header("If-None-Match"))) {
                return HttpResponse.buffered(304, headers, new byte[0], request.url);
            }
        }
        return HttpResponse.buffered(status, headers, bytes, request.url);
    }

    private static HttpResponse error(int status, String code, String message, HttpRequest request) {
        Map<String, String> body = new LinkedHashMap<String, String>();
        body.put("error", code);
        body.put("message", message);
        return json(status, Json.GSON.toJson(body), request);
    }

    private static byte[] read(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            return Io.readAll(in, 32L * 1024 * 1024);
        } finally {
            in.close();
        }
    }

    // ------------------------------------------------------------------ query helpers

    private static Map<String, String> query(String raw) {
        Map<String, String> out = new HashMap<String, String>();
        if (raw == null || raw.isEmpty()) return out;
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            String k = eq < 0 ? pair : pair.substring(0, eq);
            String v = eq < 0 ? "" : pair.substring(eq + 1);
            out.put(decode(k), decode(v));
        }
        return out;
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return s;
        } catch (IllegalArgumentException e) {
            return s;
        }
    }

    private static List<String> split(String csv) {
        List<String> out = new ArrayList<String>();
        if (csv == null) return out;
        for (String s : csv.split(",")) {
            if (!s.trim().isEmpty()) out.add(s.trim().toLowerCase(Locale.ROOT));
        }
        return out;
    }

    private static int parseInt(String s, int fallback) {
        try {
            return s == null ? fallback : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
