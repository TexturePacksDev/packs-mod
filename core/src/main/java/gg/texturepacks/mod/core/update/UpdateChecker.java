package gg.texturepacks.mod.core.update;

import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.http.HttpRequest;
import gg.texturepacks.mod.core.http.HttpResponse;
import gg.texturepacks.mod.core.platform.GameInfo;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.core.ui.SiteLinks;
import gg.texturepacks.mod.core.util.Json;
import gg.texturepacks.mod.core.util.Log;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.lang.reflect.Type;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Checks Modrinth ({@code https://modrinth.com/mod/packs}) for a newer release matching the
 * running Minecraft version and mod loader. Runs at most once per game session on a background
 * thread and fails silently when offline or unreachable.
 */
public final class UpdateChecker {
    public static final String MODRINTH_API_URL = "https://api.modrinth.com/v2/project/packs/version";
    private static final Type VERSION_LIST = new TypeToken<List<ModrinthVersion>>() {}.getType();

    private final GameInfo game;
    private final HttpPipeline http;
    private final PacksExecutors executors;
    private final String apiUrl;
    private final boolean enabled;
    private final AtomicBoolean started = new AtomicBoolean();
    private volatile UpdateInfo available;
    private volatile boolean prompted;

    /** A newer Packs release found on Modrinth. */
    public static final class UpdateInfo {
        public final String currentVersion;
        public final String latestVersion;
        public final String versionId;
        public final String url;

        public UpdateInfo(String currentVersion, String latestVersion, String versionId, String url) {
            this.currentVersion = currentVersion;
            this.latestVersion = latestVersion;
            this.versionId = versionId;
            this.url = url;
        }
    }

    /** Subset of a Modrinth project version object. */
    public static final class ModrinthVersion {
        public String id;
        @SerializedName("version_number")
        public String versionNumber;
        @SerializedName("version_type")
        public String versionType;
        public String status;
        public List<String> loaders;
        @SerializedName("game_versions")
        public List<String> gameVersions;
    }

    public UpdateChecker(GameInfo game, HttpPipeline http, PacksExecutors executors, boolean enabled) {
        this(game, http, executors, MODRINTH_API_URL, enabled);
    }

    public UpdateChecker(GameInfo game, HttpPipeline http, PacksExecutors executors, String apiUrl, boolean enabled) {
        this.game = game;
        this.http = http;
        this.executors = executors;
        this.apiUrl = apiUrl;
        this.enabled = enabled;
    }

    /** Starts the background Modrinth version check once per session. Safe on any thread. */
    public void checkAsync() {
        if (!enabled) return;
        if (!started.compareAndSet(false, true)) return;
        executors.api(new Callable<Void>() {
            @Override
            public Void call() {
                checkNow();
                return null;
            }
        });
    }

    /** Runs the version check on the calling thread and stores any newer release found. */
    public UpdateInfo checkNow() {
        if (!enabled) return null;
        String current = cleanVersion(game.modVersion());
        if (parseVersion(current) == null) {
            Log.debug("update check skipped: non-numeric mod version " + game.modVersion());
            return null;
        }
        String url = buildQueryUrl(apiUrl, game.loader(), game.mcVersion());
        try {
            HttpRequest request = HttpRequest.get(url)
                    .header("Accept", "application/json")
                    .timeouts(6_000, 10_000)
                    .expectJson(true)
                    .maxBytes(2L * 1024 * 1024)
                    .build();
            HttpResponse response = http.execute(request);
            if (!response.ok()) {
                Log.debug("update check HTTP " + response.status);
                return null;
            }
            List<ModrinthVersion> versions = Json.GSON.fromJson(response.text(), VERSION_LIST);
            UpdateInfo found = selectUpdate(current, game.loader(), game.mcVersion(), versions);
            if (found != null) {
                available = found;
                Log.info("Packs update available: " + found.currentVersion + " -> " + found.latestVersion + " (" + found.url + ")");
            }
            return found;
        } catch (IOException e) {
            Log.debug("update check failed: " + e.getMessage());
            return null;
        } catch (RuntimeException e) {
            Log.debug("update check parse failed: " + e.getMessage());
            return null;
        }
    }

    /** The newer release if one was found, or {@code null}. */
    public UpdateInfo available() {
        return available;
    }

    /**
     * Returns the available update when the player has not been prompted this session and has not
     * skipped this specific version in {@code settings}; otherwise {@code null}.
     */
    public UpdateInfo shouldPrompt(Settings settings) {
        if (prompted) return null;
        UpdateInfo info = available;
        if (info == null) return null;
        if (settings != null && info.latestVersion.equals(settings.skippedUpdateVersion)) return null;
        return info;
    }

    /** Marks the update prompt as shown for this session so it will not reopen. */
    public void markPrompted() {
        prompted = true;
    }

    // ------------------------------------------------------------------ selection & semver

    static String buildQueryUrl(String baseUrl, String loader, String mcVersion) {
        StringBuilder sb = new StringBuilder(baseUrl);
        String sep = baseUrl.indexOf('?') >= 0 ? "&" : "?";
        if (loader != null && !loader.isEmpty()) {
            sb.append(sep).append("loaders=").append(encode("[\"" + loader.toLowerCase(Locale.ROOT) + "\"]"));
            sep = "&";
        }
        if (mcVersion != null && !mcVersion.isEmpty()) {
            sb.append(sep).append("game_versions=").append(encode("[\"" + mcVersion + "\"]"));
        }
        return sb.toString();
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new AssertionError(e);
        }
    }

    /** Picks the highest compatible release newer than {@code currentVersion}, or {@code null}. */
    public static UpdateInfo selectUpdate(String currentVersion, String loader, String mcVersion,
                                          List<ModrinthVersion> versions) {
        String cleanCurrent = cleanVersion(currentVersion);
        ParsedVersion current = parseVersion(cleanCurrent);
        if (current == null || versions == null || versions.isEmpty()) return null;

        boolean allowPrerelease = !current.prerelease.isEmpty();
        ParsedVersion bestParsed = current;
        ModrinthVersion best = null;
        String bestClean = null;

        for (ModrinthVersion v : versions) {
            if (v == null || v.versionNumber == null) continue;
            if (v.status != null && !v.status.isEmpty() && !"listed".equalsIgnoreCase(v.status)) continue;
            if (!allowPrerelease && v.versionType != null && !"release".equalsIgnoreCase(v.versionType)) continue;
            if (!matchesList(v.loaders, loader, true)) continue;
            if (!matchesList(v.gameVersions, mcVersion, false)) continue;

            String candidateClean = cleanVersion(v.versionNumber);
            ParsedVersion candidate = parseVersion(candidateClean);
            if (candidate == null) continue;
            if (!allowPrerelease && !candidate.prerelease.isEmpty()) continue;

            if (candidate.compareTo(bestParsed) > 0) {
                bestParsed = candidate;
                best = v;
                bestClean = candidateClean;
            }
        }
        if (best == null) return null;
        String pageUrl = SiteLinks.modrinthVersion(best.id);
        return new UpdateInfo(cleanCurrent, bestClean, best.id, pageUrl);
    }

    private static boolean matchesList(List<String> values, String target, boolean ignoreCase) {
        if (target == null || target.isEmpty() || values == null || values.isEmpty()) return true;
        for (String item : values) {
            if (item == null) continue;
            if (ignoreCase ? item.equalsIgnoreCase(target) : item.equals(target)) return true;
        }
        return false;
    }

    /** Strips build metadata ({@code +fabric-26.3}) and an optional leading {@code v}. */
    public static String cleanVersion(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        int plus = s.indexOf('+');
        if (plus >= 0) s = s.substring(0, plus);
        if ((s.startsWith("v") || s.startsWith("V")) && s.length() > 1 && Character.isDigit(s.charAt(1))) {
            s = s.substring(1);
        }
        return s.trim();
    }

    /**
     * Compares two version strings (ignoring {@code +...} build metadata). Returns negative if
     * {@code a < b}, 0 if equal, positive if {@code a > b}. Returns 0 if either is unparseable.
     */
    public static int compareVersions(String a, String b) {
        ParsedVersion pa = parseVersion(cleanVersion(a));
        ParsedVersion pb = parseVersion(cleanVersion(b));
        if (pa == null || pb == null) return 0;
        return pa.compareTo(pb);
    }

    static ParsedVersion parseVersion(String clean) {
        if (clean == null || clean.isEmpty()) return null;
        int dash = clean.indexOf('-');
        String core = dash >= 0 ? clean.substring(0, dash) : clean;
        String pre = dash >= 0 ? clean.substring(dash + 1) : "";
        if (core.isEmpty()) return null;

        String[] parts = core.split("\\.");
        int[] nums = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].isEmpty()) return null;
            for (int j = 0; j < parts[i].length(); j++) {
                if (!Character.isDigit(parts[i].charAt(j))) return null;
            }
            try {
                nums[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        List<String> preParts = new ArrayList<String>();
        if (!pre.isEmpty()) {
            String[] split = pre.split("\\.");
            for (String p : split) preParts.add(p);
        }
        return new ParsedVersion(nums, preParts);
    }

    static final class ParsedVersion implements Comparable<ParsedVersion> {
        final int[] core;
        final List<String> prerelease;

        ParsedVersion(int[] core, List<String> prerelease) {
            this.core = core;
            this.prerelease = prerelease;
        }

        @Override
        public int compareTo(ParsedVersion other) {
            int max = Math.max(core.length, other.core.length);
            for (int i = 0; i < max; i++) {
                int a = i < core.length ? core[i] : 0;
                int b = i < other.core.length ? other.core[i] : 0;
                if (a != b) return Integer.compare(a, b);
            }
            boolean aPre = !prerelease.isEmpty();
            boolean bPre = !other.prerelease.isEmpty();
            if (!aPre && !bPre) return 0;
            if (!aPre) return 1;  // release > prerelease
            if (!bPre) return -1;
            int preMax = Math.max(prerelease.size(), other.prerelease.size());
            for (int i = 0; i < preMax; i++) {
                if (i >= prerelease.size()) return -1;
                if (i >= other.prerelease.size()) return 1;
                String sa = prerelease.get(i);
                String sb = other.prerelease.get(i);
                boolean na = isDigits(sa);
                boolean nb = isDigits(sb);
                if (na && nb) {
                    int cmp = Long.compare(Long.parseLong(sa), Long.parseLong(sb));
                    if (cmp != 0) return cmp;
                } else if (na) {
                    return -1;
                } else if (nb) {
                    return 1;
                } else {
                    int cmp = sa.compareToIgnoreCase(sb);
                    if (cmp != 0) return cmp;
                }
            }
            return 0;
        }

        private static boolean isDigits(String s) {
            if (s.isEmpty() || s.length() > 18) return false;
            for (int i = 0; i < s.length(); i++) {
                if (!Character.isDigit(s.charAt(i))) return false;
            }
            return true;
        }
    }
}
