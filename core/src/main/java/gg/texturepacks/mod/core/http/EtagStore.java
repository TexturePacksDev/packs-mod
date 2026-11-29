package gg.texturepacks.mod.core.http;

/** Stores the last good body of a URL with its ETag, for If-None-Match revalidation. */
public interface EtagStore {
    final class Entry {
        public final String etag;
        public final byte[] body;
        public final String contentType;
        /** When the body was last confirmed by the server (200 or 304), epoch millis. */
        public final long storedAt;

        public Entry(String etag, byte[] body, String contentType, long storedAt) {
            this.etag = etag;
            this.body = body;
            this.contentType = contentType;
            this.storedAt = storedAt;
        }
    }

    /** Returns the stored entry or null. May touch disk: never call on the render thread. */
    Entry get(String url);

    void put(String url, String etag, byte[] body, String contentType);

    /** Marks the entry as confirmed now (after a 304). */
    void touch(String url);

    /** A store that keeps nothing. */
    EtagStore NONE = new EtagStore() {
        @Override
        public Entry get(String url) {
            return null;
        }

        @Override
        public void put(String url, String etag, byte[] body, String contentType) {
        }

        @Override
        public void touch(String url) {
        }
    };
}
