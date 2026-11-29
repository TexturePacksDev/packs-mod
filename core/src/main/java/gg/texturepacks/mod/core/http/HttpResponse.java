package gg.texturepacks.mod.core.http;

import gg.texturepacks.mod.core.util.Io;
import gg.texturepacks.mod.core.util.Json;

import java.io.Closeable;
import java.io.InputStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * An HTTP response. Header names are lower case. Either {@link #body} (buffered) or
 * {@link #stream} (streamed downloads, caller closes) is set.
 */
public final class HttpResponse implements Closeable {
    public final int status;
    public final Map<String, String> headers;
    public final byte[] body;
    public final InputStream stream;
    public final String url;
    /** True when the body came from the local ETag cache (after a 304 or offline fallback). */
    public final boolean fromCache;

    public HttpResponse(int status, Map<String, String> headers, byte[] body, InputStream stream, String url, boolean fromCache) {
        this.status = status;
        Map<String, String> lower = new LinkedHashMap<String, String>();
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getKey() != null) lower.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
            }
        }
        this.headers = Collections.unmodifiableMap(lower);
        this.body = body;
        this.stream = stream;
        this.url = url;
        this.fromCache = fromCache;
    }

    public static HttpResponse buffered(int status, Map<String, String> headers, byte[] body, String url) {
        return new HttpResponse(status, headers, body, null, url, false);
    }

    public String header(String name) {
        return headers.get(name.toLowerCase(Locale.ROOT));
    }

    public boolean ok() {
        return status >= 200 && status < 300;
    }

    public boolean isRedirect() {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    public String contentType() {
        String type = header("content-type");
        return type == null ? "" : type.toLowerCase(Locale.ROOT);
    }

    public String text() {
        return body == null ? "" : new String(body, Json.UTF8);
    }

    public HttpResponse withBody(byte[] newBody, Map<String, String> newHeaders, boolean cached) {
        return new HttpResponse(status, newHeaders == null ? headers : newHeaders, newBody, null, url, cached);
    }

    public HttpResponse withStatus(int newStatus, boolean cached) {
        return new HttpResponse(newStatus, headers, body, stream, url, cached);
    }

    @Override
    public void close() {
        Io.closeQuietly(stream);
    }
}
