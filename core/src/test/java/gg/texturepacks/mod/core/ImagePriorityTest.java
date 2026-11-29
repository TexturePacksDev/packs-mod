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
        final CountDownLatch release = new CountDownLatch(1);
        final List<String> order = Collections.synchronizedList(new ArrayList<String>());
        final byte[] png = png();
        Http transport = new Http() {
            @Override
            public HttpResponse send(HttpRequest request) throws IOException {
                order.add(request.url.substring(IMG.length()));
                try {
                    release.await(10, TimeUnit.SECONDS);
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
        // Four prefetches take the four net threads and wait; ten more queue behind them; then the
        // next screenshot is prefetched last.
        for (int i = 0; i < 4; i++) images.prefetch(IMG + "busy" + i + ".png");
        long deadline = System.currentTimeMillis() + 5000;
        while (order.size() < 4 && System.currentTimeMillis() < deadline) Thread.sleep(5);
        assertEquals(4, order.size(), "four fetches running");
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
        release.countDown();
        assertEquals(2, shown.get(10, TimeUnit.SECONDS).width);
        deadline = System.currentTimeMillis() + 5000;
        while (order.size() < 15 && System.currentTimeMillis() < deadline) Thread.sleep(5);
        Thread.sleep(100);
        assertEquals("next.png", order.get(4), "the visible image is the first fetch after the busy ones: " + order);
        int fetches = 0;
        for (String u : order) if (u.equals("next.png")) fetches++;
        assertEquals(1, fetches, "fetched once although it was queued twice: " + order);
        assertEquals(15, order.size(), "every prefetch still ran: " + order);
        assertTrue(images.pendingJobs() == 0 || order.size() == 15);
    }

    private static byte[] png() throws IOException {
        BufferedImage img = new BufferedImage(2, 1, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }
}
