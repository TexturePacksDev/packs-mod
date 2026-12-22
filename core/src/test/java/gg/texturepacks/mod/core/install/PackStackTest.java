package gg.texturepacks.mod.core.install;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackStackTest {
    private static final List<String> STACK = Arrays.asList("vanilla", "file/Old.zip", "fabric");

    @Test
    void newPackGoesOnTopUnderPinnedPacksAndKeepsTheRest() {
        List<String> out = PackStack.putOnTop(STACK, "file/New.zip", new HashSet<String>(Collections.singleton("fabric")));
        assertEquals(Arrays.asList("vanilla", "file/Old.zip", "file/New.zip", "fabric"), out);
        // Without pins it is the last id (the top).
        assertEquals(Arrays.asList("vanilla", "file/Old.zip", "fabric", "file/New.zip"),
                PackStack.putOnTop(STACK, "file/New.zip", null));
        // Applying a selected pack again moves it to the top instead of adding it twice.
        assertEquals(Arrays.asList("vanilla", "fabric", "file/Old.zip"), PackStack.putOnTop(STACK, "file/Old.zip", null));
    }

    private static Map<String, PackKinds.Kind> kinds(Object... pairs) {
        Map<String, PackKinds.Kind> out = new HashMap<String, PackKinds.Kind>();
        for (int i = 0; i < pairs.length; i += 2) out.put((String) pairs[i], (PackKinds.Kind) pairs[i + 1]);
        return out;
    }

    @Test
    void aFullPackReplacesTheOtherFullPacksAndSitsUnderTheOverlays() {
        List<String> selected = Arrays.asList("vanilla", "file/Sky.zip", "file/Old.zip", "file/Junk.zip",
                "mod/fabric", "file/Swords.zip", "server");
        Map<String, PackKinds.Kind> kinds = kinds("file/New.zip", PackKinds.Kind.FULL, "file/Old.zip", PackKinds.Kind.FULL,
                "file/Sky.zip", PackKinds.Kind.OVERLAY, "file/Swords.zip", PackKinds.Kind.OVERLAY,
                "file/Junk.zip", PackKinds.Kind.UNKNOWN);
        Set<String> server = Collections.singleton("server");
        // Old goes; the overlays end up above New in their order; the unreadable one and built-ins stay.
        List<String> out = PackStack.apply(selected, "file/New.zip", kinds, server, server);
        assertEquals(Arrays.asList("vanilla", "file/Junk.zip", "mod/fabric", "file/New.zip", "file/Sky.zip",
                "file/Swords.zip", "server"), out);
        // Undo brings the old stack back.
        ApplyHistory history = new ApplyHistory();
        history.record(selected, out, "New", true, 1);
        assertEquals(selected, history.undo(out).before);
        // Applying the same pack again changes nothing.
        assertEquals(out, PackStack.apply(out, "file/New.zip", kinds, server, server));
    }

    @Test
    void anOverlayOrAnUnreadablePackGoesOnTopAndKeepsEverything() {
        Map<String, PackKinds.Kind> kinds = kinds("file/New.zip", PackKinds.Kind.OVERLAY, "file/Old.zip", PackKinds.Kind.FULL);
        List<String> all = Arrays.asList("vanilla", "file/Old.zip", "fabric", "file/New.zip");
        assertEquals(all, PackStack.apply(STACK, "file/New.zip", kinds, null, null));
        kinds.put("file/New.zip", PackKinds.Kind.UNKNOWN);
        assertEquals(all, PackStack.apply(STACK, "file/New.zip", kinds, null, null));
    }

    @Test
    void requiredAndFixedPacksAreNeverTakenOut() {
        Map<String, PackKinds.Kind> kinds = kinds("file/New.zip", PackKinds.Kind.FULL, "file/Old.zip", PackKinds.Kind.FULL);
        assertEquals(Arrays.asList("vanilla", "file/Old.zip", "fabric", "file/New.zip"),
                PackStack.apply(STACK, "file/New.zip", kinds, null, Collections.singleton("file/Old.zip")));
    }

    @Test
    void removeKeepsRequiredPacks() {
        assertEquals(Arrays.asList("vanilla", "fabric"), PackStack.without(STACK, "file/Old.zip", null));
        assertEquals(STACK, PackStack.without(STACK, "vanilla", new HashSet<String>(Collections.singleton("vanilla"))));
        assertEquals(Arrays.asList("vanilla", "fabric"),
                PackStack.withoutAll(STACK, Arrays.asList("file/Old.zip", "vanilla"), new HashSet<String>(Collections.singleton("vanilla"))));
    }

    @Test
    void fileIdsRoundTripAndOnlyFolderPacksHaveFileNames() {
        assertEquals("file/A b.zip", PackStack.fileId("A b.zip"));
        assertEquals("A b.zip", PackStack.fileName("file/A b.zip"));
        assertNull(PackStack.fileName("vanilla"));
        assertTrue(PackStack.same(STACK, Arrays.asList("vanilla", "file/Old.zip", "fabric")));
        assertFalse(PackStack.same(STACK, Arrays.asList("file/Old.zip", "vanilla", "fabric")));
        assertEquals(Arrays.asList("vanilla", "fabric"), PackStack.available(STACK, Arrays.asList("fabric", "vanilla")));
    }

    @Test
    void undoRestoresTheStackBeforeTheLastChangeOnlyWhileNothingElseChangedIt() {
        ApplyHistory history = new ApplyHistory();
        List<String> applied = PackStack.putOnTop(STACK, "file/New.zip", null);
        assertNull(history.record(STACK, STACK, "same", true, 1)); // no-op changes are not recorded
        history.record(STACK, applied, "New", true, 2);
        assertTrue(history.canUndo(applied));
        assertFalse(history.canUndo(STACK));
        ApplyHistory.Change undo = history.undo(applied);
        assertEquals(STACK, undo.before);
        assertEquals("New", undo.title);
        assertNull(history.undo(STACK));

        // The player changed packs in the vanilla screen after our apply: nothing to undo.
        history.record(STACK, applied, "New", true, 3);
        assertNull(history.undo(Arrays.asList("vanilla")));
        assertNull(history.last());
    }
}
