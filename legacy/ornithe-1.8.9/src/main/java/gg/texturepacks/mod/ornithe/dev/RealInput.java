package gg.texturepacks.mod.ornithe.dev;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;

/**
 * Puts mouse and key events into LWJGL's own queue, so a test click takes the whole way a
 * player's click takes through the game and every other mod (dev only, stripped from releases).
 */
final class RealInput {
    private RealInput() {
    }

    /** Left click at a GUI position of a screen of that size. */
    static void click(int guiX, int guiY, int guiW, int guiH) throws Exception {
        // The centre of the GUI pixel; LWJGL counts y from the bottom.
        int x = (int) ((guiX + 0.5) * Display.getWidth() / guiW);
        int y = Display.getHeight() - 1 - (int) ((guiY + 0.5) * Display.getHeight() / guiH);
        mouse(-1, false, x, y);
        mouse(0, true, x, y);
        mouse(0, false, x, y);
    }

    private static void mouse(int button, boolean down, int x, int y) throws Exception {
        Object sdl = sdl(Mouse.class);
        if (sdl != null) {
            Method put = sdl.getClass().getDeclaredMethod("putMouseEvent", byte.class, boolean.class, double.class,
                    double.class, double.class, long.class);
            put.setAccessible(true);
            put.invoke(sdl, (byte) button, down, (double) x, (double) y, 0.0, System.nanoTime());
            return;
        }
        ByteBuffer b = buffer(Mouse.class);
        b.compact();
        b.put((byte) button).put((byte) (down ? 1 : 0)).putInt(x).putInt(y).putInt(0).putLong(System.nanoTime());
        b.flip();
    }

    static void key(int code, char c) throws Exception {
        Object sdl = sdl(Keyboard.class);
        for (int i = 0; i < 2; i++) {
            if (sdl != null) {
                Method put = sdl.getClass().getDeclaredMethod("putKeyboardEvent", int.class, byte.class, int.class,
                        long.class, boolean.class);
                put.setAccessible(true);
                put.invoke(sdl, code, (byte) (1 - i), i == 0 ? c : 0, System.nanoTime(), false);
                continue;
            }
            ByteBuffer b = buffer(Keyboard.class);
            b.compact();
            b.putInt(code).put((byte) (i == 0 ? 1 : 0)).putInt(i == 0 ? c : 0).putLong(System.nanoTime()).put((byte) 0);
            b.flip();
        }
    }

    /** The queue of Pylon (OneClient's LWJGL 2 on SDL), or null with the original LWJGL. */
    private static Object sdl(Class<?> owner) throws Exception {
        try {
            Field f = owner.getDeclaredField("SDL");
            f.setAccessible(true);
            return f.get(null);
        } catch (NoSuchFieldException e) {
            return null;
        }
    }

    private static ByteBuffer buffer(Class<?> owner) throws Exception {
        Field f = owner.getDeclaredField("readBuffer");
        f.setAccessible(true);
        return (ByteBuffer) f.get(null);
    }
}
