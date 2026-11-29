package gg.texturepacks.mod.core.http;

import gg.texturepacks.mod.core.util.Io;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link Http} over {@link HttpURLConnection}: HTTP/1.1 with the JDK's keep-alive pool. Works on
 * Java 8, so it is the transport for 1.8.9 and the fallback everywhere.
 */
public final class UrlConnectionHttp implements Http {
    private final SSLSocketFactory tls;

    /** HTTPS with the JVM's default trust store. */
    public UrlConnectionHttp() {
        this(null);
    }

    /**
     * HTTPS through {@code tls} for every connection this transport opens (and only those; the JVM
     * default stays untouched). 1.8.9 passes a factory that also trusts bundled roots, because the
     * old Java 8 the vanilla launcher ships lacks the Let's Encrypt roots. Null means the default.
     */
    public UrlConnectionHttp(SSLSocketFactory tls) {
        this.tls = tls;
    }

    @Override
    public HttpResponse send(HttpRequest request) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(request.url).openConnection();
        if (tls != null && c instanceof HttpsURLConnection) ((HttpsURLConnection) c).setSSLSocketFactory(tls);
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        c.setConnectTimeout(request.connectTimeoutMs);
        c.setReadTimeout(request.readTimeoutMs);
        c.setRequestMethod(request.method);
        for (Map.Entry<String, String> h : request.headers.entrySet()) {
            c.setRequestProperty(h.getKey(), h.getValue());
        }
        if (request.body != null) {
            c.setDoOutput(true);
            // Small JSON bodies stay buffered: in streaming mode HttpURLConnection hides the body
            // of a 401 (it cannot retry), and the error code inside it is what the UI needs.
            if (request.body.length > 64 * 1024) c.setFixedLengthStreamingMode(request.body.length);
            OutputStream out = c.getOutputStream();
            try {
                out.write(request.body);
            } finally {
                out.close();
            }
        }
        int status = c.getResponseCode();
        Map<String, String> headers = new LinkedHashMap<String, String>();
        for (Map.Entry<String, List<String>> e : c.getHeaderFields().entrySet()) {
            if (e.getKey() == null || e.getValue() == null || e.getValue().isEmpty()) continue;
            headers.put(e.getKey(), e.getValue().get(0));
        }
        InputStream in;
        try {
            in = status >= 400 ? c.getErrorStream() : c.getInputStream();
        } catch (IOException e) {
            in = c.getErrorStream();
        }
        if (in == null) {
            return HttpResponse.buffered(status, headers, new byte[0], request.url);
        }
        if (request.stream && status < 300) {
            return new HttpResponse(status, headers, null, new FilterInputStream(in) {
            }, request.url, false);
        }
        try {
            // Reading to the end and closing returns the socket to the keep-alive pool.
            byte[] body = Io.readAll(in, request.maxBytes);
            return HttpResponse.buffered(status, headers, body, request.url);
        } finally {
            Io.closeQuietly(in);
        }
    }
}
