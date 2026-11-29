package gg.texturepacks.mod.core.http;

import java.net.URI;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** An immutable HTTP request. Build with {@link #get(String)} or {@link #post(String, byte[], String)}. */
public final class HttpRequest {
    public final String method;
    public final String url;
    /** Header names are kept as given; lookups are case insensitive. */
    public final Map<String, String> headers;
    public final byte[] body;
    public final int connectTimeoutMs;
    public final int readTimeoutMs;
    /** When true the response body is handed out as a stream (downloads); otherwise it is buffered. */
    public final boolean stream;
    /** Revalidate with the ETag cache (public JSON reads). */
    public final boolean etag;
    /** The caller expects JSON; an HTML answer means a Cloudflare page. */
    public final boolean expectJson;
    /** Maximum buffered body size. */
    public final long maxBytes;

    private HttpRequest(Builder b) {
        this.method = b.method;
        this.url = b.url;
        this.headers = Collections.unmodifiableMap(new LinkedHashMap<String, String>(b.headers));
        this.body = b.body;
        this.connectTimeoutMs = b.connectTimeoutMs;
        this.readTimeoutMs = b.readTimeoutMs;
        this.stream = b.stream;
        this.etag = b.etag;
        this.expectJson = b.expectJson;
        this.maxBytes = b.maxBytes;
    }

    public static Builder get(String url) {
        return new Builder("GET", url);
    }

    public static Builder post(String url, byte[] body, String contentType) {
        return new Builder("POST", url).body(body, contentType);
    }

    public static Builder method(String method, String url) {
        return new Builder(method, url);
    }

    public String header(String name) {
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name)) return e.getValue();
        }
        return null;
    }

    /** Lower-case host of the URL, or an empty string. */
    public String host() {
        return hostOf(url);
    }

    public static String hostOf(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null ? "" : host.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    public Builder toBuilder() {
        Builder b = new Builder(method, url);
        b.headers.putAll(headers);
        b.body = body;
        b.connectTimeoutMs = connectTimeoutMs;
        b.readTimeoutMs = readTimeoutMs;
        b.stream = stream;
        b.etag = etag;
        b.expectJson = expectJson;
        b.maxBytes = maxBytes;
        return b;
    }

    @Override
    public String toString() {
        return method + " " + url;
    }

    public static final class Builder {
        private String method;
        private String url;
        private final Map<String, String> headers = new LinkedHashMap<String, String>();
        private byte[] body;
        private int connectTimeoutMs = 10_000;
        private int readTimeoutMs = 30_000;
        private boolean stream;
        private boolean etag;
        private boolean expectJson;
        private long maxBytes = 16L * 1024 * 1024;

        Builder(String method, String url) {
            this.method = method;
            this.url = url;
        }

        public Builder url(String url) {
            this.url = url;
            return this;
        }

        public Builder method(String method) {
            this.method = method;
            return this;
        }

        public Builder header(String name, String value) {
            // Replace case-insensitively.
            String existing = null;
            for (String key : headers.keySet()) {
                if (key.equalsIgnoreCase(name)) {
                    existing = key;
                    break;
                }
            }
            if (existing != null) headers.remove(existing);
            if (value != null) headers.put(name, value);
            return this;
        }

        public Builder removeHeader(String name) {
            return header(name, null);
        }

        public Builder body(byte[] body, String contentType) {
            this.body = body;
            if (contentType != null) header("Content-Type", contentType);
            return this;
        }

        public Builder timeouts(int connectMs, int readMs) {
            this.connectTimeoutMs = connectMs;
            this.readTimeoutMs = readMs;
            return this;
        }

        public Builder stream(boolean stream) {
            this.stream = stream;
            return this;
        }

        public Builder etag(boolean etag) {
            this.etag = etag;
            return this;
        }

        public Builder expectJson(boolean expectJson) {
            this.expectJson = expectJson;
            return this;
        }

        public Builder maxBytes(long maxBytes) {
            this.maxBytes = maxBytes;
            return this;
        }

        public HttpRequest build() {
            return new HttpRequest(this);
        }
    }
}
