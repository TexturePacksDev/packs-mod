package gg.texturepacks.mod.core.api.dto;

/** Install responses (API.md "Install"). */
public final class InstallDtos {
    public static final String READY = "ready";
    public static final String QUEUED = "queued";
    public static final String PROCESSING = "processing";
    public static final String FAILED = "failed";

    private InstallDtos() {
    }

    /** Body of prepare and install. */
    public static class Request {
        public int fmt;
        public String color;
        public Integer wait;

        public Request(int fmt, String color, Integer wait) {
            this.fmt = fmt;
            this.color = color;
            this.wait = wait;
        }
    }

    /** {@code POST /mod/v1/packs/<slug>/prepare}. */
    public static class Prepare {
        public String state;
        public Integer etaSeconds;
    }

    /** {@code POST /mod/v1/packs/<slug>/install}. */
    public static class Install {
        public String state;
        // ready
        public String url;
        public String fileName;
        public long size;
        public String sha256;
        public int fmt;
        /** base, creator-build, creator-recolor, converted, recolored */
        public String kind;
        // queued / processing
        public Integer position;
        public Integer etaSeconds;
        public Integer retryAfterMs;
        // failed
        public String error;
        public String message;

        public boolean isReady() {
            return READY.equals(state);
        }

        public boolean isPending() {
            return QUEUED.equals(state) || PROCESSING.equals(state);
        }

        public boolean isFailed() {
            return FAILED.equals(state);
        }
    }
}
