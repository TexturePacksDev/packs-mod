package gg.texturepacks.mod.core.install;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.http.EtagStore;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.tasks.Clock;
import gg.texturepacks.mod.core.testutil.FakeHttp;
import gg.texturepacks.mod.core.util.Hashing;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LibraryScanTest {
    private static ApiClient api(FakeHttp fake) {
        HttpPipeline http = new HttpPipeline(fake, "PacksMod/test", Collections.singleton("api.texturepacks.gg"), EtagStore.NONE, Clock.SYSTEM);
        return new ApiClient(ApiClient.DEFAULT_BASE, http, EtagStore.NONE, "install-1");
    }

    @Test
    void listsModInstallsFirstIdentifiesTheRestAndRemembersHashes() throws Exception {
        File game = Files.createTempDirectory("scan").toFile();
        File packs = new File(game, "resourcepacks");
        packs.mkdirs();
        byte[] ours = InstallerTest.packZip("{\"pack\":{\"pack_format\":97}}");
        byte[] theirs = InstallerTest.packZip("{\"pack\":{\"pack_format\":34}}");
        byte[] unknown = InstallerTest.packZip("{\"pack\":{\"pack_format\":15}}");
        Files.write(new File(packs, "Flxme 50k.zip").toPath(), ours);
        Files.write(new File(packs, "Dewier.zip").toPath(), theirs);
        Files.write(new File(packs, "aaa unknown.zip").toPath(), unknown);
        Files.write(new File(packs, "half.zip.part").toPath(), new byte[10]);
        Files.write(new File(packs, "notes.txt").toPath(), new byte[10]);
        File folder = new File(packs, "My Folder Pack");
        folder.mkdirs();
        Files.write(new File(folder, "pack.mcmeta").toPath(), "{}".getBytes("UTF-8"));

        Library library = new Library(new File(game, "packs/library.json"));
        Library.Entry entry = new Library.Entry();
        entry.slug = "flxme-50k";
        entry.title = "Flxme 50k";
        entry.file = "Flxme 50k.zip";
        entry.fmt = 97;
        entry.installedAt = 5;
        entry.updated = 100;
        library.add(entry);

        final String theirSha = Hashing.sha256Hex(theirs);
        final AtomicInteger identifyCalls = new AtomicInteger();
        FakeHttp fake = new FakeHttp(r -> {
            if (r.url.endsWith("/packs/batch")) {
                return FakeHttp.json(200, "{\"items\":[{\"slug\":\"flxme-50k\",\"title\":\"Flxme 50k\",\"updated\":200}]}");
            }
            if (r.url.endsWith("/packs/identify")) {
                identifyCalls.incrementAndGet();
                String body = new String(r.body, "UTF-8");
                assertFalse(body.contains(Hashing.sha256Hex(ours)), "the mod's own installs are never sent to identify");
                return FakeHttp.json(200, "{\"matches\":{\"" + theirSha.toUpperCase() + "\":{\"slug\":\"dewier-140k\",\"title\":\"Dewier 140k\"},"
                        + "\"" + "ff" + "\":{\"slug\":\"../bad\",\"title\":\"x\"}}}");
            }
            return FakeHttp.json(404, "{}");
        });
        File known = new File(game, "packs/hashes.json");
        LibraryScan scan = new LibraryScan(packs, library, api(fake), known);
        List<LibraryScan.Item> items = scan.scan(true, 1_000L);

        assertEquals(4, items.size(), "zips and folder packs only, no .part or other files");
        assertEquals("Flxme 50k.zip", items.get(0).file);
        assertTrue(items.get(0).managed());
        assertTrue(items.get(0).updateAvailable, "the server's card is newer than the install");
        // The player's own packs follow, by title.
        assertEquals("aaa unknown", items.get(1).title());
        assertNull(items.get(1).card);
        assertEquals("Dewier 140k", items.get(2).title());
        assertEquals("dewier-140k", items.get(2).slug());
        assertTrue(items.get(3).folder);
        assertNull(items.get(3).sha256);
        assertTrue(known.isFile());

        // A second scan reuses the hashes and asks nothing new (the unknown file waits a day).
        LibraryScan again = new LibraryScan(packs, library, api(fake), known);
        List<LibraryScan.Item> second = again.scan(true, 2_000L);
        assertEquals(1, identifyCalls.get());
        assertEquals("Dewier 140k", second.get(2).title());
        again.scan(true, 2_000L + LibraryScan.IDENTIFY_AGAIN_MS);
        assertEquals(2, identifyCalls.get(), "unknown files are asked about again after a day");
    }

    @Test
    void offlineScanListsFilesWithoutCallingTheApi() throws Exception {
        File game = Files.createTempDirectory("scan-off").toFile();
        File packs = new File(game, "resourcepacks");
        packs.mkdirs();
        Files.write(new File(packs, "Some.zip").toPath(), InstallerTest.packZip("{\"pack\":{\"pack_format\":34}}"));
        FakeHttp fake = new FakeHttp(r -> {
            throw new AssertionError("no request offline");
        });
        List<LibraryScan.Item> items = new LibraryScan(packs, new Library(new File(game, "packs/library.json")), api(fake), null).scan(false, 1);
        assertEquals(1, items.size());
        assertEquals("Some", items.get(0).title());
    }

    @Test
    void lockedFilesAreQueuedAndDeletedOnceFree() throws Exception {
        File game = Files.createTempDirectory("lib").toFile();
        File packs = new File(game, "resourcepacks");
        packs.mkdirs();
        File zip = new File(packs, "Old.zip");
        Files.write(zip.toPath(), InstallerTest.packZip("{\"pack\":{\"pack_format\":97}}"));
        Files.write(new File(packs, "Theirs.zip").toPath(), new byte[]{1});
        Library library = new Library(new File(game, "packs/library.json"));
        Library.Entry e = new Library.Entry();
        e.slug = "old";
        e.file = "Old.zip";
        library.add(e);

        assertFalse(library.deleteManaged(packs, "Theirs.zip"), "never deletes a file the mod did not create");
        assertTrue(new File(packs, "Theirs.zip").isFile());

        boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
        InputStream lock = new FileInputStream(zip); // Windows: an open file cannot be deleted
        try {
            assertTrue(library.deleteManaged(packs, "Old.zip"));
            assertFalse(library.isManaged("Old.zip"));
            if (windows) {
                assertTrue(zip.isFile());
                assertEquals(Collections.singletonList("Old.zip"), library.pendingDeletes());
                assertEquals(0, library.retryDeletes(packs, null));
            }
        } finally {
            lock.close();
        }
        // In use by the game: kept. Free: deleted.
        if (windows) {
            assertEquals(0, library.retryDeletes(packs, new HashSet<String>(Collections.singleton("old.zip"))));
            assertEquals(1, library.retryDeletes(packs, Collections.<String>emptySet()));
        }
        assertFalse(zip.exists());
        assertTrue(library.pendingDeletes().isEmpty());

        // The manifest survives a reload with the queue.
        Library reread = new Library(new File(game, "packs/library.json"));
        assertTrue(reread.pendingDeletes().isEmpty());
        assertEquals(Collections.emptyList(), reread.entries());
    }

    @Test
    void installedFindsTheFileForThisFormatAndColourOnly() throws Exception {
        File game = Files.createTempDirectory("lib2").toFile();
        File packs = new File(game, "resourcepacks");
        packs.mkdirs();
        Files.write(new File(packs, "A.zip").toPath(), new byte[]{1});
        Library library = new Library(new File(game, "packs/library.json"));
        Library.Entry e = new Library.Entry();
        e.slug = "a";
        e.file = "A.zip";
        e.fmt = 97;
        library.add(e);
        Library.Entry gone = new Library.Entry();
        gone.slug = "a";
        gone.file = "Gone.zip";
        gone.fmt = 75;
        library.add(gone);
        assertEquals("A.zip", library.installed("a", 97, null, packs).file);
        assertNull(library.installed("a", 97, "red", packs));
        assertNull(library.installed("a", 75, null, packs), "the file is gone");
    }
}
