package gg.texturepacks.mod.ornithe.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.images.DecodedImage;
import gg.texturepacks.mod.core.images.ImageService;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.texture.TextureUtil;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Remote images as GPU textures on Ornithe 1.8.9 (bounded upload budget + LRU eviction). */
public final class Tex {
    public static final int UPLOADS_PER_FRAME = 8;
    public static final long UPLOAD_BUDGET_NANOS = 2_500_000L;
    public static final int MAX_TEXTURES = 256;
    public static final long MAX_BYTES = 64L << 20;
    public static final int KEEP_ON_CLOSE = 96;
    private static final int STALE_REQUEST_FRAMES = 30;
    private static final long RETRY_MS = 15000L;
    private static final long FIRST_RETRY_MS = 2500L;
    public static final long FADE_MS = 90L;

    private static final Tex INSTANCE = new Tex();

    public static final class Image implements ImageService.Listener {
        public static final int LOADING = 1;
        public static final int READY = 2;
        public static final int FAILED = 3;

        public final String url;
        final boolean linear;
        int state;
        int glId;
        public int width;
        public int height;
        long bytes;
        long readyAt;
        long failedAt;
        long requestedAt;
        int failures;
        boolean gone;
        int lastFrame;
        ImageService.Request request;
        DecodedImage pending;

        Image(String url, boolean linear) {
            this.url = url;
            this.linear = linear;
        }

        public boolean ready() {
            return state == READY;
        }

        public boolean failed() {
            return state == FAILED;
        }

        public boolean gone() {
            return gone;
        }

        public long loadMillis() {
            return state == READY && requestedAt > 0 ? readyAt - requestedAt : -1;
        }

        public float alpha() {
            PacksCore core = OrnitheClient.coreOrNull();
            if (core != null && core.settings().reduceMotion) return 1f;
            long t = System.currentTimeMillis() - readyAt;
            return t >= FADE_MS ? 1f : Math.max(0.05f, t / (float) FADE_MS);
        }

        @Override
        public void onImage(String u, DecodedImage image) {
            request = null;
            if (state != LOADING) return;
            pending = image;
        }

        @Override
        public void onError(String u, Exception error) {
            request = null;
            state = FAILED;
            failedAt = System.currentTimeMillis();
            failures++;
            boolean repeat = "recently failed".equals(error.getMessage());
            if (repeat) failures--;
            boolean last = error instanceof ImageService.NotFound || error instanceof ImageService.BadImage;
            if (last && !gone) {
                gone = true;
                INSTANCE.noteGone(url);
            }
            if (!repeat && (last || failures == 1)) {
                Log.warn("Packs image failed: " + Log.redact(url) + " (" + error.getMessage() + ")");
            }
        }
    }

    private final Map<String, Image> images = new HashMap<String, Image>();
    private int frame;
    private int uploadsThisFrame;
    private long uploadNanosThisFrame;
    private long bytes;

    private Tex() {
    }

    public static Tex get() {
        return INSTANCE;
    }

    public void beginFrame() {
        frame++;
        uploadsThisFrame = 0;
        uploadNanosThisFrame = 0;
        if ((frame & 15) == 0) {
            for (Image img : images.values()) {
                if (img.state == Image.LOADING && frame - img.lastFrame > STALE_REQUEST_FRAMES) {
                    if (img.request != null) {
                        img.request.cancel();
                        img.request = null;
                    }
                    img.pending = null;
                    img.state = 0;
                }
            }
        }
    }

    public Image image(String url, boolean linear) {
        return image(url, linear, PacksExecutors.PRIORITY_VISIBLE);
    }

    public Image image(String url, boolean linear, int priority) {
        if (url == null) return null;
        Image img = images.get(url);
        if (img == null) {
            img = new Image(url, linear);
            images.put(url, img);
        }
        img.lastFrame = frame;
        if (img.state == 0 || (img.state == Image.FAILED && !img.gone && System.currentTimeMillis() - img.failedAt > retryDelay(img.failures))) {
            PacksCore core = OrnitheClient.coreOrNull();
            if (core != null) {
                if (img.requestedAt == 0) img.requestedAt = System.currentTimeMillis();
                DecodedImage cached = core.images().peek(url);
                if (cached != null) {
                    img.pending = cached;
                    img.state = Image.LOADING;
                    upload(img);
                } else {
                    img.state = Image.LOADING;
                    img.request = core.images().load(url, priority, img);
                }
            }
        }
        if (img.state == Image.LOADING && img.pending != null) upload(img);
        return img;
    }

    static long retryDelay(int failures) {
        if (failures <= 1) return FIRST_RETRY_MS;
        if (failures == 2) return 2 * FIRST_RETRY_MS;
        if (failures == 3) return 4 * FIRST_RETRY_MS;
        return RETRY_MS;
    }

    public Image peek(String url) {
        Image img = url == null ? null : images.get(url);
        if (img != null) {
            img.lastFrame = frame;
            if (img.state == Image.LOADING && img.pending != null) upload(img);
        }
        return img;
    }

    public void prefetch(String url) {
        PacksCore core = OrnitheClient.coreOrNull();
        if (core != null && url != null && !images.containsKey(url)) core.images().prefetch(url);
    }

    private void upload(Image img) {
        if (uploadsThisFrame >= UPLOADS_PER_FRAME || uploadNanosThisFrame >= UPLOAD_BUDGET_NANOS) return;
        long start = System.nanoTime();
        DecodedImage d = img.pending;
        img.pending = null;
        if (d.argb == null || d.argb.length < d.width * d.height || d.width <= 0 || d.height <= 0) {
            img.state = Image.FAILED;
            img.failedAt = System.currentTimeMillis();
            if (!img.gone) noteGone(img.url);
            img.gone = true;
            return;
        }
        int id = TextureUtil.genTextures();
        TextureUtil.prepare(id, d.width, d.height);
        TextureUtil.uploadTexture(id, d.argb, d.width, d.height);
        GlStateManager.bindTexture(id);
        int filter = img.linear ? GL11.GL_LINEAR : GL11.GL_NEAREST;
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        img.glId = id;
        img.width = d.width;
        img.height = d.height;
        img.bytes = (long) d.width * d.height * 4L;
        img.readyAt = System.currentTimeMillis();
        img.state = Image.READY;
        bytes += img.bytes;
        uploadsThisFrame++;
        uploadNanosThisFrame += System.nanoTime() - start;
        evict();
    }

    public boolean draw(Image img, int x, int y, int w, int h) {
        if (img == null || !img.ready()) return false;
        Ui.image(img.glId, x, y, w, h, img.width, img.height, img.alpha());
        return true;
    }

    public boolean drawTile(Image img, int index, int count, int x, int y, int w, int h) {
        if (img == null || !img.ready() || count <= 0) return false;
        int tw = img.width / count;
        if (tw <= 0) return false;
        Ui.image(img.glId, x, y, w, h, index * tw, 0, tw, img.height, img.width, img.height, img.alpha());
        return true;
    }

    private void evict() {
        int count = 0;
        for (Image i : images.values()) if (i.state == Image.READY) count++;
        if (count <= MAX_TEXTURES && bytes <= MAX_BYTES) return;
        List<Image> ready = new ArrayList<Image>();
        for (Image i : images.values()) if (i.state == Image.READY && i.lastFrame != frame) ready.add(i);
        Collections.sort(ready, new Comparator<Image>() {
            @Override
            public int compare(Image a, Image b) {
                return a.lastFrame - b.lastFrame;
            }
        });
        for (Image i : ready) {
            if (count <= MAX_TEXTURES && bytes <= MAX_BYTES) break;
            release(i);
            count--;
        }
    }

    private void release(Image i) {
        if (i.glId != 0) {
            TextureUtil.deleteTextures(i.glId);
            i.glId = 0;
            bytes -= i.bytes;
        }
        i.state = 0;
        i.pending = null;
        images.remove(i.url);
        if (i.request != null) i.request.cancel();
    }

    public void trim(int keep) {
        List<Image> all = new ArrayList<Image>(images.values());
        Collections.sort(all, new Comparator<Image>() {
            @Override
            public int compare(Image a, Image b) {
                return b.lastFrame - a.lastFrame;
            }
        });
        int kept = 0;
        for (Image i : all) {
            if (i.state == Image.READY && kept < keep) {
                kept++;
                continue;
            }
            release(i);
        }
    }

    private final List<String> goneUrls = new ArrayList<String>();

    private void noteGone(String url) {
        if (goneUrls.size() < 50) goneUrls.add(url);
    }

    public List<String> goneUrls() {
        return new ArrayList<String>(goneUrls);
    }

    public int live() {
        int n = 0;
        for (Image i : images.values()) if (i.state == Image.READY) n++;
        return n;
    }
}
