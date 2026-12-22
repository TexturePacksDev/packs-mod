package gg.texturepacks.mod.core.ui;

import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.state.JsonFile;
import gg.texturepacks.mod.core.state.Recents;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class DownloadsTest {
    @TempDir
    File dir;

    private static final Executor NOW = new Executor() {
        @Override
        public void execute(Runnable command) {
            command.run();
        }
    };

    private Recents recents() {
        return new Recents(new JsonFile<Recents.Data>(new File(dir, "recents.json"), Recents.Data.class, NOW));
    }

    private static ModCard card(String slug, String thumb) {
        ModCard c = new ModCard();
        c.slug = slug;
        c.title = "Title " + slug;
        c.thumb = thumb;
        c.tags = new ArrayList<String>(Collections.singletonList("pvp"));
        return c;
    }

    private void install(Library library, String slug, String file, long at) throws IOException {
        Library.Entry e = new Library.Entry();
        e.slug = slug;
        e.title = "Installed " + slug;
        e.file = file;
        e.installedAt = at;
        Files.write(new File(dir, file).toPath(), new byte[]{1});
        library.add(e);
    }

    private static List<String> slugs(List<ModCard> cards) {
        List<String> out = new ArrayList<String>();
        for (ModCard c : cards) out.add(c.slug);
        return out;
    }

    @Test
    void newestFirstOneCardPerPackAndOnlyFilesStillThere() throws IOException {
        Library library = new Library(new File(dir, "library.json"));
        install(library, "a", "A.zip", 1);
        install(library, "b", "B.zip", 2);
        install(library, "a", "A red.zip", 3); // a recolor of a: a moves up, once
        install(library, "gone", "Gone.zip", 4);
        new File(dir, "Gone.zip").delete();
        Recents recents = recents();
        recents.push(card("b", "https://x/b.jpg"));
        library.remember(card("a", "https://x/a.jpg"));

        Downloads downloads = new Downloads(library, recents, dir);
        List<String> missing = downloads.read(0);
        assertEquals(Arrays.asList("a", "b"), slugs(downloads.cards()));
        assertEquals("Title a", downloads.cards().get(0).title);
        assertEquals("Title b", downloads.cards().get(1).title); // from recently viewed
        assertEquals(Collections.<String>emptyList(), missing);

        // The card stays with the install: it paints after a restart without recents or a network.
        Library reopened = new Library(new File(dir, "library.json"));
        Recents none = new Recents(new JsonFile<Recents.Data>(new File(dir, "none.json"), Recents.Data.class, NOW));
        Downloads offline = new Downloads(reopened, none, dir);
        offline.read(0);
        assertEquals("Title b", offline.cards().get(1).title);
        assertEquals("https://x/b.jpg", offline.cards().get(1).thumb);
    }

    @Test
    void anOldInstallShowsItsTitleAndIsAskedAboutOnceAMinute() throws IOException {
        Library library = new Library(new File(dir, "library.json"));
        install(library, "old", "Old.zip", 1);
        Downloads downloads = new Downloads(library, recents(), dir);
        assertEquals(Collections.singletonList("old"), downloads.read(100_000));
        assertEquals("Installed old", downloads.cards().get(0).title);
        int revision = downloads.revision();
        assertEquals(Collections.<String>emptyList(), downloads.read(101_000));
        assertEquals(revision, downloads.revision(), "nothing changed, nothing to redraw");
        assertEquals(Collections.singletonList("old"), downloads.read(200_000));

        library.remember(card("old", "https://x/old.jpg"));
        downloads.read(201_000);
        assertEquals("Title old", downloads.cards().get(0).title);
    }

    @Test
    void aStubNeverReplacesAFullerCard() throws IOException {
        Library library = new Library(new File(dir, "library.json"));
        install(library, "a", "A.zip", 1);
        assertNull(library.bySlug("a").card);
        library.remember(card("a", "https://x/a.jpg"));
        ModCard stub = new ModCard();
        stub.slug = "a";
        stub.title = "a";
        library.remember(stub);
        assertNotNull(library.bySlug("a").card.thumb);
    }

    @Test
    void theDownloadsRowLeadsDiscoverAndRecentlyViewedDoesNotRepeatIt() {
        List<ModCard> downloads = Arrays.asList(card("a", null), card("b", null));
        List<ModCard> players = Collections.singletonList(card("p", null));
        List<ModCard> recents = Arrays.asList(card("b", null), card("c", null));
        Catalog.Home home = DiscoverSections.planHome(new Catalog.Home(), downloads, players, recents, null, false);
        assertEquals(DiscoverSections.DOWNLOADS, home.sections.get(0).id);
        assertEquals(DiscoverSections.PLAYERS, home.sections.get(1).id);
        assertEquals(DiscoverSections.RECENT, home.sections.get(2).id);
        assertEquals(Collections.singletonList("c"), slugs(home.sections.get(2).items));
        assertEquals(true, DiscoverSections.isLocal(DiscoverSections.DOWNLOADS));

        // Nothing downloaded: no row. Everything viewed already downloaded: no Recently viewed row.
        Catalog.Home none = DiscoverSections.planHome(new Catalog.Home(), Collections.<ModCard>emptyList(), null, recents, null, false);
        assertEquals(DiscoverSections.RECENT, none.sections.get(0).id);
        Catalog.Home all = DiscoverSections.planHome(new Catalog.Home(), recents, null, recents, null, false);
        assertEquals(1, all.sections.size());
    }
}
