package gg.texturepacks.mod.core.images;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImageDecodeTest {
    private static byte[] png(int w, int h, int argb) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) img.setRGB(x, y, argb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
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
}
