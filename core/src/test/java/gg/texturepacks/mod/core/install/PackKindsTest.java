package gg.texturepacks.mod.core.install;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The overlay rule, with the block and item counts of real packs (the numbers in each test name). */
class PackKindsTest {
    @TempDir
    File dir;

    /** A zip with {@code blocks} block and {@code items} item textures, named as 1.13+ packs name them. */
    private File pack(String name, int blocks, int items, String... extra) throws IOException {
        File zip = new File(dir, name);
        ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip));
        entry(out, "pack.mcmeta");
        for (int i = 0; i < blocks; i++) entry(out, "assets/minecraft/textures/block/b" + i + ".png");
        for (int i = 0; i < items; i++) entry(out, "assets/minecraft/textures/item/i" + i + ".png");
        for (String e : extra) entry(out, e);
        out.close();
        return zip;
    }

    private static void entry(ZipOutputStream out, String name) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.closeEntry();
    }

    private PackKinds.Kind kind(int blocks, int items) throws IOException {
        return PackKinds.of(pack(blocks + "-" + items + ".zip", blocks, items), false);
    }

    @Test
    void realFullPacksAreFull() throws IOException {
        assertEquals(PackKinds.Kind.FULL, kind(306, 218)); // Dewier 140k
        assertEquals(PackKinds.Kind.FULL, kind(415, 103)); // Flxme 50k
        assertEquals(PackKinds.Kind.FULL, kind(170, 175)); // Rappenems Reforge
        assertEquals(PackKinds.Kind.FULL, kind(67, 241)); // Blue 128x
        assertEquals(PackKinds.Kind.FULL, kind(620, 6)); // a complete block set
        assertEquals(PackKinds.Kind.FULL, kind(23, 262)); // Mid 73k
        // Small but full PvP packs
        assertEquals(PackKinds.Kind.FULL, kind(37, 23)); // Sapphire Default
        assertEquals(PackKinds.Kind.FULL, kind(39, 30)); // Danteh Red Default
    }

    @Test
    void realOverlaysAreOverlays() throws IOException {
        assertEquals(PackKinds.Kind.OVERLAY, kind(0, 0)); // skies, End Stone overlays, X-ray models
        assertEquals(PackKinds.Kind.OVERLAY, kind(0, 14)); // weapon overlay
        assertEquals(PackKinds.Kind.OVERLAY, kind(8, 28)); // X-ray Definitive
        assertEquals(PackKinds.Kind.OVERLAY, kind(0, 37)); // UniqueDark GUI
        assertEquals(PackKinds.Kind.OVERLAY, kind(21, 1)); // Donut Crystal
        assertEquals(PackKinds.Kind.OVERLAY, kind(0, 126)); // EvenBetterEnchants
        assertEquals(PackKinds.Kind.OVERLAY, kind(64, 0)); // wool, terracotta and glass only
    }

    @Test
    void oldFolderNamesGuiSkyAndOtherNamespacesCount() throws IOException {
        File old = pack("old.zip", 0, 0);
        ZipOutputStream out = new ZipOutputStream(new FileOutputStream(old));
        entry(out, "pack.mcmeta");
        for (int i = 0; i < 20; i++) {
            entry(out, "assets/minecraft/textures/blocks/b" + i + ".png");
            entry(out, "assets/minecraft/textures/items/i" + i + ".png");
        }
        out.close();
        assertEquals(PackKinds.Kind.FULL, PackKinds.of(old, false));

        // GUI, sky and mod textures do not make a full pack.
        String[] extra = new String[600];
        for (int i = 0; i < 200; i++) {
            extra[i] = "assets/minecraft/textures/gui/sprites/g" + i + ".png";
            extra[200 + i] = "assets/minecraft/optifine/sky/world0/s" + i + ".png";
            extra[400 + i] = "assets/somemod/textures/block/m" + i + ".png";
        }
        assertEquals(PackKinds.Kind.OVERLAY, PackKinds.of(pack("gui-sky.zip", 0, 0, extra), false));
    }

    @Test
    void theOverlayTagNeverMakesAFullPackAnOverlay() throws IOException {
        // Creators tag complete PvP packs "overlay" too.
        assertEquals(PackKinds.Kind.FULL, PackKinds.of(pack("tagged-full.zip", 300, 200), true));
        assertEquals(PackKinds.Kind.OVERLAY, PackKinds.of(pack("tagged-small.zip", 10, 10), true));
    }

    @Test
    void unreadablePacksAreUnknownUnlessTagged() throws IOException {
        File junk = new File(dir, "junk.zip");
        Files.write(junk.toPath(), "not a zip".getBytes("UTF-8"));
        assertEquals(PackKinds.Kind.UNKNOWN, PackKinds.of(junk, false));
        assertEquals(PackKinds.Kind.OVERLAY, PackKinds.of(junk, true));
        assertEquals(PackKinds.Kind.UNKNOWN, PackKinds.of(new File(dir, "gone.zip"), false));
        File noMeta = new File(dir, "nested.zip");
        ZipOutputStream out = new ZipOutputStream(new FileOutputStream(noMeta));
        entry(out, "Pack/pack.mcmeta");
        out.close();
        assertEquals(PackKinds.Kind.UNKNOWN, PackKinds.of(noMeta, false));
    }

    @Test
    void foldersAreReadIncludingOverlayDirectories() throws IOException {
        File folder = new File(dir, "Folder Pack");
        file(folder, "pack.mcmeta");
        for (int i = 0; i < 20; i++) {
            file(folder, "assets/minecraft/textures/block/b" + i + ".png");
            file(folder, "newer/assets/minecraft/textures/item/i" + i + ".png");
        }
        assertEquals(PackKinds.Kind.FULL, PackKinds.of(folder, false));
        File sky = new File(dir, "Sky Folder");
        file(sky, "pack.mcmeta");
        file(sky, "assets/minecraft/textures/environment/clouds.png");
        assertEquals(PackKinds.Kind.OVERLAY, PackKinds.of(sky, false));
    }

    private static void file(File root, String path) throws IOException {
        File f = new File(root, path);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), new byte[0]);
    }

    /** The real pack zips shipped with the fixtures. */
    @Test
    void fixturePacksAreFull() {
        File files = new File("../fixtures/files");
        assertEquals(PackKinds.Kind.FULL, PackKinds.of(new File(files, "bare-bones.zip"), false));
        assertEquals(PackKinds.Kind.FULL, PackKinds.of(new File(files, "dewier-140k-original.zip"), false));
    }
}
