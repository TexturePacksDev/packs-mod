package gg.texturepacks.mod.gui.compat;

import com.mojang.blaze3d.platform.NativeImage;
import gg.texturepacks.mod.core.images.DecodedImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;
//? if >=26.4 {
/*import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
*///?} else {
import net.minecraft.client.renderer.texture.DynamicTexture;
//?}
//? if >=26.3 {
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
//?} elif >=1.21.11 {
/*import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
*///?}
//? if >=1.21.5 {
import org.lwjgl.system.MemoryUtil;
import java.nio.IntBuffer;
//?}

/**
 * Version-specific GPU texture pixel upload and sampler/filter setup, keeping {@code Textures}
 * free of Minecraft version conditionals.
 */
public final class TexCompat {
    private TexCompat() {
    }

    /** Copies decoded pixels into a freshly allocated {@link NativeImage}. */
    public static NativeImage toNativeImage(DecodedImage image) {
        NativeImage pixels = new NativeImage(image.width, image.height, false);
        int[] argb = image.argb;
        //? if >=1.21.5 {
        IntBuffer buffer = MemoryUtil.memIntBuffer(pixels.getPointer(), image.width * image.height);
        if (image.abgr) {
            buffer.put(argb, 0, argb.length);
        } else {
            for (int i = 0; i < argb.length; i++) {
                int c = argb[i];
                buffer.put(i, (c & 0xFF00FF00) | ((c >>> 16) & 0xFF) | ((c & 0xFF) << 16));
            }
        }
        //?} elif >=1.21.2 {
        /*int w = image.width;
        for (int i = 0; i < argb.length; i++) {
            int c = argb[i];
            pixels.setPixel(i % w, i / w, image.abgr ? (c & 0xFF00FF00) | ((c >>> 16) & 0xFF) | ((c & 0xFF) << 16) : c);
        }
        *///?} else {
        /*int w = image.width;
        for (int i = 0; i < argb.length; i++) {
            int c = argb[i];
            pixels.setPixelRGBA(i % w, i / w, image.abgr ? c : (c & 0xFF00FF00) | ((c >>> 16) & 0xFF) | ((c & 0xFF) << 16));
        }
        *///?}
        return pixels;
    }

    /**
     * Uploads {@code pixels} as a texture named {@code id}, with the requested filter mode (smooth
     * photos vs crisp pixel art). Takes ownership of the pixels when it returns; the result
     * releases the texture again.
     */
    public static Runnable register(Identifier id, NativeImage pixels, boolean linear) {
        TextureManager textures = Minecraft.getInstance().getTextureManager();
        //? if >=26.4 {
        /*TextureResources resources = TextureResources.from2dImage(() -> "packs remote image", pixels,
                RenderSystem.getSamplerCache().getClampToEdge(linear ? FilterMode.LINEAR : FilterMode.NEAREST));
        try {
            textures.registerProvider(id, new ExternalTextureProvider(resources));
        } catch (RuntimeException e) {
            resources.close();
            throw e;
        }
        pixels.close(); // copied to the GPU
        return () -> {
            textures.release(id);
            resources.close();
        };
        *///?} else {
        textures.register(id, new FilteredTexture(pixels, linear));
        return () -> textures.release(id);
        //?}
    }

    //? if <26.4 {
    private static final class FilteredTexture extends DynamicTexture {
        FilteredTexture(NativeImage pixels, boolean linear) {
            //? if >=1.21.11 {
            super(() -> "packs remote image", pixels);
            this.sampler = RenderSystem.getSamplerCache().getClampToEdge(linear ? FilterMode.LINEAR : FilterMode.NEAREST);
            //?} elif >=1.21.5 {
            /*super(() -> "packs remote image", pixels);
            setFilter(linear, false);
            *///?} else {
            /*super(pixels);
            setFilter(linear, false);
            *///?}
        }
    }
    //?}
}
