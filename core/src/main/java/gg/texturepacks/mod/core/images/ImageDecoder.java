package gg.texturepacks.mod.core.images;

import java.io.IOException;

/** Turns PNG or JPEG bytes into pixels. Called on decode worker threads only. */
public interface ImageDecoder {
    DecodedImage decode(byte[] data) throws IOException;
}
