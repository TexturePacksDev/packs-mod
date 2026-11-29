package gg.texturepacks.mod.core.ui;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Site recolor swatches and hex color parsing, shared across all versions and loaders. */
public final class RecolorPalette {
    private static final Pattern HEX = Pattern.compile("#?([0-9a-fA-F]{6})");
    private static final Pattern LOWER_HEX = Pattern.compile("[0-9a-f]{6}");

    private RecolorPalette() {
    }

    /** Site colour names (packs-backend pack-colors.ts recolor targets) as RGB values, or null if unknown. */
    public static Integer siteRgb(String name) {
        if (name == null) return null;
        switch (name) {
            case "red": return 0xE0302A;
            case "orange": return 0xF07A1A;
            case "yellow": return 0xF2D22E;
            case "lime": return 0x7FDC2C;
            case "green": return 0x2A9D3C;
            case "cyan": return 0x2FD6E0;
            case "blue": return 0x2F5FE8;
            case "purple": return 0x8B3EE0;
            case "pink": return 0xF06CC0;
            case "brown": return 0x8A5A32;
            case "white": return 0xECECEC;
            case "gray": return 0x8A8A8A;
            case "black": return 0x2A2A2A;
            default: return null;
        }
    }

    /** Parses {@code "#2fd6e0"} or {@code "2fd6e0"} to six lower-case hex digits, or null. */
    public static String parseHex(String text) {
        if (text == null) return null;
        Matcher m = HEX.matcher(text.trim());
        return m.matches() ? m.group(1).toLowerCase(Locale.ROOT) : null;
    }

    public static boolean isHex(String color) {
        return color != null && LOWER_HEX.matcher(color).matches();
    }
}
