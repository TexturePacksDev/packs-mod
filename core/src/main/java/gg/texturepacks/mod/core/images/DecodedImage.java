package gg.texturepacks.mod.core.images;

/**
 * A decoded image, row major, non-premultiplied. The ints are ARGB, or ABGR when {@link #abgr}
 * (the byte order of an RGBA texture on a little-endian machine, made on the decode thread so
 * the render thread only copies memory).
 */
public final class DecodedImage {
    public final int width;
    public final int height;
    public final int[] argb;
    public final boolean abgr;

    public DecodedImage(int width, int height, int[] argb) {
        this(width, height, argb, false);
    }

    public DecodedImage(int width, int height, int[] pixels, boolean abgr) {
        if (pixels.length != width * height) throw new IllegalArgumentException("pixel count");
        this.width = width;
        this.height = height;
        this.argb = pixels;
        this.abgr = abgr;
    }

    /** The same pixels as ABGR ints, converted in place (call on a worker thread). */
    public DecodedImage toAbgr() {
        if (abgr) return this;
        int[] p = argb;
        for (int i = 0; i < p.length; i++) {
            int c = p[i];
            p[i] = (c & 0xFF00FF00) | ((c >>> 16) & 0xFF) | ((c & 0xFF) << 16);
        }
        return new DecodedImage(width, height, p, true);
    }

    public long bytes() {
        return (long) width * height * 4L;
    }
}
