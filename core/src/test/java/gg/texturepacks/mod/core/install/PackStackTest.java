package gg.texturepacks.mod.core.install;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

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
