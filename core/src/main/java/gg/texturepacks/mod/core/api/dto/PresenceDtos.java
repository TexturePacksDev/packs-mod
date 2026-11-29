package gg.texturepacks.mod.core.api.dto;

import java.util.List;
import java.util.Map;

/** Presence (API.md "Presence"). */
public final class PresenceDtos {
    private PresenceDtos() {
    }

    /** Body of {@code POST /mod/v1/presence}. */
    public static class Request {
        public List<String> uuids;
        public PackRef pack;

        public Request(List<String> uuids, PackRef pack) {
            this.uuids = uuids;
            this.pack = pack;
        }
    }

    public static class PackRef {
        public String slug;

        public PackRef(String slug) {
            this.slug = slug;
        }
    }

    public static class Response {
        public int ttl = 300;
        public Map<String, User> users;
    }

    /** A visible Packs player. */
    public static class User {
        /** member, enthusiast, staff */
        public String t;
        /** profile colour name */
        public String c;
        public Pack pack;

        public boolean isEnthusiast() {
            return "enthusiast".equals(t);
        }
    }

    public static class Pack {
        public String slug;
        public String title;
        public String icon;
    }
}
