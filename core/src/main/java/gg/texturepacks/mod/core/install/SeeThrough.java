package gg.texturepacks.mod.core.install;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import gg.texturepacks.mod.core.util.Io;
import gg.texturepacks.mod.core.util.Json;
import gg.texturepacks.mod.core.util.Log;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The see-through ("x-ray") check: does a pack make normally solid blocks see-through? Some
 * servers ban such packs, so the mod asks once before applying one. Two ways a resource pack can
 * do it, and the check looks for both:
 * <ul>
 *   <li><b>Models</b> (every version): the pack replaces the blockstate of a normally solid block
 *   ({@code blockstates/stone.json}), the block model it uses ({@code models/block/stone.json}) or
 *   a template that model builds on ({@code models/block/cube_all.json}) so that the block ends up
 *   with a model that has no elements, has no full cube, or leaves faces of its cube out; or it
 *   points the block at a vanilla model that is not a full cube (water, barrier, cross, slab). The
 *   game still treats the block as solid, so it hides its neighbours' faces and the player looks
 *   through it into caves.</li>
 *   <li><b>Texture alpha</b> (only where the game picks a block's render layer from its texture,
 *   26.1 and newer: {@code ChunkSectionLayer.byTransparency}): more than a quarter of a solid
 *   block texture's pixels have alpha below 128. Older versions draw solid blocks in the solid
 *   layer, which ignores alpha, so there a clear stone texture shows as dark stone, not x-ray.</li>
 * </ul>
 * "Normally solid" comes from {@code solid-blocks.txt}, made by {@code scripts/solid_blocks.py}
 * from the client jars (opaque full-cube blocks, their models and their textures), together with
 * the shape of every other vanilla block model and the parent chains of the solid models.
 * <p>
 * Minecraft 1.8 reads models more strictly ({@link #check(File, boolean, boolean)} with
 * {@code legacyModels}): a model needs either elements or a parent, never both and never neither,
 * every element needs at least one face, and a parent that does not exist becomes the missing
 * model. Each of those breaks the model, and the game draws the missing model, an opaque
 * purple-and-black cube: not see-through. 1.8.9 has no empty vanilla templates either
 * ({@code block/block} and the like do not exist there).
 * <p>
 * Cheap by design (worker thread only): the zip's directory is read, then a few small JSON files
 * and, for alpha, the textures x-ray packs target first at a reduced size, at most
 * {@link #MAX_FILES} files and within {@link #BUDGET_MS}. Answers are cached per file.
 */
public final class SeeThrough {
    public static final double SHARE = 0.25;
    public static final int ALPHA = 128;
    static final int MAX_FILES = 48;
    static final long BUDGET_MS = 150;
    private static final long MAX_ENTRY_BYTES = 8L * 1024 * 1024;
    private static final long MAX_JSON_BYTES = 256L * 1024;
    private static final int MAX_PARENTS = 16;
    /** Decoded at most about this many pixels on a side (subsampled). */
    private static final int SAMPLE_SIDE = 32;
    /** The blocks and textures x-ray packs go for, checked first. */
    private static final String[] FIRST = {
            "stone", "deepslate", "dirt", "netherrack", "grass_block_top", "andesite", "diorite", "granite", "tuff",
            "cobblestone", "cobbled_deepslate", "gravel", "sand", "sandstone", "bedrock", "end_stone", "blackstone",
            "basalt_side", "soul_sand", "soul_soil", "calcite", "dripstone_block", "terracotta", "red_sand",
            "smooth_basalt", "coal_ore", "iron_ore", "deepslate_iron_ore", "diamond_ore", "deepslate_diamond_ore",
            "oak_planks", "oak_log", "spruce_planks", "clay", "packed_ice", "obsidian", "mud", "moss_block",
    };
    /** Vanilla template models that are a full cube with six faces (the pack may build on them). */
    private static final Set<String> CUBE_TEMPLATES = new HashSet<String>(java.util.Arrays.asList(
            "block/cube", "block/cube_all", "block/cube_column", "block/cube_column_horizontal", "block/cube_bottom_top",
            "block/cube_top", "block/cube_mirrored", "block/cube_mirrored_all", "block/cube_directional",
            "block/cube_column_mirrored", "block/cube_north_west_mirrored_all", "block/cube_column_uv_locked_x",
            "block/cube_column_uv_locked_y", "block/cube_column_uv_locked_z", "block/cube_bottom_top_inner_faces",
            "block/orientable", "block/orientable_vertical", "block/orientable_with_bottom", "block/template_glazed_terracotta",
            "block/template_single_face", "block/cube_all_inner_faces"));
    /** Vanilla models with no elements: a chain that ends here without elements draws nothing. */
    private static final Set<String> EMPTY_TEMPLATES = new HashSet<String>(java.util.Arrays.asList(
            "block/block", "block/thin_block", "block/air"));

    /** What the check found. */
    public static final class Report {
        /** Files (models, blockstates, textures) the pack replaces that were looked at. */
        public final int checked;
        /** Vanilla names of solid blocks or textures the pack makes see-through (at most three). */
        public final List<String> seeThrough;

        Report(int checked, List<String> seeThrough) {
            this.checked = checked;
            this.seeThrough = Collections.unmodifiableList(seeThrough);
        }

        public boolean flagged() {
            return !seeThrough.isEmpty();
        }
    }

    /** The vanilla lists: solid textures, models and blocks (names without "block/"). */
    private static final class Lists {
        final Set<String> textures = new HashSet<String>();
        final Set<String> models = new HashSet<String>();
        final Set<String> blocks = new HashSet<String>();
        /** Vanilla block models that draw nothing (no elements in the chain: water, barrier, light). */
        final Set<String> empty = new HashSet<String>();
        /** Vanilla block models without a full six-faced cube (cross, slab, stairs ...). */
        final Set<String> partial = new HashSet<String>();
        /** Vanilla parents in the chains of the solid models (child to parent, both without "block/"). */
        final Map<String, String> parents = new HashMap<String, String>();
    }

    /** Model verdicts. */
    enum Shape { FULL, SEE_THROUGH, UNKNOWN }

    private static volatile Lists lists;
    private static final Map<String, Report> CACHE = Collections.synchronizedMap(new LinkedHashMap<String, Report>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Report> eldest) {
            return size() > 64;
        }
    });

    private SeeThrough() {
    }

    private static Lists lists() {
        Lists l = lists;
        if (l != null) return l;
        l = new Lists();
        InputStream in = SeeThrough.class.getResourceAsStream("solid-blocks.txt");
        if (in != null) {
            try {
                BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
                Set<String> into = l.textures;
                boolean parents = false;
                String line;
                while ((line = r.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    if (line.startsWith("[")) {
                        parents = line.equals("[parents]");
                        if (line.equals("[textures]")) into = l.textures;
                        else if (line.equals("[models]")) into = l.models;
                        else if (line.equals("[blocks]")) into = l.blocks;
                        else if (line.equals("[empty]")) into = l.empty;
                        else if (line.equals("[partial]")) into = l.partial;
                        else into = new HashSet<String>(); // a section this version does not know
                    } else if (parents) {
                        int space = line.indexOf(' ');
                        if (space > 0) l.parents.put(line.substring(0, space), line.substring(space + 1).trim());
                    } else {
                        into.add(line);
                    }
                }
            } catch (IOException e) {
                Log.warn("solid block list unreadable: " + e);
            } finally {
                Io.closeQuietly(in);
            }
        }
        lists = l;
        return l;
    }

    /** The vanilla list of normally solid block textures (names without "block/"). */
    public static Set<String> solidTextures() {
        return Collections.unmodifiableSet(lists().textures);
    }

    /** The vanilla list of normally solid blocks (blockstate names). */
    public static Set<String> solidBlocks() {
        return Collections.unmodifiableSet(lists().blocks);
    }

    /** Checks models and texture alpha (tests; the game passes whether alpha counts on its version). */
    public static Report check(File pack) {
        return check(pack, true);
    }

    /** Checks with the model rules of 1.9 and newer. */
    public static Report check(File pack, boolean textureAlpha) {
        return check(pack, textureAlpha, false);
    }

    private static String cacheKey(File pack, boolean textureAlpha, boolean legacyModels) {
        return pack.getAbsolutePath() + "|" + pack.length() + "|" + pack.lastModified() + "|" + textureAlpha + "|" + legacyModels;
    }

    /** Stores a report computed during install verification so later checks hit memory directly. */
    static void cache(File pack, boolean textureAlpha, boolean legacyModels, Report report) {
        if (pack == null || report == null) return;
        CACHE.put(cacheKey(pack, textureAlpha, legacyModels), report);
    }

    /**
     * Checks a pack zip or folder (worker threads only). Unreadable packs are not flagged.
     *
     * @param textureAlpha the game picks render layers from texture alpha (26.1 and newer), so a
     *                     clear solid texture is see-through there
     * @param legacyModels the game reads models with the 1.8 rules (see the class comment)
     */
    public static Report check(File pack, boolean textureAlpha, boolean legacyModels) {
        String key = cacheKey(pack, textureAlpha, legacyModels);
        Report cached = CACHE.get(key);
        if (cached != null) return cached;
        Report report;
        Source source = null;
        try {
            source = pack.isDirectory() ? new FolderSource(pack) : new ZipSource(pack, textureAlpha);
            report = check(source, textureAlpha, legacyModels);
        } catch (IOException e) {
            Log.debug("see-through check skipped: " + e);
            report = new Report(0, new ArrayList<String>());
        } catch (RuntimeException e) {
            Log.debug("see-through check failed: " + e);
            report = new Report(0, new ArrayList<String>());
        } finally {
            if (source != null) source.close();
        }
        CACHE.put(key, report);
        return report;
    }

    /**
     * Checks an already-open zip whose relevant entries were collected during {@link ZipCheck}:
     * avoids opening the zip or scanning its central directory a second time.
     */
    static Report check(ZipFile zip, ZipCollector collected, boolean textureAlpha, boolean legacyModels) {
        try {
            return check(new CollectedZipSource(zip, collected), textureAlpha, legacyModels);
        } catch (IOException e) {
            Log.debug("see-through check skipped: " + e);
            return new Report(0, new ArrayList<String>());
        } catch (RuntimeException e) {
            Log.debug("see-through check failed: " + e);
            return new Report(0, new ArrayList<String>());
        }
    }

    // ------------------------------------------------------------------ the check

    private static Report check(Source src, boolean textureAlpha, boolean legacyModels) throws IOException {
        Lists l = lists();
        Map<String, String> blockstates = src.blockstates();
        Map<String, String> textures = src.textures();
        if (blockstates == null || textures == null) {
            blockstates = new HashMap<String, String>();
            textures = new HashMap<String, String>();
            for (String path : src.paths()) {
                String p = path.replace('\\', '/').toLowerCase(Locale.ROOT);
                if (p.startsWith("/")) p = p.substring(1);
                String state = under(p, "assets/minecraft/blockstates/", ".json");
                if (state != null && l.blocks.contains(state)) blockstates.put(state, path);
                if (textureAlpha) {
                    String tex = textureNameNormalized(p);
                    if (tex != null && l.textures.contains(tex) && !textures.containsKey(tex)) textures.put(tex, path);
                }
            }
        }
        long deadline = System.nanoTime() + BUDGET_MS * 1_000_000L;
        List<String> flagged = new ArrayList<String>(3);
        int[] checked = {0};
        Map<String, Shape> shapes = new HashMap<String, Shape>();

        // 1. Blockstates of solid blocks: every model they name must still be a full cube.
        for (String block : order(blockstates.keySet())) {
            if (done(checked, flagged, deadline)) break;
            checked[0]++;
            JsonObject state = json(src, blockstates.get(block));
            if (state == null) continue;
            for (String model : modelRefs(state)) {
                if (shape(src, model, shapes, checked, legacyModels) == Shape.SEE_THROUGH) {
                    flagged.add(block);
                    break;
                }
            }
        }
        // 2. Solid blocks whose vanilla blockstate stays: their own model, or a template in its
        //    vanilla parent chain (cube_all, cube_column, cube ...), replaced by one that is not a cube.
        //    Skip entirely when the pack replaces no vanilla block models at all.
        if (src.hasMinecraftBlockModels()) {
            for (String model : order(l.models)) {
                if (done(checked, flagged, deadline)) break;
                if (flagged.contains(model) || blockstates.containsKey(model)) continue;
                if (!chainReplaced(src, model, l)) continue;
                if (shape(src, "minecraft:block/" + model, shapes, checked, legacyModels) == Shape.SEE_THROUGH) flagged.add(model);
            }
        }
        // 3. Texture alpha, where the game draws a clear texture see-through.
        if (textureAlpha) {
            for (String name : order(textures.keySet())) {
                if (done(checked, flagged, deadline)) break;
                if (flagged.contains(name)) continue;
                checked[0]++;
                byte[] png = src.read(textures.get(name), MAX_ENTRY_BYTES);
                if (png != null && seeThrough(png)) flagged.add(name);
            }
        }
        return new Report(checked[0], flagged);
    }

    /** True when the pack replaces this vanilla model or a model in its vanilla parent chain. */
    private static boolean chainReplaced(Source src, String model, Lists l) throws IOException {
        String current = model;
        for (int depth = 0; depth < MAX_PARENTS && current != null; depth++) {
            if (src.find("assets/minecraft/models/block/" + current + ".json") != null) return true;
            current = l.parents.get(current);
        }
        return false;
    }

    private static boolean done(int[] checked, List<String> flagged, long deadline) {
        return checked[0] >= MAX_FILES || flagged.size() >= 3 || System.nanoTime() > deadline;
    }

    /**
     * The shape a model draws: FULL (a full cube with six faces), SEE_THROUGH (no elements, or no
     * full six-faced cube among them) or UNKNOWN (a vanilla model we cannot judge: never flagged).
     */
    static Shape shape(Source src, String ref, Map<String, Shape> memo, int[] checked) throws IOException {
        return shape(src, ref, memo, checked, false);
    }

    /**
     * @param legacy 1.8 model rules: a broken model (neither or both of elements and parent, an
     *               element without faces, a parent that does not exist) is the missing model, a
     *               full opaque cube
     */
    static Shape shape(Source src, String ref, Map<String, Shape> memo, int[] checked, boolean legacy) throws IOException {
        String name = normalize(ref);
        if (name == null) return Shape.UNKNOWN;
        Shape known = memo.get(name);
        if (known != null) return known;
        Shape result = Shape.UNKNOWN;
        String current = name;
        Set<String> seen = new HashSet<String>();
        for (int depth = 0; depth < MAX_PARENTS && current != null && seen.add(current); depth++) {
            String path = modelPath(current);
            String entry = path == null ? null : src.find(path);
            if (entry == null) {
                // Not in the pack: a vanilla model (or a missing one, which the game draws as a cube).
                String plain = current.startsWith("minecraft:") ? current.substring("minecraft:".length()) : null;
                if (plain == null) break;
                Lists l = lists();
                String block = plain.startsWith("block/") ? plain.substring(6) : null;
                String parent = block == null ? null : l.parents.get(block);
                if (parent != null) {
                    // A vanilla child without elements of its own (stone, then cube_all, then cube):
                    // follow the vanilla chain, the pack may replace a template further up.
                    current = "minecraft:block/" + parent;
                    continue;
                }
                if (CUBE_TEMPLATES.contains(plain) || (block != null && l.models.contains(block))) {
                    result = Shape.FULL;
                } else if ((!legacy && EMPTY_TEMPLATES.contains(plain)) || (block != null && ((!legacy && l.empty.contains(block)) || l.partial.contains(block)))) {
                    // Vanilla water, barrier or light draw nothing; cross, slab or stairs no full cube.
                    // (1.8 has no vanilla model without elements: such a model would be refused there.)
                    result = Shape.SEE_THROUGH;
                }
                break;
            }
            checked[0]++;
            JsonObject model = json(src, entry);
            if (model == null) break; // unreadable: the game falls back to the missing model
            if (legacy) {
                Shape broken = legacyBroken(model);
                if (broken != null) {
                    result = broken;
                    break;
                }
            }
            JsonElement elements = model.get("elements");
            if (elements != null) {
                result = elements.isJsonArray() && hasFullCube(elements.getAsJsonArray()) ? Shape.FULL : Shape.SEE_THROUGH;
                break;
            }
            JsonElement parent = model.get("parent");
            if (parent == null || !parent.isJsonPrimitive()) {
                result = Shape.SEE_THROUGH; // no elements anywhere in the chain: nothing is drawn
                break;
            }
            String p = parent.getAsString();
            if (p.startsWith("builtin/")) break;
            current = normalize(p);
        }
        memo.put(name, result);
        return result;
    }

    /**
     * 1.8 rules: FULL when the game would refuse this model file and draw the missing model (an
     * opaque cube), else null. {@code ModelBlock.Deserializer} wants either non-empty elements or a
     * parent, and {@code BlockPart.Deserializer} at least one face per element.
     */
    static Shape legacyBroken(JsonObject model) {
        JsonElement elements = model.get("elements");
        JsonElement parent = model.get("parent");
        boolean hasElements = elements != null && elements.isJsonArray() && elements.getAsJsonArray().size() > 0;
        boolean hasParent = parent != null && parent.isJsonPrimitive() && !parent.getAsString().trim().isEmpty();
        if (hasElements == hasParent) return Shape.FULL;
        if (hasElements) {
            for (JsonElement e : elements.getAsJsonArray()) {
                if (!e.isJsonObject()) return Shape.FULL;
                JsonElement faces = e.getAsJsonObject().get("faces");
                if (faces == null || !faces.isJsonObject() || faces.getAsJsonObject().entrySet().isEmpty()) return Shape.FULL;
            }
        }
        return null;
    }

    /** True when one element spans the whole block and has all six faces. */
    static boolean hasFullCube(JsonArray elements) {
        for (JsonElement e : elements) {
            if (!e.isJsonObject()) continue;
            JsonObject el = e.getAsJsonObject();
            if (!covers(el.get("from"), false) || !covers(el.get("to"), true)) continue;
            JsonElement faces = el.get("faces");
            if (faces == null || !faces.isJsonObject()) continue;
            JsonObject f = faces.getAsJsonObject();
            if (f.has("down") && f.has("up") && f.has("north") && f.has("south") && f.has("west") && f.has("east")) return true;
        }
        return false;
    }

    /** {@code from} at or below 0 on every axis, or {@code to} at or above 16 (3D models may stick out). */
    private static boolean covers(JsonElement v, boolean upper) {
        if (v == null || !v.isJsonArray() || v.getAsJsonArray().size() != 3) return false;
        for (JsonElement c : v.getAsJsonArray()) {
            try {
                float f = c.getAsFloat();
                if (upper ? f < 15.99f : f > 0.01f) return false;
            } catch (RuntimeException ex) {
                return false;
            }
        }
        return true;
    }

    /** The models a blockstate names (variants, including weighted lists, and multipart). */
    static List<String> modelRefs(JsonObject state) {
        List<String> out = new ArrayList<String>();
        JsonElement variants = state.get("variants");
        if (variants != null && variants.isJsonObject()) {
            for (Map.Entry<String, JsonElement> v : variants.getAsJsonObject().entrySet()) take(v.getValue(), out);
        }
        JsonElement multipart = state.get("multipart");
        if (multipart != null && multipart.isJsonArray()) {
            for (JsonElement part : multipart.getAsJsonArray()) {
                if (part.isJsonObject()) take(part.getAsJsonObject().get("apply"), out);
            }
        }
        return out;
    }

    private static void take(JsonElement v, List<String> out) {
        if (v == null) return;
        if (v.isJsonArray()) {
            for (JsonElement x : v.getAsJsonArray()) take(x, out);
        } else if (v.isJsonObject()) {
            JsonElement m = v.getAsJsonObject().get("model");
            if (m != null && m.isJsonPrimitive() && out.size() < 64) out.add(m.getAsString());
        }
    }

    /** {@code "stone"}, {@code "block/stone"}, {@code "minecraft:block/stone"} to {@code "minecraft:block/stone"}. */
    static String normalize(String ref) {
        if (ref == null) return null;
        String r = ref.trim().toLowerCase(Locale.ROOT);
        if (r.isEmpty() || r.indexOf("..") >= 0) return null;
        int colon = r.indexOf(':');
        String ns = colon < 0 ? "minecraft" : r.substring(0, colon);
        String path = colon < 0 ? r : r.substring(colon + 1);
        if (path.indexOf('/') < 0) path = "block/" + path; // 1.8 style blockstates name models without the folder
        return ns + ":" + path;
    }

    private static String modelPath(String normalized) {
        int colon = normalized.indexOf(':');
        if (colon <= 0) return null;
        return "assets/" + normalized.substring(0, colon) + "/models/" + normalized.substring(colon + 1) + ".json";
    }

    private static String under(String p, String folder, String ext) {
        if (!p.startsWith(folder) || !p.endsWith(ext)) return null;
        String rest = p.substring(folder.length(), p.length() - ext.length());
        return rest.isEmpty() || rest.indexOf('/') >= 0 ? null : rest;
    }

    private static JsonObject json(Source src, String entry) throws IOException {
        byte[] bytes = src.read(entry, MAX_JSON_BYTES);
        if (bytes == null) return null;
        try {
            JsonElement e = Json.parseTreeLenient(new String(bytes, Json.UTF8));
            return e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The vanilla texture name of a zip path in the block texture folders, or null. */
    static String textureName(String path) {
        String p = path.replace('\\', '/').toLowerCase(Locale.ROOT);
        if (p.startsWith("/")) p = p.substring(1);
        return textureNameNormalized(p);
    }

    private static String textureNameNormalized(String p) {
        String name = under(p, "assets/minecraft/textures/block/", ".png");
        return name != null ? name : under(p, "assets/minecraft/textures/blocks/", ".png");
    }

    /** The x-ray targets first, then the rest in name order. */
    private static List<String> order(Set<String> names) {
        List<String> out = new ArrayList<String>(names.size());
        Set<String> rest = new TreeSet<String>(names);
        for (String f : FIRST) {
            if (rest.remove(f)) out.add(f);
        }
        out.addAll(rest);
        return out;
    }

    /**
     * Fast PNG header check: color types 0 (greyscale), 2 (RGB) and 3 (indexed) carry no alpha
     * channel unless a {@code tRNS} chunk appears before the first {@code IDAT} chunk (PNG spec).
     * Returns true only when the bytes are a valid PNG guaranteed to be fully opaque, avoiding
     * full ImageIO decoding. Any alpha color type, {@code tRNS} chunk or unexpected layout returns
     * false and falls back to ImageIO.
     */
    static boolean isOpaquePngHeader(byte[] png) {
        if (png == null || png.length < 33) return false;
        if (png[0] != (byte) 0x89 || png[1] != 'P' || png[2] != 'N' || png[3] != 'G'
                || png[4] != 0x0D || png[5] != 0x0A || png[6] != 0x1A || png[7] != 0x0A) return false;
        if (png[8] != 0 || png[9] != 0 || png[10] != 0 || png[11] != 13) return false;
        if (png[12] != 'I' || png[13] != 'H' || png[14] != 'D' || png[15] != 'R') return false;
        int colorType = png[25] & 0xFF;
        if (colorType != 0 && colorType != 2 && colorType != 3) return false;
        int pos = 33;
        while (pos + 8 <= png.length) {
            int len = ((png[pos] & 0xFF) << 24) | ((png[pos + 1] & 0xFF) << 16)
                    | ((png[pos + 2] & 0xFF) << 8) | (png[pos + 3] & 0xFF);
            if (len < 0) return false;
            byte t0 = png[pos + 4], t1 = png[pos + 5], t2 = png[pos + 6], t3 = png[pos + 7];
            if (t0 == 't' && t1 == 'R' && t2 == 'N' && t3 == 'S') return false;
            if (t0 == 'I' && t1 == 'D' && t2 == 'A' && t3 == 'T') return true;
            if (t0 == 'I' && t1 == 'E' && t2 == 'N' && t3 == 'D') return false;
            long next = (long) pos + 12L + (long) len;
            if (next > png.length) return false;
            pos = (int) next;
        }
        return false;
    }

    /**
     * True when more than a quarter of the texture's first frame has alpha below 128. Large
     * textures are subsampled while decoding (about 32 by 32 pixels are looked at).
     */
    static boolean seeThrough(byte[] png) throws IOException {
        if (isOpaquePngHeader(png)) return false;
        ImageInputStream stream = ImageIO.createImageInputStream(new ByteArrayInputStream(png));
        if (stream == null) return false;
        try {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) return false;
            ImageReader reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                int w = reader.getWidth(0);
                int h = reader.getHeight(0);
                if (w <= 0 || h <= 0 || w > 8192 || h > 65536) return false;
                // Animated strips are frames stacked vertically: the first square is the texture.
                int frameH = h > w && h % w == 0 ? w : h;
                ImageReadParam param = reader.getDefaultReadParam();
                param.setSourceRegion(new java.awt.Rectangle(0, 0, w, frameH));
                int step = Math.max(1, Math.max(w, frameH) / SAMPLE_SIDE);
                param.setSourceSubsampling(step, step, 0, 0);
                BufferedImage img = reader.read(0, param);
                if (img == null || !img.getColorModel().hasAlpha()) return false;
                int iw = img.getWidth();
                int ih = img.getHeight();
                int clear = 0;
                for (int y = 0; y < ih; y++) {
                    for (int x = 0; x < iw; x++) {
                        if ((img.getRGB(x, y) >>> 24) < ALPHA) clear++;
                    }
                }
                return clear > SHARE * iw * ih;
            } finally {
                reader.dispose();
            }
        } finally {
            stream.close();
        }
    }

    // ------------------------------------------------------------------ zip or folder

    /**
     * Collects only the entries {@link SeeThrough} can read (solid blockstates, models, and solid
     * block textures when {@code textureAlpha} is on) in a single pass over a zip's entries.
     */
    static final class ZipCollector implements ZipCheck.EntrySink {
        private final boolean textureAlpha;
        private final Lists lists;
        final Map<String, String> blockstates = new HashMap<String, String>();
        final Map<String, String> textures = new HashMap<String, String>();
        final Map<String, ZipEntry> entriesByName = new HashMap<String, ZipEntry>();
        final Map<String, String> modelsByLower = new HashMap<String, String>();
        boolean hasMinecraftBlockModels;

        ZipCollector(boolean textureAlpha) {
            this.textureAlpha = textureAlpha;
            this.lists = lists();
        }

        @Override
        public void accept(ZipEntry e) {
            String raw = e.getName();
            int len = raw.length();
            int off = (len > 0 && (raw.charAt(0) == '/' || raw.charAt(0) == '\\')) ? 1 : 0;
            if (len <= off + 7 || !raw.regionMatches(true, off, "assets", 0, 6)) return;
            char sep = raw.charAt(off + 6);
            if (sep != '/' && sep != '\\') return;
            boolean isJson = len > 5 && raw.regionMatches(true, len - 5, ".json", 0, 5);
            boolean isPng = textureAlpha && !isJson && len > 4 && raw.regionMatches(true, len - 4, ".png", 0, 4);
            if (!isJson && !isPng) return;
            String p = (off == 0 ? raw : raw.substring(off)).replace('\\', '/').toLowerCase(Locale.ROOT);
            if (isJson) {
                if (p.startsWith("assets/minecraft/blockstates/")) {
                    String state = under(p, "assets/minecraft/blockstates/", ".json");
                    if (state != null && lists.blocks.contains(state) && !blockstates.containsKey(state)) {
                        blockstates.put(state, raw);
                        entriesByName.put(raw, e);
                    }
                } else if (p.indexOf("/models/") >= 0) {
                    if (!modelsByLower.containsKey(p)) {
                        modelsByLower.put(p, raw);
                        entriesByName.put(raw, e);
                    }
                    if (p.startsWith("assets/minecraft/models/block/")) hasMinecraftBlockModels = true;
                }
            } else {
                String tex = textureNameNormalized(p);
                if (tex != null && lists.textures.contains(tex) && !textures.containsKey(tex)) {
                    textures.put(tex, raw);
                    entriesByName.put(raw, e);
                }
            }
        }
    }

    /** The pack's files by their path inside the pack. */
    abstract static class Source {
        /** Every path (bounded), as stored. */
        abstract Iterable<String> paths() throws IOException;

        /** Pre-indexed solid blockstates, or null to scan {@link #paths()}. */
        Map<String, String> blockstates() {
            return null;
        }

        /** Pre-indexed solid block textures, or null to scan {@link #paths()}. */
        Map<String, String> textures() {
            return null;
        }

        /** False when the pack contains no files under {@code assets/minecraft/models/block/}. */
        boolean hasMinecraftBlockModels() {
            return true;
        }

        /** The stored path for a lower-case path, or null. */
        abstract String find(String lowerPath) throws IOException;

        /** The bytes of a stored path, or null when it is larger than {@code max}. */
        abstract byte[] read(String path, long max) throws IOException;

        abstract void close();
    }

    /** Source backed by an already-open {@link ZipFile} and its {@link ZipCollector}. */
    private static class CollectedZipSource extends Source {
        final ZipFile zip;
        final ZipCollector collected;

        CollectedZipSource(ZipFile zip, ZipCollector collected) {
            this.zip = zip;
            this.collected = collected;
        }

        @Override
        Iterable<String> paths() {
            return Collections.emptyList();
        }

        @Override
        Map<String, String> blockstates() {
            return collected.blockstates;
        }

        @Override
        Map<String, String> textures() {
            return collected.textures;
        }

        @Override
        boolean hasMinecraftBlockModels() {
            return collected.hasMinecraftBlockModels;
        }

        @Override
        String find(String lowerPath) {
            return collected.modelsByLower.get(lowerPath);
        }

        @Override
        byte[] read(String path, long max) throws IOException {
            ZipEntry e = collected.entriesByName.get(path);
            if (e == null) e = zip.getEntry(path);
            if (e == null || e.getSize() > max) return null;
            InputStream in = zip.getInputStream(e);
            try {
                return Io.readAll(in, max);
            } catch (IOException tooBig) {
                return null;
            } finally {
                Io.closeQuietly(in);
            }
        }

        @Override
        void close() {
        }
    }

    private static final class ZipSource extends CollectedZipSource {
        ZipSource(File file, boolean textureAlpha) throws IOException {
            super(new ZipFile(file), new ZipCollector(textureAlpha));
            try {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                int seen = 0;
                while (entries.hasMoreElements() && seen++ < ZipCheck.MAX_ENTRIES) {
                    ZipEntry e = entries.nextElement();
                    if (!e.isDirectory()) collected.accept(e);
                }
            } catch (RuntimeException e) {
                close();
                throw e;
            }
        }

        @Override
        void close() {
            try {
                zip.close();
            } catch (IOException ignored) {
                // read-only
            }
        }
    }

    /** An unpacked pack folder: only the folders the check reads are listed. */
    private static final class FolderSource extends Source {
        private final File root;
        private final Map<String, String> byLower = new HashMap<String, String>();
        private final boolean hasMinecraftBlockModels;

        FolderSource(File root) {
            this.root = root;
            boolean hasBlockModels = false;
            String[] folders = {"assets/minecraft/blockstates", "assets/minecraft/models/block", "assets/minecraft/textures/block",
                    "assets/minecraft/textures/blocks"};
            for (String folder : folders) {
                File[] files = new File(root, folder).listFiles();
                if (files == null) continue;
                for (File f : files) {
                    if (!f.isFile()) continue;
                    String rel = folder + "/" + f.getName();
                    String lower = rel.toLowerCase(Locale.ROOT);
                    if (!byLower.containsKey(lower)) byLower.put(lower, rel);
                    if ("assets/minecraft/models/block".equals(folder) && lower.endsWith(".json")) hasBlockModels = true;
                }
            }
            this.hasMinecraftBlockModels = hasBlockModels;
        }

        @Override
        boolean hasMinecraftBlockModels() {
            return hasMinecraftBlockModels;
        }

        @Override
        Iterable<String> paths() {
            return new ArrayList<String>(byLower.values());
        }

        @Override
        String find(String lowerPath) {
            String rel = byLower.get(lowerPath);
            if (rel != null) return rel;
            // Models in other folders (a parent outside models/block): look on disk.
            File f = new File(root, lowerPath);
            return lowerPath.indexOf("..") < 0 && f.isFile() ? lowerPath : null;
        }

        @Override
        byte[] read(String path, long max) throws IOException {
            File f = new File(root, path);
            if (!f.isFile() || f.length() > max) return null;
            InputStream in = new FileInputStream(f);
            try {
                return Io.readAll(in, max);
            } catch (IOException tooBig) {
                return null;
            } finally {
                Io.closeQuietly(in);
            }
        }

        @Override
        void close() {
        }
    }
}
