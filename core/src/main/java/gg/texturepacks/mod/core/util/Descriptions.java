package gg.texturepacks.mod.core.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A creator's pack description made fit for a small in-game box (P2): import notes never show
 * (the backend strips them too, this is the second line of defence for cached or older answers),
 * a first line that only repeats the pack title goes, clearly generic headings ("Updates", "Terms
 * of Use", "In This Pack") go, characters the game font cannot draw (emoji outside the basic
 * plane) go, and runs of blank lines become one. Lines the game cannot use go too: a bare link or
 * a short label with a link ("Release video: https://youtu.be/..."; a raw URL cannot be clicked
 * and only reads as noise), a lone signature ("-ausm") and a line that only names the creator
 * ("By SirAsia", shown on the creator line already). Everything else the creator wrote stays.
 * Pure Java, shared with 1.8.9.
 */
public final class Descriptions {
    /** Headings creators paste above a paragraph; removed only when they stand alone on a line. */
    private static final String[] HEADINGS = {
            "description", "about", "about this pack", "about the pack", "pack description", "info", "information",
            "updates", "update", "changelog", "terms of use", "terms", "tos", "credits", "in this pack", "features",
            "details", "overview", "notes", "links"
    };

    private Descriptions() {
    }

    /** Words a label in front of a link may have ("Release video:", "Source link:") and still go with it. */
    private static final int LINK_LABEL_WORDS = 4;
    /** Prefixes of a line that only names the creator ("By SirAsia", "Made by ausm"). */
    private static final String[] BY = {"", "by ", "made by ", "pack by ", "created by ", "edit by ", "edited by "};

    /** The cleaned text ("" when nothing creator-written is left). */
    public static String clean(String title, String text) {
        return clean(title, text, null);
    }

    /**
     * The cleaned text; {@code creators} are the names on the creator line, and a description line
     * that only repeats one of them ("deepsky", "By SirAsia") goes.
     */
    public static String clean(String title, String text, List<String> creators) {
        if (text == null || text.isEmpty()) return "";
        String[] raw = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        List<String> lines = new ArrayList<String>(raw.length);
        boolean skipImportBlock = false;
        for (String line : raw) {
            String l = drawable(line).trim();
            if (isImportNote(l)) {
                // The note's own lines follow it (Source, Message, Shared in ...) until a blank line.
                skipImportBlock = true;
                continue;
            }
            if (skipImportBlock) {
                if (l.isEmpty()) {
                    skipImportBlock = false;
                } else if (isImportDetail(l)) {
                    continue;
                } else {
                    skipImportBlock = false;
                }
            }
            if (isImportDetail(l) || isLinkLine(l) || isSignature(l) || namesCreator(l, creators)) continue;
            lines.add(l);
        }
        // A first line that only repeats the title.
        int first = firstNonEmpty(lines);
        if (first >= 0 && title != null && key(lines.get(first)).equals(key(title)) && hasTextAfter(lines, first)) {
            lines.remove(first);
        }
        // Generic headings standing alone on their line, right above text.
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            if (!l.isEmpty() && isHeading(l) && i + 1 < lines.size() && !lines.get(i + 1).isEmpty()
                    && (i == 0 || lines.get(i - 1).isEmpty())) {
                lines.remove(i);
                i--;
            }
        }
        StringBuilder out = new StringBuilder(text.length());
        boolean blank = false;
        for (String l : lines) {
            if (l.isEmpty()) {
                blank = out.length() > 0;
                continue;
            }
            if (out.length() > 0) out.append(blank ? "\n\n" : "\n");
            blank = false;
            out.append(l);
        }
        return out.toString();
    }

    /** The first paragraph of a cleaned text (up to its first blank line). */
    public static String firstParagraph(String cleaned) {
        if (cleaned == null) return "";
        int cut = cleaned.indexOf("\n\n");
        return cut < 0 ? cleaned : cleaned.substring(0, cut);
    }

    private static boolean isImportNote(String l) {
        String k = l.toLowerCase(Locale.ROOT);
        return k.startsWith("imported automatically") || k.contains("discord harvest");
    }

    private static boolean isImportDetail(String l) {
        String k = l.toLowerCase(Locale.ROOT);
        return k.contains("discord.com/channels/") || k.contains("mediafire.com")
                || k.startsWith("source:") && (k.contains("discord") || k.contains("mediafire"))
                || k.startsWith("message:") && k.contains("discord")
                || k.startsWith("shared in the packs discord");
    }

    /** A bare link, or a short label and a link ("Release video: https://youtu.be/x"). */
    static boolean isLinkLine(String l) {
        String k = l.toLowerCase(Locale.ROOT);
        int at = k.indexOf("http://");
        if (at < 0) at = k.indexOf("https://");
        if (at < 0 && k.startsWith("www.")) at = 0;
        if (at < 0) {
            int www = k.indexOf(" www.");
            if (www >= 0) at = www + 1;
        }
        if (at < 0) return false;
        int end = k.indexOf(' ', at);
        String after = end < 0 ? "" : k.substring(end).trim();
        if (!after.isEmpty()) return false; // a link inside a sentence stays
        String label = k.substring(0, at).trim();
        if (label.endsWith(":") || label.endsWith("-") || label.endsWith(">")) label = label.substring(0, label.length() - 1).trim();
        return label.isEmpty() || label.split("\\s+").length <= LINK_LABEL_WORDS;
    }

    /** A lone signature: a dash or tilde and one short word ("-ausm", "~ deepsky"). */
    static boolean isSignature(String l) {
        if (l.length() < 2 || l.length() > 26) return false;
        char c = l.charAt(0);
        if (c != '-' && c != '~' && c != '–' && c != '—') return false;
        String rest = l.substring(1).trim();
        return !rest.isEmpty() && rest.indexOf(' ') < 0 && Character.isLetterOrDigit(rest.charAt(0));
    }

    /** The line only names one of the creators, maybe after "by" ("deepsky", "By SirAsia"). */
    private static boolean namesCreator(String l, List<String> creators) {
        if (creators == null || creators.isEmpty() || l.length() > 40) return false;
        String k = key(l);
        if (k.isEmpty()) return false;
        for (String name : creators) {
            String n = name == null ? "" : key(name);
            if (n.isEmpty()) continue;
            for (String by : BY) {
                if (k.equals(by + n)) return true;
            }
        }
        return false;
    }

    private static boolean isHeading(String l) {
        String k = key(l);
        if (k.isEmpty() || k.length() > 24) return false;
        for (String h : HEADINGS) {
            if (k.equals(h)) return true;
        }
        return false;
    }

    /** Lower case letters, digits and single spaces only (for comparing titles and headings). */
    private static String key(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        boolean space = false;
        for (int i = 0; i < s.length(); i++) {
            char c = Character.toLowerCase(s.charAt(i));
            if (Character.isLetterOrDigit(c)) {
                if (space && sb.length() > 0) sb.append(' ');
                space = false;
                sb.append(c);
            } else {
                space = true;
            }
        }
        return sb.toString();
    }

    /** Drops characters outside the basic plane (emoji), variation selectors and joiners. */
    private static String drawable(String s) {
        StringBuilder sb = null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean drop = Character.isSurrogate(c) || (c >= 0xFE00 && c <= 0xFE0F) || c == 0x200D || c == 0x20E3;
            if (drop && sb == null) sb = new StringBuilder(s.length()).append(s, 0, i);
            else if (!drop && sb != null) sb.append(c);
        }
        return sb == null ? s : sb.toString();
    }

    private static int firstNonEmpty(List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            if (!lines.get(i).isEmpty()) return i;
        }
        return -1;
    }

    private static boolean hasTextAfter(List<String> lines, int index) {
        for (int i = index + 1; i < lines.size(); i++) {
            if (!lines.get(i).isEmpty()) return true;
        }
        return false;
    }
}
