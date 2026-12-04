package gg.texturepacks.mod.gui.compat;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
//? if >=1.21.9 {
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;
//?}

/**
 * Key codes, key-category creation and KeyMapping matching across Minecraft versions (GLFW keys up
 * to 1.21.x, SDL scancodes on 26.x, KeyEvent on 1.21.9+), so feature code stays version-neutral.
 */
public final class Keys {
    public static final int LEFT = InputConstants.KEY_LEFT;
    public static final int RIGHT = InputConstants.KEY_RIGHT;
    public static final int UP = InputConstants.KEY_UP;
    public static final int DOWN = InputConstants.KEY_DOWN;
    public static final int ENTER = InputConstants.KEY_RETURN;
    public static final int NUMPAD_ENTER = InputConstants.KEY_NUMPADENTER;
    public static final int SPACE = InputConstants.KEY_SPACE;
    public static final int PAGE_UP = InputConstants.KEY_PAGEUP;
    public static final int PAGE_DOWN = InputConstants.KEY_PAGEDOWN;
    public static final int HOME = InputConstants.KEY_HOME;
    public static final int END = InputConstants.KEY_END;
    public static final int ESCAPE = InputConstants.KEY_ESCAPE;
    public static final int F = InputConstants.KEY_F;
    public static final int SLASH = InputConstants.KEY_SLASH;
    public static final int TAB = InputConstants.KEY_TAB;
    public static final int MOD_CONTROL = InputConstants.MOD_CONTROL;
    /**
     * The shift modifier bits: GLFW's 0x0001 up to 26.2 (InputConstants names it only from
     * 1.21.9), SDL's left and right shift (3) on 26.3.
     */
    //? if >=26.3 {
    public static final int MOD_SHIFT = InputConstants.MOD_SHIFT;
    //?} else {
    /*public static final int MOD_SHIFT = 0x0001;
    *///?}

    private Keys() {
    }

    public static InputConstants.Type keyboard() {
        //? if >=26.3 {
        return InputConstants.Type.KEYBOARD;
        //?} else {
        /*return InputConstants.Type.KEYSYM;
        *///?}
    }

    //? if >=1.21.9 {
    private static KeyMapping.Category category;

    /** The "Packs" key category (1.21.9+). */
    public static KeyMapping.Category category(String modId) {
        if (category == null) {
            Identifier id = Identifier.fromNamespaceAndPath(modId, "main");
            //? if neoforge {
            /*category = new KeyMapping.Category(id);
            *///?} else {
            category = KeyMapping.Category.register(id);
            //?}
        }
        return category;
    }
    //?} else {
    /*public static String category(String modId) {
        return "key.category." + modId + ".main";
    }
    *///?}

    /** Creates a KeyMapping in the mod's key category. */
    public static KeyMapping create(String translationKey, int defaultKey, String modId) {
        return new KeyMapping(translationKey, keyboard(), defaultKey, category(modId));
    }

    /** Matches a KeyMapping against either a 1.21.9+ KeyEvent or legacy (key, scancode) pair. */
    public static boolean matches(KeyMapping mapping, Object rawEvent, int key, int scancode) {
        if (mapping == null) return false;
        //? if >=1.21.9 {
        return rawEvent instanceof KeyEvent event && mapping.matches(event);
        //?} else {
        /*return mapping.matches(key, scancode);
        *///?}
    }

    public static boolean isActivate(int key) {
        return key == ENTER || key == NUMPAD_ENTER || key == SPACE;
    }

    public static boolean isConfirm(int key) {
        return key == ENTER || key == NUMPAD_ENTER;
    }

    /** 1 to 9 for the digit keys (top row or numpad), else -1. */
    public static int digit(int key) {
        if (key >= InputConstants.KEY_1 && key <= InputConstants.KEY_9) return key - InputConstants.KEY_1 + 1;
        if (key >= InputConstants.KEY_NUMPAD1 && key <= InputConstants.KEY_NUMPAD9) return key - InputConstants.KEY_NUMPAD1 + 1;
        return -1;
    }

    public static boolean ctrl(int modifiers) {
        return (modifiers & MOD_CONTROL) != 0;
    }
}
