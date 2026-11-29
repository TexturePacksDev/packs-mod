package gg.texturepacks.mod.core.install;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import gg.texturepacks.mod.core.util.Io;
import gg.texturepacks.mod.core.util.Json;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * A parsed {@code pack.mcmeta}, tolerant of every shape packs use in the wild:
 * <ul>
 *   <li>{@code pack_format} as an integer, a numeric string, a float, or {@code [major, minor]};</li>
 *   <li>{@code supported_formats} as an integer, {@code [min, max]} or
 *       {@code {"min_inclusive": a, "max_inclusive": b}};</li>
 *   <li>{@code min_format} / {@code max_format} (1.21.9+) as an integer, {@code [major]} or
 *       {@code [major, minor]};</li>
 *   <li>{@code overlays.entries[]} with {@code directory} plus {@code formats} or min/max;</li>
 *   <li>{@code description} as a string or a text component (object or array).</li>
 * </ul>
 * The effective range is the union of everything the pack declares.
 */
public final class PackMeta {
    private static final long MAX_MCMETA_BYTES = 256 * 1024;

    /** An overlay folder and the formats it applies to. */
    public static final class Overlay {
        public final String directory;
        public final FormatRange range;

        Overlay(String directory, FormatRange range) {
            this.directory = directory;
            this.range = range;
        }
    }

    /** {@code pack_format} as written, or null. */
    public final PackVersion packFormat;
    /** Every format the pack declares support for, or null when it declares none. */
    public final FormatRange range;
    /** Plain text description without formatting codes, never null. */
    public final String description;
    public final List<Overlay> overlays;

    private PackMeta(PackVersion packFormat, FormatRange range, String description, List<Overlay> overlays) {
        this.packFormat = packFormat;
        this.range = range;
        this.description = description;
        this.overlays = Collections.unmodifiableList(overlays);
    }

    /** True when the pack declares support for the given game pack format. */
    public boolean supports(int gameFormat) {
        return range != null && range.contains(gameFormat);
    }

    /** The lowest declared format, the one converters treat as "made for". */
    public PackVersion baseFormat() {
        return packFormat != null ? packFormat : (range != null ? range.min : null);
    }

    /**
     * Parses pack.mcmeta text.
     *
     * @throws IllegalArgumentException when the text is not JSON or has no {@code pack} object
     */
    public static PackMeta parse(String text) {
        JsonElement root;
        try {
            root = Json.parseTreeLenient(text);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("pack.mcmeta is not JSON", e);
        }
        if (!root.isJsonObject()) throw new IllegalArgumentException("pack.mcmeta is not an object");
        JsonElement packElement = root.getAsJsonObject().get("pack");
        if (packElement == null || !packElement.isJsonObject()) throw new IllegalArgumentException("pack.mcmeta has no pack object");
        JsonObject pack = packElement.getAsJsonObject();

        PackVersion packFormat = version(pack.get("pack_format"));
        FormatRange range = packFormat == null ? null : FormatRange.exactly(packFormat);
        range = union(range, rangeOf(pack.get("supported_formats")));
        range = union(range, minMax(pack.get("min_format"), pack.get("max_format")));

        List<Overlay> overlays = new ArrayList<Overlay>();
        JsonElement overlaysElement = root.getAsJsonObject().get("overlays");
        if (overlaysElement != null && overlaysElement.isJsonObject()) {
            JsonElement entries = overlaysElement.getAsJsonObject().get("entries");
            if (entries != null && entries.isJsonArray()) {
                for (JsonElement e : entries.getAsJsonArray()) {
                    if (!e.isJsonObject()) continue;
                    JsonObject o = e.getAsJsonObject();
                    String dir = Json.string(o, "directory");
                    FormatRange r = union(rangeOf(o.get("formats")), minMax(o.get("min_format"), o.get("max_format")));
                    if (dir != null && r != null) overlays.add(new Overlay(dir, r));
                }
            }
        }
        return new PackMeta(packFormat, range, plainText(pack.get("description")), overlays);
    }

    /** Reads {@code pack.mcmeta} from the root of a zip. Returns null when it is missing or broken. */
    public static PackMeta read(File zip) throws IOException {
        ZipFile file = new ZipFile(zip);
        try {
            ZipEntry entry = file.getEntry("pack.mcmeta");
            if (entry == null || entry.isDirectory()) return null;
            InputStream in = file.getInputStream(entry);
            try {
                return parse(new String(Io.readAll(in, MAX_MCMETA_BYTES), Json.UTF8));
            } catch (IllegalArgumentException e) {
                return null;
            } finally {
                in.close();
            }
        } finally {
            file.close();
        }
    }

    // ------------------------------------------------------------------ shapes

    /** int, numeric string, float, [major], [major, minor]. */
    static PackVersion version(JsonElement e) {
        if (e == null || e.isJsonNull()) return null;
        if (e.isJsonPrimitive()) {
            Integer n = number(e.getAsJsonPrimitive());
            return n == null ? null : PackVersion.of(n);
        }
        if (e.isJsonArray()) {
            JsonArray a = e.getAsJsonArray();
            if (a.size() < 1 || a.size() > 2) return null;
            Integer major = a.get(0).isJsonPrimitive() ? number(a.get(0).getAsJsonPrimitive()) : null;
            if (major == null) return null;
            Integer minor = a.size() == 2 && a.get(1).isJsonPrimitive() ? number(a.get(1).getAsJsonPrimitive()) : Integer.valueOf(0);
            return new PackVersion(major, minor == null ? 0 : minor);
        }
        return null;
    }

    /** supported_formats / overlay formats: int, [min, max], {min_inclusive, max_inclusive}. */
    static FormatRange rangeOf(JsonElement e) {
        if (e == null || e.isJsonNull()) return null;
        if (e.isJsonPrimitive()) {
            Integer n = number(e.getAsJsonPrimitive());
            return n == null ? null : FormatRange.exactly(PackVersion.of(n));
        }
        if (e.isJsonArray()) {
            JsonArray a = e.getAsJsonArray();
            if (a.size() == 1) {
                PackVersion v = version(a.get(0));
                return v == null ? null : FormatRange.exactly(v);
            }
            if (a.size() == 2) {
                PackVersion lo = version(a.get(0));
                PackVersion hi = version(a.get(1));
                if (lo == null || hi == null) return null;
                return new FormatRange(lo, hi);
            }
            return null;
        }
        if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            PackVersion lo = version(o.get("min_inclusive"));
            PackVersion hi = version(o.get("max_inclusive"));
            if (lo == null && hi == null) return null;
            if (lo == null) lo = hi;
            if (hi == null) hi = lo;
            return new FormatRange(lo, hi);
        }
        return null;
    }

    static FormatRange minMax(JsonElement minE, JsonElement maxE) {
        PackVersion lo = version(minE);
        PackVersion hi = version(maxE);
        if (lo == null && hi == null) return null;
        if (lo == null) lo = hi;
        if (hi == null) hi = lo;
        return new FormatRange(lo, hi);
    }

    private static FormatRange union(FormatRange a, FormatRange b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.union(b);
    }

    private static Integer number(JsonPrimitive p) {
        try {
            double d;
            if (p.isNumber()) d = p.getAsDouble();
            else if (p.isString()) d = Double.parseDouble(p.getAsString().trim());
            else return null;
            if (Double.isNaN(d) || Double.isInfinite(d)) return null;
            if (d >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
            if (d <= Integer.MIN_VALUE) return Integer.MIN_VALUE;
            return (int) d;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Flattens a text component (string, object with text/extra/translate, array) to plain text. */
    static String plainText(JsonElement e) {
        StringBuilder sb = new StringBuilder();
        appendText(sb, e, 0);
        return stripFormatting(sb.toString()).trim();
    }

    private static void appendText(StringBuilder sb, JsonElement e, int depth) {
        if (e == null || e.isJsonNull() || depth > 16 || sb.length() > 4096) return;
        if (e.isJsonPrimitive()) {
            sb.append(e.getAsString());
        } else if (e.isJsonArray()) {
            for (JsonElement child : e.getAsJsonArray()) appendText(sb, child, depth + 1);
        } else if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("text")) appendText(sb, o.get("text"), depth + 1);
            else if (o.has("translate")) appendText(sb, o.get("translate"), depth + 1);
            if (o.has("extra")) appendText(sb, o.get("extra"), depth + 1);
        }
    }

    private static String stripFormatting(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '§' && i + 1 < s.length()) {
                i++;
                continue;
            }
            out.append(c);
        }
        return out.toString();
    }
}
