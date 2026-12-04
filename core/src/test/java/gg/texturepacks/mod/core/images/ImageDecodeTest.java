package gg.texturepacks.mod.core.images;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.IndexColorModel;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImageDecodeTest {
    private static byte[] png(int w, int h, int argb) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) img.setRGB(x, y, argb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static BufferedImage patterned(int w, int h, int type, boolean withAlpha) {
        BufferedImage img = new BufferedImage(w, h, type);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int r = (x * 13 + y * 7) & 0xFF;
                int g = (x * 5 + y * 19 + 41) & 0xFF;
                int b = (x * 23 + y * 3 + 97) & 0xFF;
                int a = withAlpha ? ((x * 17 + y * 29) & 0xFF) : 0xFF;
                img.setRGB(x, y, (a << 24) | (r << 16) | (g << 8) | b);
            }
        }
        return img;
    }

    private static byte[] encode(BufferedImage img, String format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(img, format, out), "encoded as " + format);
        return out.toByteArray();
    }

    private static DecodedImage legacyDecode(byte[] data, boolean abgr) throws IOException {
        ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(data));
        try {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                BufferedImage image = reader.read(0, reader.getDefaultReadParam());
                int ow = image.getWidth();
                int oh = image.getHeight();
                int[] argb = image.getRGB(0, 0, ow, oh, null, 0, ow);
                DecodedImage decoded = new DecodedImage(ow, oh, argb);
                return abgr ? decoded.toAbgr() : decoded;
            } finally {
                reader.dispose();
            }
        } finally {
            input.close();
        }
    }

    @Test
    void textureOrderIsMadeOnTheDecodeThread() throws Exception {
        DecodedImage argb = new ImageIoDecoder().decode(png(2, 2, 0x80112233));
        assertEquals(0x80112233, argb.argb[0]);
        DecodedImage abgr = new ImageIoDecoder(true).decode(png(2, 2, 0x80112233));
        assertTrue(abgr.abgr);
        // Bytes R,G,B,A in memory on a little-endian machine: the int reads A B G R.
        assertEquals(0x80332211, abgr.argb[0]);
    }

    @Test
    void imagesWiderThanTheScreensUseAreSubsampled() throws Exception {
        DecodedImage wide = new ImageIoDecoder(true).decode(png(2600, 40, 0xFF00FF00));
        assertTrue(wide.width <= ImageIoDecoder.MAX_DECODED_SIDE, "width " + wide.width);
        assertEquals(wide.width * wide.height, wide.argb.length);
        DecodedImage normal = new ImageIoDecoder(true).decode(png(1280, 720, 0xFF000000));
        assertEquals(1280, normal.width);
        assertEquals(720, normal.height);
    }

    @Test
    void fastPathMatchesFallbackForAllSupportedBufferedImageTypes() {
        int[] types = new int[]{
                BufferedImage.TYPE_INT_RGB,
                BufferedImage.TYPE_INT_ARGB,
                BufferedImage.TYPE_INT_BGR,
                BufferedImage.TYPE_3BYTE_BGR,
                BufferedImage.TYPE_4BYTE_ABGR
        };
        for (int type : types) {
            boolean hasAlpha = type == BufferedImage.TYPE_INT_ARGB || type == BufferedImage.TYPE_4BYTE_ABGR;
            BufferedImage img = patterned(37, 29, type, hasAlpha);
            // Put non-0xFF garbage in the top byte of TYPE_INT_RGB and TYPE_INT_BGR to verify alpha is forced opaque.
            if (type == BufferedImage.TYPE_INT_RGB || type == BufferedImage.TYPE_INT_BGR) {
                int[] raw = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
                for (int i = 0; i < raw.length; i++) {
                    raw[i] = (raw[i] & 0x00FFFFFF) | ((i & 0xFF) << 24);
                }
            }
            for (boolean abgr : new boolean[]{false, true}) {
                int[] fast = ImageIoDecoder.extractPixelsFast(img, abgr);
                int[] fallback = ImageIoDecoder.extractPixelsFallback(img, abgr);
                assertNotNull(fast, "fast path expected for BufferedImage type " + type);
                assertArrayEquals(fallback, fast, "pixel mismatch for type " + type + ", abgr=" + abgr);
            }
        }
    }

    @Test
    void fastPathMatchesFallbackForEncodedPngIndexedPngAndJpeg() throws Exception {
        byte[] rgbPng = encode(patterned(64, 48, BufferedImage.TYPE_INT_RGB, false), "png");
        byte[] rgbaPng = encode(patterned(64, 48, BufferedImage.TYPE_INT_ARGB, true), "png");
        byte[] bgrPng = encode(patterned(64, 48, BufferedImage.TYPE_3BYTE_BGR, false), "png");
        byte[] abgrPng = encode(patterned(64, 48, BufferedImage.TYPE_4BYTE_ABGR, true), "png");
        byte[] jpeg = encode(patterned(64, 48, BufferedImage.TYPE_3BYTE_BGR, false), "jpg");

        // Indexed 8-bit PNG with custom palette + alpha.
        byte[] r = new byte[16];
        byte[] g = new byte[16];
        byte[] b = new byte[16];
        byte[] a = new byte[16];
        for (int i = 0; i < 16; i++) {
            r[i] = (byte) (i * 17);
            g[i] = (byte) ((15 - i) * 17);
            b[i] = (byte) ((i * 37) & 0xFF);
            a[i] = (byte) (i == 0 ? 0 : (i * 17));
        }
        IndexColorModel icm = new IndexColorModel(8, 16, r, g, b, a);
        BufferedImage indexedImg = new BufferedImage(32, 24, BufferedImage.TYPE_BYTE_INDEXED, icm);
        for (int y = 0; y < 24; y++) {
            for (int x = 0; x < 32; x++) {
                indexedImg.getRaster().setSample(x, y, 0, (x + y * 3) & 15);
            }
        }
        assertNull(ImageIoDecoder.extractPixelsFast(indexedImg, false), "indexed image uses fallback");
        byte[] indexedPng = encode(indexedImg, "png");

        // Grayscale PNG also falls back cleanly.
        BufferedImage grayImg = new BufferedImage(24, 16, BufferedImage.TYPE_BYTE_GRAY);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 24; x++) {
                grayImg.getRaster().setSample(x, y, 0, (x * 11 + y * 7) & 0xFF);
            }
        }
        assertNull(ImageIoDecoder.extractPixelsFast(grayImg, false), "gray image uses fallback");
        byte[] grayPng = encode(grayImg, "png");

        byte[][] samples = new byte[][]{rgbPng, rgbaPng, bgrPng, abgrPng, indexedPng, grayPng, jpeg};
        String[] names = new String[]{"rgbPng", "rgbaPng", "bgrPng", "abgrPng", "indexedPng", "grayPng", "jpeg"};

        ImageIoDecoder argbDecoder = new ImageIoDecoder(false);
        ImageIoDecoder abgrDecoder = new ImageIoDecoder(true);
        for (int i = 0; i < samples.length; i++) {
            for (boolean abgr : new boolean[]{false, true}) {
                DecodedImage expected = legacyDecode(samples[i], abgr);
                DecodedImage actual = (abgr ? abgrDecoder : argbDecoder).decode(samples[i]);
                assertEquals(expected.width, actual.width, names[i] + " width");
                assertEquals(expected.height, actual.height, names[i] + " height");
                assertEquals(abgr, actual.abgr, names[i] + " abgr flag");
                assertArrayEquals(expected.argb, actual.argb, names[i] + " pixels abgr=" + abgr);
            }
        }
    }

    @Test
    void decodeThroughputFastPathVsFallback() throws Exception {
        BufferedImage thumbSrc = patterned(480, 270, BufferedImage.TYPE_3BYTE_BGR, false);
        BufferedImage rgbaSrc = patterned(480, 270, BufferedImage.TYPE_4BYTE_ABGR, true);
        byte[] jpegBytes = encode(thumbSrc, "jpg");
        byte[] pngBytes = encode(rgbaSrc, "png");

        ImageIoDecoder fastDecoder = new ImageIoDecoder(true);
        // Warm up JIT.
        for (int i = 0; i < 15; i++) {
            fastDecoder.decode(jpegBytes);
            legacyDecode(jpegBytes, true);
            fastDecoder.decode(pngBytes);
            legacyDecode(pngBytes, true);
        }

        int iters = 40;
        long t0 = System.nanoTime();
        long sink1 = 0;
        for (int i = 0; i < iters; i++) {
            sink1 += legacyDecode(jpegBytes, true).argb[i];
            sink1 += legacyDecode(pngBytes, true).argb[i];
        }
        long legacyNs = System.nanoTime() - t0;

        long t1 = System.nanoTime();
        long sink2 = 0;
        for (int i = 0; i < iters; i++) {
            sink2 += fastDecoder.decode(jpegBytes).argb[i];
            sink2 += fastDecoder.decode(pngBytes).argb[i];
        }
        long fastNs = System.nanoTime() - t1;

        assertEquals(sink1, sink2);

        // Also measure pure pixel extraction (fast path vs getRGB + toAbgr) on 1280x720.
        BufferedImage hdBgr = patterned(1280, 720, BufferedImage.TYPE_3BYTE_BGR, false);
        BufferedImage hdAbgr = patterned(1280, 720, BufferedImage.TYPE_4BYTE_ABGR, true);
        for (int i = 0; i < 10; i++) {
            ImageIoDecoder.extractPixelsFast(hdBgr, true);
            ImageIoDecoder.extractPixelsFallback(hdBgr, true);
            ImageIoDecoder.extractPixelsFast(hdAbgr, true);
            ImageIoDecoder.extractPixelsFallback(hdAbgr, true);
        }
        int extractIters = 30;
        long e0 = System.nanoTime();
        long es1 = 0;
        for (int i = 0; i < extractIters; i++) {
            es1 += ImageIoDecoder.extractPixelsFallback(hdBgr, true)[i];
            es1 += ImageIoDecoder.extractPixelsFallback(hdAbgr, true)[i];
        }
        long fallbackExtractNs = System.nanoTime() - e0;

        long e1 = System.nanoTime();
        long es2 = 0;
        for (int i = 0; i < extractIters; i++) {
            es2 += ImageIoDecoder.extractPixelsFast(hdBgr, true)[i];
            es2 += ImageIoDecoder.extractPixelsFast(hdAbgr, true)[i];
        }
        long fastExtractNs = System.nanoTime() - e1;

        assertEquals(es1, es2);
        double decodeSpeedup = (double) legacyNs / Math.max(1L, fastNs);
        double extractSpeedup = (double) fallbackExtractNs / Math.max(1L, fastExtractNs);
        System.out.printf("ImageDecodeTest benchmark: full decode legacy=%.2f ms fast=%.2f ms (%.2fx); "
                        + "1280x720 pixel extract fallback=%.2f ms fast=%.2f ms (%.2fx)%n",
                legacyNs / 1e6, fastNs / 1e6, decodeSpeedup,
                fallbackExtractNs / 1e6, fastExtractNs / 1e6, extractSpeedup);
    }
}
