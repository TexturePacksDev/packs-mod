package gg.texturepacks.mod.core.images;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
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
        ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(data));
        if (input == null) throw new IOException("no image stream");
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
}
