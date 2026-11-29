package gg.texturepacks.mod.core.testutil;

import gg.texturepacks.mod.core.http.Http;
import gg.texturepacks.mod.core.http.HttpRequest;
import gg.texturepacks.mod.core.http.HttpResponse;
import gg.texturepacks.mod.core.util.Json;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** A scripted HTTP transport: a handler answers each request; every request is recorded. */
public final class FakeHttp implements Http {
    public interface Handler {
        HttpResponse handle(HttpRequest request) throws IOException;
    }

    public final List<HttpRequest> requests = Collections.synchronizedList(new ArrayList<HttpRequest>());
    public final AtomicInteger calls = new AtomicInteger();
    private volatile Handler handler;

    public FakeHttp(Handler handler) {
        this.handler = handler;
    }

    public void setHandler(Handler handler) {
        this.handler = handler;
    }

    @Override
    public HttpResponse send(HttpRequest request) throws IOException {
        calls.incrementAndGet();
        requests.add(request);
        HttpResponse r = handler.handle(request);
        if (request.stream && r.body != null && r.status < 300) {
            return new HttpResponse(r.status, r.headers, null, new ByteArrayInputStream(r.body), r.url, false);
        }
        return r;
    }

    public HttpRequest last() {
        return requests.get(requests.size() - 1);
    }

    public static HttpResponse json(int status, String body) {
        return json(status, body, null);
    }

    public static HttpResponse json(int status, String body, String etag) {
        Map<String, String> h = new LinkedHashMap<String, String>();
        h.put("Content-Type", "application/json");
        if (etag != null) h.put("ETag", etag);
        return HttpResponse.buffered(status, h, body.getBytes(Json.UTF8), "test");
    }

    public static HttpResponse bytes(int status, byte[] body, String contentType) {
        Map<String, String> h = new LinkedHashMap<String, String>();
        h.put("Content-Type", contentType);
        h.put("Content-Length", String.valueOf(body.length));
        return HttpResponse.buffered(status, h, body, "test");
    }

    public static HttpResponse withHeader(HttpResponse r, String name, String value) {
        Map<String, String> h = new LinkedHashMap<String, String>(r.headers);
        h.put(name, value);
        return new HttpResponse(r.status, h, r.body, r.stream, r.url, r.fromCache);
    }
}
