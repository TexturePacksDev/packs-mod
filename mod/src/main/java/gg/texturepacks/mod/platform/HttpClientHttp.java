package gg.texturepacks.mod.platform;

import gg.texturepacks.mod.core.http.Http;
import gg.texturepacks.mod.core.http.HttpRequest;
import gg.texturepacks.mod.core.http.HttpResponse;
import gg.texturepacks.mod.core.util.Io;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * {@link Http} over java.net.http (Java 11+): one shared client, HTTP/2 with ALPN, so dozens of
 * thumbnails share one connection. Redirects and decompression are left to the core pipeline.
 * <p>
 * Timeouts: java.net.http's request timeout only covers the response headers, so the whole
 * exchange is bounded here too. Waiting for headers is capped at connect plus read timeout (the
 * exchange is cancelled after that), and every body stream, buffered or streamed, has an idle
 * watchdog that closes it when no byte arrived for the read timeout. A stalled 3G connection or a
 * half-open socket therefore fails with {@link SocketTimeoutException} instead of parking a worker.
 */
public final class HttpClientHttp implements Http {
    /** Headers java.net.http sets itself and refuses from callers. */
    private static final Set<String> RESTRICTED = Set.of("connection", "content-length", "expect", "host", "upgrade");

    private volatile HttpClient client;
    private volatile ScheduledExecutorService watchdog;

    /** Builds nothing yet: the client (TLS context, selector thread) is created on the first request, off the render thread. */
    public HttpClientHttp() {
    }

    private HttpClient client() {
        HttpClient c = client;
        if (c != null) return c;
        synchronized (this) {
            if (client == null) {
                AtomicInteger counter = new AtomicInteger();
                ExecutorService executor = Executors.newCachedThreadPool(r -> {
                    Thread t = new Thread(r, "Packs-Http-" + counter.incrementAndGet());
                    t.setDaemon(true);
                    return t;
                });
                watchdog = Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread t = new Thread(r, "Packs-Http-Watchdog");
                    t.setDaemon(true);
                    return t;
                });
                client = HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_2)
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .connectTimeout(Duration.ofSeconds(10))
                        .executor(executor)
                        .build();
            }
            return client;
        }
    }

    @Override
    public HttpResponse send(HttpRequest request) throws IOException {
        int readTimeout = Math.max(1000, request.readTimeoutMs);
        java.net.http.HttpRequest.Builder b = java.net.http.HttpRequest.newBuilder(URI.create(request.url))
                .timeout(Duration.ofMillis(readTimeout));
        String contentType = null;
        for (Map.Entry<String, String> h : request.headers.entrySet()) {
            if (RESTRICTED.contains(h.getKey().toLowerCase(Locale.ROOT))) continue;
            b.header(h.getKey(), h.getValue());
            if (h.getKey().equalsIgnoreCase("Content-Type")) contentType = h.getValue();
        }
        java.net.http.HttpRequest.BodyPublisher body = request.body == null
                ? java.net.http.HttpRequest.BodyPublishers.noBody()
                : java.net.http.HttpRequest.BodyPublishers.ofByteArray(request.body);
        if (request.body != null && contentType == null) b.header("Content-Type", "application/octet-stream");
        b.method(request.method, body);

        HttpClient http = client();
        CompletableFuture<java.net.http.HttpResponse<InputStream>> exchange =
                http.sendAsync(b.build(), java.net.http.HttpResponse.BodyHandlers.ofInputStream());
        java.net.http.HttpResponse<InputStream> response;
        try {
            response = exchange.get(Math.max(1000, request.connectTimeoutMs) + (long) readTimeout, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            exchange.cancel(true);
            throw new SocketTimeoutException("no response headers within the timeout");
        } catch (InterruptedException e) {
            exchange.cancel(true);
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("interrupted");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException) throw (IOException) cause;
            throw new IOException(cause);
        }
        Map<String, String> headers = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : response.headers().map().entrySet()) {
            if (!e.getValue().isEmpty()) headers.put(e.getKey(), e.getValue().get(0));
        }
        int status = response.statusCode();
        InputStream in = new IdleTimeoutStream(response.body(), readTimeout, watchdog);
        if (request.stream && status < 300) {
            return new HttpResponse(status, headers, null, in, request.url, false);
        }
        try (InputStream closing = in) {
            byte[] bytes = Io.readAll(closing, request.maxBytes);
            return HttpResponse.buffered(status, headers, bytes, request.url);
        }
    }

    /**
     * Closes the wrapped body when no byte arrived for {@code idleMs}; the blocked read then fails
     * with a {@link SocketTimeoutException}. Checked once a second by the shared watchdog thread.
     */
    static final class IdleTimeoutStream extends FilterInputStream {
        private final long idleNanos;
        private final ScheduledFuture<?> check;
        private volatile long lastProgress = System.nanoTime();
        private volatile boolean timedOut;
        private volatile boolean closed;

        IdleTimeoutStream(InputStream in, long idleMs, ScheduledExecutorService watchdog) {
            super(in);
            this.idleNanos = TimeUnit.MILLISECONDS.toNanos(idleMs);
            this.check = watchdog.scheduleWithFixedDelay(this::checkIdle, 1, 1, TimeUnit.SECONDS);
        }

        private void checkIdle() {
            if (closed) {
                check.cancel(false);
                return;
            }
            if (System.nanoTime() - lastProgress > idleNanos) {
                timedOut = true;
                closeQuietly();
            }
        }

        @Override
        public int read() throws IOException {
            try {
                int b = super.read();
                lastProgress = System.nanoTime();
                return b;
            } catch (IOException e) {
                throw timedOut ? new SocketTimeoutException("body stalled") : e;
            }
        }

        @Override
        public int read(byte[] buffer, int off, int len) throws IOException {
            try {
                int n = super.read(buffer, off, len);
                lastProgress = System.nanoTime();
                return n;
            } catch (IOException e) {
                throw timedOut ? new SocketTimeoutException("body stalled") : e;
            }
        }

        private void closeQuietly() {
            try {
                close();
            } catch (IOException ignored) {
                // closing a cancelled body
            }
        }

        @Override
        public void close() throws IOException {
            closed = true;
            check.cancel(false);
            super.close();
        }
    }
}
