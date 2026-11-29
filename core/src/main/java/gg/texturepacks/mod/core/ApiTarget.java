package gg.texturepacks.mod.core;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.http.Http;
import gg.texturepacks.mod.core.http.HttpRequest;

import java.io.File;

/**
 * Where API calls go, from the {@code packs.api} system property:
 * <ul>
 *   <li>absent: {@code https://api.texturepacks.gg};</li>
 *   <li>{@code fixtures:<dir>}: recorded responses from a folder, no network ({@code FixtureHttp}, a
 *       development class that release jars leave out);</li>
 *   <li>any http(s) URL: that server (local backend testing). Its host also receives the identity
 *       headers, because the player set it on purpose.</li>
 * </ul>
 */
public final class ApiTarget {
    public static final String PROPERTY = "packs.api";

    public final String base;
    public final String identityHost;
    /** Non-null in fixture mode. */
    public final File fixtures;

    private ApiTarget(String base, File fixtures) {
        this.base = base;
        this.identityHost = HttpRequest.hostOf(base);
        this.fixtures = fixtures;
    }

    /** The target from {@code -Dpacks.api}; a malformed value is logged and the default API is used. */
    public static ApiTarget fromSystemProperties() {
        String value = System.getProperty(PROPERTY);
        try {
            return parse(value);
        } catch (IllegalArgumentException e) {
            gg.texturepacks.mod.core.util.Log.warn(PROPERTY + " is not a URL or fixtures:<dir>, using " + ApiClient.DEFAULT_BASE);
            return parse(null);
        }
    }

    public static ApiTarget parse(String value) {
        if (value == null || value.trim().isEmpty()) return new ApiTarget(ApiClient.DEFAULT_BASE, null);
        String v = value.trim();
        if (v.startsWith("fixtures:")) {
            return new ApiTarget(ApiClient.DEFAULT_BASE, new File(v.substring("fixtures:".length())));
        }
        if (v.startsWith("https://") || v.startsWith("http://")) {
            return new ApiTarget(v.endsWith("/") ? v.substring(0, v.length() - 1) : v, null);
        }
        throw new IllegalArgumentException(PROPERTY + " must be a URL or fixtures:<dir>");
    }

    public boolean isFixtures() {
        return fixtures != null;
    }

    /**
     * The fixture transport, or the given network transport. The fixture server is loaded by name:
     * release jars do not contain it, and then the real API is used.
     */
    public Http transport(Http network) {
        if (fixtures == null) return network;
        long latency = Long.getLong("packs.fixtures.latencyMs", 0L);
        try {
            Class<?> type = Class.forName("gg.texturepacks.mod.core.fixtures.FixtureHttp");
            return (Http) type.getConstructor(File.class, String.class, long.class).newInstance(fixtures, identityHost, latency);
        } catch (ReflectiveOperationException e) {
            gg.texturepacks.mod.core.util.Log.warn("fixture mode is not in this build, using " + base);
            return network;
        } catch (LinkageError e) {
            gg.texturepacks.mod.core.util.Log.warn("fixture mode is not in this build, using " + base);
            return network;
        }
    }
}
