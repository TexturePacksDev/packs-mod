package gg.texturepacks.mod.core.util;

/** Text from the server, made safe to draw with the game's font. */
public final class Texts {
    private Texts() {
    }

    /**
     * {@code s} without Minecraft formatting codes: a section sign and the letter after it. The
     * game's font reads them in any string, so a title starting with section sign 6 would be drawn
     * gold (gold is only for Pack Enthusiasts) and section sign k would scramble it. Null stays null.
     */
    public static String plain(String s) {
        if (s == null || s.indexOf('§') < 0) return s;
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '§') {
                i++; // the code letter goes too
                continue;
            }
            out.append(c);
        }
        return out.toString();
    }
}
