package gg.texturepacks.mod.dev.walk;

import net.minecraft.client.Minecraft;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Real input for dev runs: calls the same methods of the game's {@code MouseHandler} and
 * {@code KeyboardHandler} that the window's event callbacks call (GLFW up to 26.2, SDL on 26.3),
 * so every button number and modifier goes through the game's own path. Found by name at run time
 * because their signatures changed between versions (1.21.9 wrapped buttons and keys in records,
 * 26.3 added the motion deltas). Client thread only. Development only.
 */
public final class RealInput {
    private static final int PRESS = 1;
    private static final int RELEASE = 0;

    private RealInput() {
    }

    /** The window handle the handlers compare against. */
    static long handle(Minecraft mc) {
        Object window = mc.getWindow();
        for (String name : new String[]{"handle", "getWindow"}) {
            try {
                Method m = window.getClass().getMethod(name);
                if (m.getReturnType() == long.class) return (Long) m.invoke(window);
            } catch (ReflectiveOperationException ignored) {
            }
        }
        throw new IllegalStateException("no window handle method");
    }

    /** Moves the pointer to window pixels {@code (x, y)}. */
    public static void move(Minecraft mc, double x, double y) {
        Object mouse = mc.mouseHandler;
        long h = handle(mc);
        Method five = find(mouse.getClass(), "onMove", long.class, double.class, double.class, double.class, double.class);
        if (five != null) {
            invoke(five, mouse, h, x, y, x - position(mouse, "xpos"), y - position(mouse, "ypos"));
            return;
        }
        invoke(need(mouse.getClass(), "onMove", long.class, double.class, double.class), mouse, h, x, y);
    }

    /** The pointer in window pixels, read from the field (26.4 dropped the getter). */
    private static double position(Object mouse, String name) {
        try {
            Field field = mouse.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.getDouble(mouse);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("no mouse position field " + name, e);
        }
    }

    /** Presses or releases the game's mouse button {@code button}. */
    public static void button(Minecraft mc, int button, boolean down) {
        Object mouse = mc.mouseHandler;
        long h = handle(mc);
        Class<?> info = classOrNull("net.minecraft.client.input.MouseButtonInfo");
        if (info != null) {
            Object event = construct(info, new Class<?>[]{int.class, int.class}, button, 0);
            invoke(need(mouse.getClass(), "onButton", long.class, info, int.class), mouse, h, event, down ? PRESS : RELEASE);
            return;
        }
        invoke(need(mouse.getClass(), "onPress", long.class, int.class, int.class, int.class), mouse, h, button, down ? PRESS : RELEASE, 0);
    }

    /** Presses or releases the key {@code key} (the game's own code for it). */
    public static void key(Minecraft mc, int key, boolean down) {
        Object keyboard = mc.keyboardHandler;
        long h = handle(mc);
        Class<?> keyEvent = classOrNull("net.minecraft.client.input.KeyEvent");
        if (keyEvent != null) {
            Object event;
            try {
                // 26.4 added the repeat flag.
                event = keyEvent.getConstructor(int.class, int.class, int.class, boolean.class)
                        .newInstance(key, secondKeyField(key), 0, false);
            } catch (ReflectiveOperationException e) {
                event = construct(keyEvent, new Class<?>[]{int.class, int.class, int.class}, key, secondKeyField(key), 0);
            }
            invoke(need(keyboard.getClass(), "keyPress", long.class, int.class, keyEvent), keyboard, h, down ? PRESS : RELEASE, event);
            return;
        }
        invoke(need(keyboard.getClass(), "keyPress", long.class, int.class, int.class, int.class, int.class), keyboard, h, key, 0,
                down ? PRESS : RELEASE, 0);
    }

    /** Sends one typed character. */
    public static void type(Minecraft mc, int codePoint) {
        Object keyboard = mc.keyboardHandler;
        long h = handle(mc);
        Class<?> charEvent = classOrNull("net.minecraft.client.input.CharacterEvent");
        if (charEvent != null) {
            Object event;
            try {
                event = charEvent.getConstructor(int.class).newInstance(codePoint);
            } catch (ReflectiveOperationException e) {
                event = construct(charEvent, new Class<?>[]{int.class, int.class}, codePoint, 0);
            }
            invoke(need(keyboard.getClass(), "charTyped", long.class, charEvent), keyboard, h, event);
            return;
        }
        invoke(need(keyboard.getClass(), "charTyped", long.class, int.class, int.class), keyboard, h, codePoint, 0);
    }

    /**
     * The key event's second number: SDL's key code for the scan code on 26.3 (as the game's own
     * SDL handler and Fabric's test input build it), the scan code (0, unknown) before.
     */
    private static int secondKeyField(int key) {
        Class<?> sdl = classOrNull("org.lwjgl.sdl.SDLKeyboard");
        if (sdl == null) return 0;
        try {
            Method m = sdl.getMethod("SDL_GetKeyFromScancode", int.class, short.class, boolean.class);
            return (Integer) m.invoke(null, key, (short) 0, false);
        } catch (ReflectiveOperationException e) {
            return 0;
        }
    }

    private static Class<?> classOrNull(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    private static Object construct(Class<?> type, Class<?>[] params, Object... args) {
        try {
            Constructor<?> c = type.getDeclaredConstructor(params);
            c.setAccessible(true);
            return c.newInstance(args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot build " + type.getName(), e);
        }
    }

    private static Method find(Class<?> type, String name, Class<?>... params) {
        try {
            Method m = type.getDeclaredMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    private static Method need(Class<?> type, String name, Class<?>... params) {
        Method m = find(type, name, params);
        if (m == null) throw new IllegalStateException("no " + type.getSimpleName() + "." + name + " with those parameters");
        return m;
    }

    private static void invoke(Method m, Object target, Object... args) {
        try {
            m.invoke(target, args);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw new IllegalStateException(cause);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
