package gg.texturepacks.mod.core.api.dto;

/** {@code GET /mod/v1/config}: kill switches, presence timing, limits, links. Defaults apply when absent. */
public class ModConfig implements Normalizable {
    public String minModVersion;
    public String latestModVersion;
    public String message;
    public Features features = new Features();
    public Presence presence = new Presence();
    public Limits limits = new Limits();
    public Links links = new Links();

    public static class Features {
        public boolean presence = true;
        public boolean recolor = true;
        public boolean enthusiasts = true;
        public boolean install = true;
    }

    public static class Presence {
        public int heartbeatSeconds = 90;
        public int lookupTtlSeconds = 300;
        public int maxBatch = 200;
    }

    public static class Limits {
        public LimitPair free = new LimitPair(50, 5);
        public LimitPair member = new LimitPair(250, 50);
        public String conversions = "unlimited";
    }

    public static class LimitPair {
        public int packs;
        public int recolors;

        public LimitPair() {
        }

        public LimitPair(int packs, int recolors) {
            this.packs = packs;
            this.recolors = recolors;
        }
    }

    public static class Links {
        public static final String SITE = "https://texturepacks.gg";
        public static final String ENTHUSIASTS = "https://texturepacks.gg/enthusiasts";
        public static final String PRIVACY = "https://texturepacks.gg/privacy";

        public String site = SITE;
        public String enthusiasts = ENTHUSIASTS;
        public String privacy = PRIVACY;
    }

    /**
     * True for an https URL on texturepacks.gg or one of its subdomains, with nothing unusual in
     * it (no user info, no port, no spaces). Every link the server sends goes through this before
     * the game opens it, so a bad config can never point the player somewhere else.
     */
    public static boolean isTrustedLink(String url) {
        if (url == null || url.length() > 512) return false;
        try {
            java.net.URI uri = new java.net.URI(url);
            if (!"https".equalsIgnoreCase(uri.getScheme())) return false;
            if (uri.getRawUserInfo() != null || uri.getPort() != -1) return false;
            String host = uri.getHost();
            if (host == null) return false;
            host = host.toLowerCase(java.util.Locale.ROOT);
            return host.equals("texturepacks.gg") || host.endsWith(".texturepacks.gg");
        } catch (java.net.URISyntaxException e) {
            return false;
        }
    }

    private static String trusted(String url, String fallback) {
        if (!isTrustedLink(url)) return fallback;
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    /** Defaults used before the first config arrives (offline first start). */
    public static ModConfig defaults() {
        return new ModConfig();
    }

    @Override
    public void normalize() {
        normalized();
    }

    /** Fills missing nested objects after parsing (Gson leaves explicit nulls). */
    public ModConfig normalized() {
        if (features == null) features = new Features();
        if (presence == null) presence = new Presence();
        if (limits == null) limits = new Limits();
        if (limits.free == null) limits.free = new LimitPair(50, 5);
        if (limits.member == null) limits.member = new LimitPair(250, 50);
        if (links == null) links = new Links();
        links.site = trusted(links.site, Links.SITE);
        links.enthusiasts = trusted(links.enthusiasts, Links.ENTHUSIASTS);
        links.privacy = trusted(links.privacy, Links.PRIVACY);
        if (presence.heartbeatSeconds < 30) presence.heartbeatSeconds = 30;
        if (presence.lookupTtlSeconds < 30) presence.lookupTtlSeconds = 30;
        if (presence.maxBatch <= 0 || presence.maxBatch > 200) presence.maxBatch = 200;
        return this;
    }
}
