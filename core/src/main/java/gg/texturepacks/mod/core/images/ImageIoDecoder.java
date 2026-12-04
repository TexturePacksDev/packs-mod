package gg.texturepacks.mod.core.images;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentSampleModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.image.SampleModel;
import java.awt.image.SinglePixelPackedSampleModel;
import java.awt.image.WritableRaster;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;

/**
 * PNG and JPEG decoding with the JDK's ImageIO (no native code, Java 8). Rejects images whose
 * header claims more than {@link #MAX_PIXELS} pixels before decoding them (decompression bombs).
 */
public final class ImageIoDecoder implements ImageDecoder {
    public static final int MAX_SIDE = 4096;
    public static final long MAX_PIXELS = 4096L * 4096L;
    /** The API never sends wider images; anything wider is read at half or less (subsampled). */
    public static final int MAX_DECODED_SIDE = 1280;

    static {
        ImageIO.setUseCache(false);
    }

    private final boolean abgr;

    /** ARGB output (tests, tools). */
    public ImageIoDecoder() {
        this(false);
    }

    /** @param abgr produce texture byte order on the decode thread (the game's uploads) */
    public ImageIoDecoder(boolean abgr) {
        this.abgr = abgr;
    }

    @Override
    public DecodedImage decode(byte[] data) throws IOException {
        ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(data));
        try {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("unsupported image format");
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int w = reader.getWidth(0);
                int h = reader.getHeight(0);
                if (w <= 0 || h <= 0 || w > MAX_SIDE || h > MAX_SIDE || (long) w * h > MAX_PIXELS) {
                    throw new IOException("image too large: " + w + "x" + h);
                }
                // Wider than any image the screens draw: read every 2nd (3rd ...) pixel, so the
                // memory and the later upload stay small.
                int step = 1;
                while (Math.max(w, h) / step > MAX_DECODED_SIDE) step++;
                javax.imageio.ImageReadParam param = reader.getDefaultReadParam();
                if (step > 1) param.setSourceSubsampling(step, step, 0, 0);
                BufferedImage image = reader.read(0, param);
                int ow = image.getWidth();
                int oh = image.getHeight();
                int[] pixels = extractPixels(image, abgr);
                return new DecodedImage(ow, oh, pixels, abgr);
            } finally {
                reader.dispose();
            }
        } finally {
            input.close();
        }
    }

    static int[] extractPixels(BufferedImage image, boolean abgr) {
        int[] fast = extractPixelsFast(image, abgr);
        return fast != null ? fast : extractPixelsFallback(image, abgr);
    }

    static int[] extractPixelsFast(BufferedImage image, boolean abgr) {
        int type = image.getType();
        if (type == BufferedImage.TYPE_CUSTOM) return null;
        if (!image.getColorModel().getColorSpace().isCS_sRGB()) return null;
        WritableRaster raster = image.getRaster();
        if (raster.getMinX() != 0 || raster.getMinY() != 0
                || raster.getSampleModelTranslateX() != 0 || raster.getSampleModelTranslateY() != 0) {
            return null;
        }
        DataBuffer db = raster.getDataBuffer();
        if (db.getNumBanks() != 1) return null;
        int w = image.getWidth();
        int h = image.getHeight();
        int baseOffset = db.getOffset();
        SampleModel sm = raster.getSampleModel();

        switch (type) {
            case BufferedImage.TYPE_3BYTE_BGR: {
                if (!(db instanceof DataBufferByte) || !(sm instanceof ComponentSampleModel)) return null;
                ComponentSampleModel csm = (ComponentSampleModel) sm;
                if (csm.getNumBands() != 3 || csm.getPixelStride() != 3) return null;
                int[] banks = csm.getBankIndices();
                int[] offs = csm.getBandOffsets();
                if (banks.length != 3 || banks[0] != 0 || banks[1] != 0 || banks[2] != 0) return null;
                if (offs.length != 3 || offs[0] != 2 || offs[1] != 1 || offs[2] != 0) return null;
                int stride = csm.getScanlineStride();
                byte[] src = ((DataBufferByte) db).getData();
                if (h > 0 && (long) baseOffset + (long) (h - 1) * stride + (long) w * 3L > src.length) return null;
                int[] out = new int[w * h];
                if (!abgr) {
                    for (int y = 0; y < h; y++) {
                        int s = baseOffset + y * stride;
                        int d = y * w;
                        int dEnd = d + w;
                        while (d < dEnd) {
                            int b = src[s] & 0xFF;
                            int g = src[s + 1] & 0xFF;
                            int r = src[s + 2] & 0xFF;
                            out[d++] = 0xFF000000 | (r << 16) | (g << 8) | b;
                            s += 3;
                        }
                    }
                } else {
                    for (int y = 0; y < h; y++) {
                        int s = baseOffset + y * stride;
                        int d = y * w;
                        int dEnd = d + w;
                        while (d < dEnd) {
                            int b = src[s] & 0xFF;
                            int g = src[s + 1] & 0xFF;
                            int r = src[s + 2] & 0xFF;
                            out[d++] = 0xFF000000 | (b << 16) | (g << 8) | r;
                            s += 3;
                        }
                    }
                }
                return out;
            }
            case BufferedImage.TYPE_4BYTE_ABGR: {
                if (image.isAlphaPremultiplied() || !(db instanceof DataBufferByte) || !(sm instanceof ComponentSampleModel)) {
                    return null;
                }
                ComponentSampleModel csm = (ComponentSampleModel) sm;
                if (csm.getNumBands() != 4 || csm.getPixelStride() != 4) return null;
                int[] banks = csm.getBankIndices();
                int[] offs = csm.getBandOffsets();
                if (banks.length != 4 || banks[0] != 0 || banks[1] != 0 || banks[2] != 0 || banks[3] != 0) return null;
                if (offs.length != 4 || offs[0] != 3 || offs[1] != 2 || offs[2] != 1 || offs[3] != 0) return null;
                int stride = csm.getScanlineStride();
                byte[] src = ((DataBufferByte) db).getData();
                if (h > 0 && (long) baseOffset + (long) (h - 1) * stride + (long) w * 4L > src.length) return null;
                int[] out = new int[w * h];
                if (!abgr) {
                    for (int y = 0; y < h; y++) {
                        int s = baseOffset + y * stride;
                        int d = y * w;
                        int dEnd = d + w;
                        while (d < dEnd) {
                            int a = src[s] & 0xFF;
                            int b = src[s + 1] & 0xFF;
                            int g = src[s + 2] & 0xFF;
                            int r = src[s + 3] & 0xFF;
                            out[d++] = (a << 24) | (r << 16) | (g << 8) | b;
                            s += 4;
                        }
                    }
                } else {
                    for (int y = 0; y < h; y++) {
                        int s = baseOffset + y * stride;
                        int d = y * w;
                        int dEnd = d + w;
                        while (d < dEnd) {
                            int a = src[s] & 0xFF;
                            int b = src[s + 1] & 0xFF;
                            int g = src[s + 2] & 0xFF;
                            int r = src[s + 3] & 0xFF;
                            out[d++] = (a << 24) | (b << 16) | (g << 8) | r;
                            s += 4;
                        }
                    }
                }
                return out;
            }
            case BufferedImage.TYPE_INT_ARGB: {
                if (image.isAlphaPremultiplied() || !(db instanceof DataBufferInt) || !(sm instanceof SinglePixelPackedSampleModel)) {
                    return null;
                }
                int stride = ((SinglePixelPackedSampleModel) sm).getScanlineStride();
                int[] src = ((DataBufferInt) db).getData();
                if (h > 0 && (long) baseOffset + (long) (h - 1) * stride + w > src.length) return null;
                int[] out = new int[w * h];
                if (!abgr) {
                    if (stride == w) {
                        System.arraycopy(src, baseOffset, out, 0, w * h);
                    } else {
                        for (int y = 0; y < h; y++) {
                            System.arraycopy(src, baseOffset + y * stride, out, y * w, w);
                        }
                    }
                } else {
                    for (int y = 0; y < h; y++) {
                        int s = baseOffset + y * stride;
                        int d = y * w;
                        int dEnd = d + w;
                        while (d < dEnd) {
                            int c = src[s++];
                            out[d++] = (c & 0xFF00FF00) | ((c >>> 16) & 0xFF) | ((c & 0xFF) << 16);
                        }
                    }
                }
                return out;
            }
            case BufferedImage.TYPE_INT_RGB: {
                if (!(db instanceof DataBufferInt) || !(sm instanceof SinglePixelPackedSampleModel)) return null;
                int stride = ((SinglePixelPackedSampleModel) sm).getScanlineStride();
                int[] src = ((DataBufferInt) db).getData();
                if (h > 0 && (long) baseOffset + (long) (h - 1) * stride + w > src.length) return null;
                int[] out = new int[w * h];
                if (!abgr) {
                    for (int y = 0; y < h; y++) {
                        int s = baseOffset + y * stride;
                        int d = y * w;
                        int dEnd = d + w;
                        while (d < dEnd) {
                            out[d++] = 0xFF000000 | src[s++];
                        }
                    }
                } else {
                    for (int y = 0; y < h; y++) {
                        int s = baseOffset + y * stride;
                        int d = y * w;
                        int dEnd = d + w;
                        while (d < dEnd) {
                            int c = src[s++];
                            out[d++] = 0xFF000000 | ((c & 0xFF) << 16) | (c & 0x0000FF00) | ((c >>> 16) & 0xFF);
                        }
                    }
                }
                return out;
            }
            case BufferedImage.TYPE_INT_BGR: {
                if (!(db instanceof DataBufferInt) || !(sm instanceof SinglePixelPackedSampleModel)) return null;
                int stride = ((SinglePixelPackedSampleModel) sm).getScanlineStride();
                int[] src = ((DataBufferInt) db).getData();
                if (h > 0 && (long) baseOffset + (long) (h - 1) * stride + w > src.length) return null;
                int[] out = new int[w * h];
                if (!abgr) {
                    for (int y = 0; y < h; y++) {
                        int s = baseOffset + y * stride;
                        int d = y * w;
                        int dEnd = d + w;
                        while (d < dEnd) {
                            int c = src[s++];
                            out[d++] = 0xFF000000 | ((c & 0xFF) << 16) | (c & 0x0000FF00) | ((c >>> 16) & 0xFF);
                        }
                    }
                } else {
                    for (int y = 0; y < h; y++) {
                        int s = baseOffset + y * stride;
                        int d = y * w;
                        int dEnd = d + w;
                        while (d < dEnd) {
                            out[d++] = 0xFF000000 | src[s++];
                        }
                    }
                }
                return out;
            }
            default:
                return null;
        }
    }

    static int[] extractPixelsFallback(BufferedImage image, boolean abgr) {
        int ow = image.getWidth();
        int oh = image.getHeight();
        int[] pixels = image.getRGB(0, 0, ow, oh, null, 0, ow);
        if (abgr) {
            for (int i = 0; i < pixels.length; i++) {
                int c = pixels[i];
                pixels[i] = (c & 0xFF00FF00) | ((c >>> 16) & 0xFF) | ((c & 0xFF) << 16);
            }
        }
        return pixels;
    }
}
