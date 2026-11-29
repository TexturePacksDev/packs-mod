package gg.texturepacks.mod.core.install;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackMetaTest {
    private static PackMeta parse(String json) {
        return PackMeta.parse(json);
    }

    @Test
    void plainInteger() {
        PackMeta m = parse("{\"pack\":{\"pack_format\":1,\"description\":\"PvP\"}}");
        assertEquals(PackVersion.of(1), m.packFormat);
        assertTrue(m.supports(1));
        assertFalse(m.supports(2));
        assertEquals("PvP", m.description);
    }

    @Test
    void numericStringAndFloat() {
        assertEquals(PackVersion.of(34), parse("{\"pack\":{\"pack_format\":\"34\"}}").packFormat);
        assertEquals(PackVersion.of(34), parse("{\"pack\":{\"pack_format\":\" 34 \"}}").packFormat);
        assertEquals(PackVersion.of(15), parse("{\"pack\":{\"pack_format\":15.0}}").packFormat);
        assertNull(parse("{\"pack\":{\"pack_format\":\"abc\"}}").packFormat);
    }

    @Test
    void majorMinorArray() {
        PackMeta m = parse("{\"pack\":{\"pack_format\":[69, 1]}}");
        assertEquals(new PackVersion(69, 1), m.packFormat);
        assertTrue(m.supports(69));
        assertEquals(PackVersion.of(70), parse("{\"pack\":{\"pack_format\":[70]}}").packFormat);
    }

    @Test
    void supportedFormatsAllShapes() {
        PackMeta range = parse("{\"pack\":{\"pack_format\":34,\"supported_formats\":[34, 48]}}");
        assertTrue(range.supports(34));
        assertTrue(range.supports(42));
        assertTrue(range.supports(48));
        assertFalse(range.supports(49));

        PackMeta object = parse("{\"pack\":{\"pack_format\":18,\"supported_formats\":{\"min_inclusive\":16,\"max_inclusive\":22}}}");
        assertTrue(object.supports(16));
        assertTrue(object.supports(18));
        assertTrue(object.supports(22));
        assertFalse(object.supports(15));

        PackMeta single = parse("{\"pack\":{\"pack_format\":15,\"supported_formats\":18}}");
        assertTrue(single.supports(15));
        assertTrue(single.supports(18));
        assertTrue(single.supports(17)); // union of 15 and 18
    }

    @Test
    void minMaxFormat() {
        PackMeta m = parse("{\"pack\":{\"min_format\":[64, 0],\"max_format\":[75, 2],\"description\":\"x\"}}");
        assertNull(m.packFormat);
        assertNotNull(m.range);
        assertTrue(m.supports(64));
        assertTrue(m.supports(75));
        assertFalse(m.supports(76));
        assertEquals(PackVersion.of(64), m.baseFormat());

        PackMeta ints = parse("{\"pack\":{\"pack_format\":75,\"min_format\":75,\"max_format\":97}}");
        assertTrue(ints.supports(97));

        PackMeta openEnded = parse("{\"pack\":{\"min_format\":75,\"max_format\":2147483647}}");
        assertTrue(openEnded.supports(97));

        PackMeta huge = parse("{\"pack\":{\"min_format\":75,\"max_format\":99999999999}}");
        assertTrue(huge.supports(1_000_000));
    }

    @Test
    void overlays() {
        PackMeta m = parse("{\"pack\":{\"pack_format\":34},\"overlays\":{\"entries\":["
                + "{\"directory\":\"new\",\"formats\":[42,46]},"
                + "{\"directory\":\"newer\",\"min_format\":[69,0],\"max_format\":[97,0]},"
                + "{\"formats\":5},"
                + "{\"directory\":\"broken\"}]}}");
        assertEquals(2, m.overlays.size());
        assertEquals("new", m.overlays.get(0).directory);
        assertTrue(m.overlays.get(0).range.contains(44));
        assertTrue(m.overlays.get(1).range.contains(97));
        // Overlays do not widen the pack's own range.
        assertFalse(m.supports(44));
    }

    @Test
    void textComponentDescriptions() {
        assertEquals("Hello world", parse("{\"pack\":{\"pack_format\":1,\"description\":{\"text\":\"Hello \",\"extra\":[{\"text\":\"world\"}]}}}").description);
        assertEquals("ab", parse("{\"pack\":{\"pack_format\":1,\"description\":[\"a\",{\"text\":\"b\"}]}}").description);
        assertEquals("Gold text", parse("{\"pack\":{\"pack_format\":1,\"description\":\"§6Gold §ltext\"}}").description);
        assertEquals("", parse("{\"pack\":{\"pack_format\":1}}").description);
    }

    @Test
    void lenientJsonLikeMinecraft() {
        PackMeta m = parse("﻿{pack:{pack_format:8, 'description':'single quoted'}} // trailing");
        assertEquals(PackVersion.of(8), m.packFormat);
        assertEquals("single quoted", m.description);
    }

    @Test
    void invalidFilesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> parse("not json at all {"));
        assertThrows(IllegalArgumentException.class, () -> parse("[1,2]"));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"meta\":{}}"));
        PackMeta noFormat = parse("{\"pack\":{\"description\":\"no format\"}}");
        assertNull(noFormat.range);
        assertFalse(noFormat.supports(1));
    }

    @Test
    void readsFromZip() throws Exception {
        File dir = Files.createTempDirectory("packmeta").toFile();
        File zip = new File(dir, "p.zip");
        ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip));
        out.putNextEntry(new ZipEntry("pack.mcmeta"));
        out.write("{\"pack\":{\"pack_format\":[75, 0],\"supported_formats\":[69, 97]}}".getBytes("UTF-8"));
        out.closeEntry();
        out.putNextEntry(new ZipEntry("assets/minecraft/textures/item/bow.png"));
        out.write(new byte[]{1, 2, 3});
        out.closeEntry();
        out.close();
        PackMeta m = PackMeta.read(zip);
        assertNotNull(m);
        assertTrue(m.supports(97));
        assertTrue(m.supports(69));
    }
}
