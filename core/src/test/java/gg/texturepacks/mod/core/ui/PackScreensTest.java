package gg.texturepacks.mod.core.ui;

import gg.texturepacks.mod.core.ui.PackScreens.Box;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackScreensTest {
    @Test
    void knowsReplacementsByName() {
        assertTrue(PackScreens.looksLikeOne("io.github.fishstiz.packed_packs.gui.screens.PackedPacksScreen"));
        assertTrue(PackScreens.looksLikeOne("org.polyfrost.polyplus.client.gui.screens.packs.PackShellScreen"));
        assertTrue(PackScreens.looksLikeOne("some.client.GuiCustomResourcePacks"));
        assertTrue(PackScreens.looksLikeOne("some.client.ui.TexturePackMenu"));
        assertFalse(PackScreens.looksLikeOne("io.github.fishstiz.packed_packs.gui.screens.OptionsScreen"));
        assertFalse(PackScreens.looksLikeOne("some.client.ResourcePackDownloadScreen"));
        assertFalse(PackScreens.looksLikeOne("some.client.BackpackScreen"));
        assertFalse(PackScreens.looksLikeOne("gg.texturepacks.mod.gui.TexturePackScreen"));
        assertFalse(PackScreens.looksLikeOne(null));
    }

    /** Packed Packs on 1.8.9 as in OneClient: toolbar at y 18, hidden buttons at x -100. */
    private static List<Box> packedPacks(int width, int height, int offset) {
        int col = Math.min(220, (width - offset - 24) / 2);
        int center = offset + (width - offset) / 2;
        int left = center - 4 - col;
        int right = center + 4;
        return new ArrayList<Box>(Arrays.asList(new Box(left, 18, 20, 20), new Box(left + 24, 18, col - 24, 20),
                new Box(right, 18, col - 72, 20), new Box(right + col - 20, 18, 20, 20),
                new Box(-100, 42, 20, 20), new Box(left, height - 28, 144, 20), new Box(right + col - 144, height - 28, 144, 20)));
    }

    @Test
    void sitsAboveTheToolbar() {
        Box b = PackScreens.header(500, 273, packedPacks(500, 273, 0), 114, 88, 20);
        assertEquals(88, b.w);
        assertEquals(16, b.h);
        assertEquals(1, b.y);
        assertEquals(250 + 4 + 220, b.x + b.w);
    }

    @Test
    void neverCoversTitleOrButtons() {
        for (int width = 320; width <= 960; width += 7) {
            for (int offset = 0; offset <= 110; offset += 110) {
                List<Box> taken = packedPacks(width, 240, offset);
                Box b = PackScreens.header(width, 240, taken, 114, 88, 20);
                assertTrue(b.x >= 0 && b.x + b.w <= width && b.y >= 0, "inside at " + width);
                for (Box t : taken) assertFalse(b.touches(t), "button at " + width + "/" + offset);
                int center = offset + (width - offset) / 2;
                assertFalse(b.touches(new Box(center - 57, 6, 114, 8)), "title at " + width + "/" + offset);
            }
        }
    }

    @Test
    void screenWithoutButtonsUsesTheCorner() {
        Box b = PackScreens.corner("some.client.ResourcePackScreen", 480, 88);
        assertEquals(20, b.h);
        assertEquals(474, b.x + b.w);
        assertEquals(6, b.y);
    }

    @Test
    void oneClientScreenUsesItsTopBar() {
        Box b = PackScreens.corner("org.polyfrost.polyplus.client.gui.screens.packs.PackShellScreen", 427, 97);
        assertEquals(165, b.x);
        assertTrue(b.y + b.h < 19);
    }

    @Test
    void crowdedTopFallsBackToTheIcon() {
        List<Box> taken = Arrays.asList(new Box(0, 0, 480, 40), new Box(100, 240, 200, 20));
        Box b = PackScreens.header(480, 270, taken, 114, 88, 20);
        assertEquals(20, b.w);
        for (Box t : taken) assertFalse(b.touches(t));
    }

    /** Packed Packs on 26.3 at 427x240: a toolbar at y 8 with one free slot, the title a widget. */
    @Test
    void usesTheFreeSlotOfAToolbar() {
        List<Box> taken = Arrays.asList(new Box(8, 8, 20, 20), new Box(36, 8, 20, 20), new Box(92, 8, 271, 20), new Box(371, 8, 20, 20),
                new Box(399, 8, 20, 20), new Box(8, 36, 202, 168), new Box(218, 36, 201, 168), new Box(8, 212, 202, 20),
                new Box(218, 212, 97, 20), new Box(323, 212, 96, 20));
        Box b = PackScreens.header(427, 240, taken, 66, 97, 20);
        assertEquals(64, b.x);
        assertEquals(8, b.y);
        assertEquals(20, b.w);
        assertEquals(20, b.h);
    }

    @Test
    void labelGoesBesideTheButtonsOfAToolbar() {
        List<Box> taken = Arrays.asList(new Box(8, 8, 20, 20), new Box(599, 8, 20, 20), new Box(8, 36, 300, 168));
        Box b = PackScreens.header(627, 240, taken, 66, 97, 20);
        assertEquals(97, b.w);
        assertEquals(8, b.y);
        assertEquals(599 - 8, b.x + b.w);
    }
}
