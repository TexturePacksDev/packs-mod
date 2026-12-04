package gg.texturepacks.mod.core;

import gg.texturepacks.mod.core.cache.DiskCache;
import gg.texturepacks.mod.core.http.Http;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.http.HttpRequest;
import gg.texturepacks.mod.core.http.HttpResponse;
import gg.texturepacks.mod.core.images.DecodedImage;
import gg.texturepacks.mod.core.images.ImageIoDecoder;
import gg.texturepacks.mod.core.images.ImageService;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.core.testutil.ManualClock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Q1 gallery images: a picture that was queued as a prefetch and is then needed on screen (the
 * pack page's next screenshot, then clicked) jumps ahead of the other queued prefetches instead
 * of waiting behind all of them, and is fetched once.
 */
class ImagePriorityTest {
    private static final String IMG = "https://api.texturepacks.gg/mod/v1/img/480/published/1/";
    private final PacksExecutors executors = new PacksExecutors();

    @AfterEach
    void tearDown() {
        executors.shutdown();
    }

    @Test
    void aPrefetchThatBecomesVisibleJumpsTheQueue() throws Exception {
        final CountDownLatch releaseFirst = new CountDownLatch(1);
        final CountDownLatch releaseRest = new CountDownLatch(1);
        final List<String> order = Collections.synchronizedList(new ArrayList<String>());
        final byte[] png = png();
        Http transport = new Http() {
            @Override
            public HttpResponse send(HttpRequest request) throws IOException {
                String name = request.url.substring(IMG.length());
                order.add(name);
                try {
                    if ("busy0.png".equals(name)) {
                        releaseFirst.await(10, TimeUnit.SECONDS);
                    } else if (name.startsWith("busy")) {
                        releaseRest.await(10, TimeUnit.SECONDS);
                    }
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
                Map<String, String> h = new HashMap<String, String>();
                h.put("content-type", "image/png");
                return HttpResponse.buffered(200, h, png, request.url);
            }
        };
        ManualClock clock = new ManualClock();
        HttpPipeline http = new HttpPipeline(transport, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), null, clock);
        File cache = Files.createTempDirectory("imgprio").toFile();
        ImageService images = new ImageService(http, new DiskCache(cache, 1 << 20), new ImageIoDecoder(), executors,
                MainThread.DIRECT, clock, 1 << 20);
        // Eight prefetches take the eight net threads and wait; ten more queue behind them; then the
        // next screenshot is prefetched last.
        final int netThreads = 8;
        for (int i = 0; i < netThreads; i++) images.prefetch(IMG + "busy" + i + ".png");
        long deadline = System.currentTimeMillis() + 5000;
        while (order.size() < netThreads && System.currentTimeMillis() < deadline) Thread.sleep(5);
        assertEquals(netThreads, order.size(), "eight fetches running");
        for (int i = 0; i < 10; i++) images.prefetch(IMG + "queued" + i + ".png");
        images.prefetch(IMG + "next.png");
        // The player clicks it: now it is on screen.
        final CompletableFuture<DecodedImage> shown = new CompletableFuture<DecodedImage>();
        images.load(IMG + "next.png", PacksExecutors.PRIORITY_VISIBLE, new ImageService.Listener() {
            @Override
            public void onImage(String url, DecodedImage image) {
                shown.complete(image);
            }

            @Override
            public void onError(String url, Exception error) {
                shown.completeExceptionally(error);
            }
        });
        // Release one busy slot first so only one thread dequeues the highest-priority task.
        releaseFirst.countDown();
        assertEquals(2, shown.get(10, TimeUnit.SECONDS).width);
        assertEquals("next.png", order.get(netThreads), "the visible image is the first fetch after the busy ones: " + order);
        releaseRest.countDown();
        int expectedTotal = netThreads + 10 + 1;
        deadline = System.currentTimeMillis() + 5000;
        while (order.size() < expectedTotal && System.currentTimeMillis() < deadline) Thread.sleep(5);
        Thread.sleep(100);
        int fetches = 0;
        for (String u : order) if (u.equals("next.png")) fetches++;
        assertEquals(1, fetches, "fetched once although it was queued twice: " + order);
        assertEquals(expectedTotal, order.size(), "every prefetch still ran: " + order);
        assertTrue(images.pendingJobs() == 0 || order.size() == expectedTotal);
    }

    @Test
    void apiCallsNeverBlockBehindSaturatedImageDownloads() throws Exception {
        final CountDownLatch allNetStarted = new CountDownLatch(8);
        final CountDownLatch releaseNet = new CountDownLatch(1);
        for (int i = 0; i < 8; i++) {
            executors.net(PacksExecutors.PRIORITY_VISIBLE, new java.util.concurrent.Callable<Void>() {
                @Override
                public Void call() throws Exception {
                    allNetStarted.countDown();
                    releaseNet.await(10, TimeUnit.SECONDS);
                    return null;
                }
            });
        }
        assertTrue(allNetStarted.await(5, TimeUnit.SECONDS), "all 8 net threads should be busy");
        CompletableFuture<String> apiResult = executors.api(new java.util.concurrent.Callable<String>() {
            @Override
            public String call() {
                return "ok";
            }
        });
        try {
            assertEquals("ok", apiResult.get(2, TimeUnit.SECONDS), "API call must not wait on saturated net pool");
        } finally {
            releaseNet.countDown();
        }
    }

    private static byte[] png() throws IOException {
        BufferedImage img = new BufferedImage(2, 1, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }
}
