package gg.texturepacks.mod.core;

import gg.texturepacks.mod.core.install.SeeThrough;
import gg.texturepacks.mod.core.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Q1 (1.8.9 parity): the see-through check with the 1.8 model rules. On 1.8 a model needs either
 * elements or a parent (never both, never neither), each element needs a face, and
 * {@code block/block} does not exist; a model that breaks those rules is drawn as the missing
 * model, an opaque cube (seen in the 1.8.9 dev client: purple and black, not see-through).
 */
class Q1CoreTest {
    @TempDir
    File temp;

    private static final String THIN = "{\"textures\":{\"t\":\"blocks/stone\"},\"elements\":[{\"from\":[0,0,0],\"to\":[16,1,16],"
            + "\"faces\":{\"up\":{\"texture\":\"#t\"},\"down\":{\"texture\":\"#t\"}}}]}";

    private File zip(String name, String[] paths, String[] texts) throws IOException {
        File f = new File(temp, name);
        ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(f));
        try {
            zip.putNextEntry(new ZipEntry("pack.mcmeta"));
            zip.write("{\"pack\":{\"pack_format\":1,\"description\":\"test\"}}".getBytes(Json.UTF8));
            zip.closeEntry();
            for (int i = 0; i < paths.length; i++) {
                zip.putNextEntry(new ZipEntry(paths[i]));
                zip.write(texts[i].getBytes(Json.UTF8));
                zip.closeEntry();
            }
        } finally {
            zip.close();
        }
        return f;
    }

    @Test
    void modelsTheOneEightLoaderRefusesAreNotSeeThroughThere() throws Exception {
        // Empty elements and no parent: nothing drawn from 1.9 on, a broken model on 1.8.
        File empty = zip("empty.zip", new String[]{"assets/minecraft/blockstates/stone.json", "assets/minecraft/models/block/xray_empty.json"},
                new String[]{"{\"variants\":{\"normal\":{\"model\":\"xray_empty\"}}}", "{\"textures\":{\"particle\":\"blocks/stone\"},\"elements\":[]}"});
        assertEquals(Collections.singletonList("stone"), SeeThrough.check(empty, false).seeThrough);
        assertFalse(SeeThrough.check(empty, false, true).flagged());

        // Neither elements nor parent.
        File none = zip("none.zip", new String[]{"assets/minecraft/models/block/deepslate.json"},
                new String[]{"{\"textures\":{\"particle\":\"block/deepslate\"}}"});
        assertTrue(SeeThrough.check(none, false).flagged());
        assertFalse(SeeThrough.check(none, false, true).flagged());

        // Both elements and a parent: 1.8 refuses the file.
        File both = zip("both.zip", new String[]{"assets/minecraft/models/block/dirt.json"},
                new String[]{"{\"parent\":\"block/cube_all\",\"elements\":[{\"from\":[0,0,0],\"to\":[16,1,16],\"faces\":{\"up\":{\"texture\":\"#all\"}}}]}"});
        assertEquals(Collections.singletonList("dirt"), SeeThrough.check(both, false).seeThrough);
        assertFalse(SeeThrough.check(both, false, true).flagged());

        // An element without faces: 1.8 refuses the file.
        File noFaces = zip("nofaces.zip", new String[]{"assets/minecraft/models/block/stone.json"},
                new String[]{"{\"elements\":[{\"from\":[0,0,0],\"to\":[16,1,16],\"faces\":{}}]}"});
        assertTrue(SeeThrough.check(noFaces, false).flagged());
        assertFalse(SeeThrough.check(noFaces, false, true).flagged());

        // block/block is an empty vanilla template from 1.9 on; on 1.8 it does not exist (missing parent).
        File template = zip("template.zip", new String[]{"assets/minecraft/blockstates/stone.json", "assets/minecraft/models/block/xray_air.json"},
                new String[]{"{\"variants\":{\"normal\":{\"model\":\"xray_air\"}}}", "{\"parent\":\"block/block\"}"});
        assertTrue(SeeThrough.check(template, false).flagged());
        assertFalse(SeeThrough.check(template, false, true).flagged());
    }

    @Test
    void validOneEightXrayModelsAreFound() throws Exception {
        // A thin floor instead of stone's cube: valid everywhere, stone still culls its neighbours.
        File thin = zip("thin.zip", new String[]{"assets/minecraft/blockstates/stone.json", "assets/minecraft/models/block/xray_thin.json"},
                new String[]{"{\"variants\":{\"normal\":{\"model\":\"xray_thin\"}}}", THIN});
        assertEquals(Collections.singletonList("stone"), SeeThrough.check(thin, false, true).seeThrough);
        assertEquals(Collections.singletonList("stone"), SeeThrough.check(thin, false, false).seeThrough);

        // The cube_all template replaced by the thin floor: every solid block built on it.
        File cubeAll = zip("cubeall.zip", new String[]{"assets/minecraft/models/block/cube_all.json"}, new String[]{THIN});
        SeeThrough.Report r = SeeThrough.check(cubeAll, false, true);
        assertTrue(r.flagged());
        assertTrue(r.seeThrough.contains("stone"), String.valueOf(r.seeThrough));

        // A parent chain through a valid pack model to a vanilla cube stays a cube.
        File chain = zip("chain.zip", new String[]{"assets/minecraft/blockstates/stone.json", "assets/minecraft/models/block/my_stone.json"},
                new String[]{"{\"variants\":{\"normal\":{\"model\":\"my_stone\"}}}", "{\"parent\":\"block/cube_all\",\"textures\":{\"all\":\"blocks/stone\"}}"});
        assertFalse(SeeThrough.check(chain, false, true).flagged());
    }
}
