package gg.texturepacks.mod.core.install;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which packs keep the sound system restart in a legacy reload. */
class SoundPacksTest {
    @TempDir
    File dir;

    private File zip(String name, String... entries) throws IOException {
        File zip = new File(dir, name);
        ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip));
        for (String e : entries) {
            out.putNextEntry(new ZipEntry(e));
            out.closeEntry();
        }
        out.close();
        return zip;
    }

    @Test
    void texturePacksShipNoSounds() throws IOException {
        File textures = zip("textures.zip", "pack.mcmeta", "assets/minecraft/textures/blocks/stone.png",
                "assets/minecraft/models/block/sounds.json", "assets/minecraft/textures/sounds/x.png", "sounds/x.ogg");
        assertTrue(SoundPacks.none(Collections.singletonList(textures)));
        assertTrue(SoundPacks.none(Collections.<File>emptyList()));
    }

    @Test
    void soundFilesAndSoundListsCount() throws IOException {
        assertFalse(SoundPacks.none(Collections.singletonList(zip("a.zip", "assets/minecraft/sounds/random/pop.ogg"))));
        assertFalse(SoundPacks.none(Collections.singletonList(zip("b.zip", "assets/minecraft/sounds.json"))));
        assertFalse(SoundPacks.none(Collections.singletonList(zip("c.zip", "assets/custom/Sounds/hit.ogg"))));
    }

    @Test
    void onePackWithSoundsAmongManyCounts() throws IOException {
        File textures = zip("t.zip", "assets/minecraft/textures/items/diamond_sword.png");
        File sounds = zip("s.zip", "assets/minecraft/sounds.json");
        assertFalse(SoundPacks.none(Arrays.asList(textures, sounds)));
    }

    @Test
    void folders() {
        File textures = new File(dir, "folder");
        assertTrue(new File(textures, "assets/minecraft/textures").mkdirs());
        assertTrue(SoundPacks.none(Collections.singletonList(textures)));
        File sounds = new File(dir, "loud");
        assertTrue(new File(sounds, "assets/minecraft/sounds").mkdirs());
        assertFalse(SoundPacks.none(Collections.singletonList(sounds)));
    }

    @Test
    void whatCannotBeReadCounts() throws IOException {
        assertFalse(SoundPacks.none(Collections.singletonList(new File(dir, "gone.zip"))));
        File junk = new File(dir, "junk.zip");
        FileOutputStream out = new FileOutputStream(junk);
        out.write(1);
        out.close();
        assertFalse(SoundPacks.none(Collections.singletonList(junk)));
    }
}
