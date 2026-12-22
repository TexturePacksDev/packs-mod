package gg.texturepacks.mod.core.install;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The game's selected resource pack stack as plain pack ids, bottom first (the order the game's
 * pack repository and options.txt use: the last id wins). Pure logic, so the apply rules are unit
 * tested without a game:
 * <ul>
 *   <li>a new full pack replaces the other full packs from resourcepacks/; overlays stay on, above
 *       it (see {@link PackKinds});</li>
 *   <li>a new overlay goes on top and everything else stays;</li>
 *   <li>the new pack never goes above packs the game pins to the top;</li>
 *   <li>packs the game requires are never removed;</li>
 *   <li>an unchanged stack means no reload at all.</li>
 * </ul>
 */
public final class PackStack {
    /** Prefix the game gives packs found in the resourcepacks/ folder. */
    public static final String FILE_PREFIX = "file/";

    private PackStack() {
    }

    /** The pack id of a file in resourcepacks/. */
    public static String fileId(String fileName) {
        return FILE_PREFIX + fileName;
    }

    /** The file name of a folder pack id, or null for built-in and mod packs. */
    public static String fileName(String packId) {
        return packId != null && packId.startsWith(FILE_PREFIX) ? packId.substring(FILE_PREFIX.length()) : null;
    }

    /**
     * {@code selected} with {@code id} moved (or added) to the top, under any packs in
     * {@code pinnedTop} that sit at the top already.
     */
    public static List<String> putOnTop(List<String> selected, String id, Set<String> pinnedTop) {
        List<String> out = new ArrayList<String>(selected);
        out.remove(id);
        int at = out.size();
        while (at > 0 && pinnedTop != null && pinnedTop.contains(out.get(at - 1))) at--;
        out.add(at, id);
        return out;
    }

    /**
     * The stack after the player applies {@code id}. A full pack takes the other full file packs
     * out and goes below the selected overlays; anything else is just put on top. Built-in, mod and
     * server packs, packs in {@code protectedIds} (required or fixed in place) and packs that could
     * not be read are never taken out or moved.
     *
     * @param kinds what each file pack is, by id; a missing one counts as unreadable
     */
    public static List<String> apply(List<String> selected, String id, Map<String, PackKinds.Kind> kinds,
                                     Set<String> pinnedTop, Set<String> protectedIds) {
        if (kinds.get(id) != PackKinds.Kind.FULL) return putOnTop(selected, id, pinnedTop);
        List<String> kept = new ArrayList<String>(selected.size());
        List<String> overlays = new ArrayList<String>();
        for (String s : selected) {
            if (s.equals(id)) continue;
            boolean players = fileName(s) != null && (protectedIds == null || !protectedIds.contains(s));
            PackKinds.Kind kind = players ? kinds.get(s) : null;
            if (kind == PackKinds.Kind.OVERLAY) overlays.add(s);
            else if (kind != PackKinds.Kind.FULL) kept.add(s);
        }
        List<String> out = putOnTop(kept, id, pinnedTop);
        out.addAll(out.indexOf(id) + 1, overlays);
        return out;
    }

    /** {@code selected} without {@code id}; required packs stay. */
    public static List<String> without(List<String> selected, String id, Set<String> required) {
        if (required != null && required.contains(id)) return new ArrayList<String>(selected);
        List<String> out = new ArrayList<String>(selected);
        out.remove(id);
        return out;
    }

    /** {@code selected} with every id in {@code ids} removed (required packs stay). */
    public static List<String> withoutAll(List<String> selected, Collection<String> ids, Set<String> required) {
        List<String> out = new ArrayList<String>(selected.size());
        for (String s : selected) {
            if (!ids.contains(s) || (required != null && required.contains(s))) out.add(s);
        }
        return out;
    }

    /** Keeps only ids the game still has (an undo after a file was deleted). */
    public static List<String> available(List<String> wanted, Collection<String> availableIds) {
        List<String> out = new ArrayList<String>(wanted.size());
        for (String s : wanted) {
            if (availableIds.contains(s)) out.add(s);
        }
        return out;
    }

    /** True when both stacks are the same ids in the same order (no reload needed). */
    public static boolean same(List<String> a, List<String> b) {
        return a == null ? b == null : b != null && a.equals(b);
    }

    /** Read-only copy. */
    public static List<String> copy(Collection<String> ids) {
        return Collections.unmodifiableList(new ArrayList<String>(ids));
    }
}
