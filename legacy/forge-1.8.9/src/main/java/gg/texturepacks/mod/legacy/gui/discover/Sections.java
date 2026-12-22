package gg.texturepacks.mod.legacy.gui.discover;

import gg.texturepacks.mod.core.api.PackQuery;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.ui.DiscoverSections;
import gg.texturepacks.mod.legacy.gui.Ui;

/** Home section ids to translated names and to the list query behind "See all" (as on modern). */
public final class Sections {
    public static final String TRENDING = DiscoverSections.TRENDING;
    public static final String NEW = DiscoverSections.NEW;
    public static final String POPULAR = DiscoverSections.POPULAR;
    public static final String ENTHUSIASTS = DiscoverSections.ENTHUSIASTS;
    public static final String RECENT = DiscoverSections.RECENT;
    public static final String PLAYERS = DiscoverSections.PLAYERS;
    public static final String DOWNLOADS = DiscoverSections.DOWNLOADS;
    public static final String PVP = DiscoverSections.PVP;
    public static final String BEDWARS = DiscoverSections.BEDWARS;
    public static final String OVERLAY = DiscoverSections.OVERLAY;

    private Sections() {
    }

    public static boolean isLocal(String id) {
        return DiscoverSections.isLocal(id);
    }

    /** The plain row name in the player's language, or the server's title when it says more. */
    public static String name(String id, String serverTitle) {
        if (RECENT.equals(id)) return Ui.tr("packs.section.recent");
        if (PLAYERS.equals(id)) return Ui.tr("packs.section.players");
        if (DOWNLOADS.equals(id)) return Ui.tr("packs.section.downloads");
        String key = "packs.section." + id;
        boolean known = id != null && !id.isEmpty() && Ui.has(key);
        boolean plain = serverTitle == null || serverTitle.isEmpty() || serverTitle.equalsIgnoreCase(englishName(id));
        if (known && plain) return Ui.tr(key);
        return serverTitle == null || serverTitle.isEmpty() ? String.valueOf(id) : serverTitle;
    }

    static String englishName(String id) {
        return DiscoverSections.englishName(id);
    }

    /** Gold only for Pack Enthusiasts, white otherwise. */
    public static int color(String id) {
        return ENTHUSIASTS.equals(id) ? Ui.GOLD : Ui.WHITE;
    }

    /** Sets the Discover state to the full list behind a home section (same rules as modern). */
    public static void applySeeAll(Catalog.Section section) {
        DiscoverState.reset();
        DiscoverState.browsing = true;
        DiscoverState.fromSection = section.id;
        DiscoverState.fromTitle = section.title;
        if (DOWNLOADS.equals(section.id)) {
            DiscoverState.browsing = false;
            DiscoverState.downloads = true;
            return;
        }
        Catalog.SectionQuery q = section.query;
        if (q != null) {
            if (q.sort != null && DiscoverState.SORTS.contains(q.sort)) DiscoverState.sort = q.sort;
            DiscoverState.myVersion = q.fmt != null;
            if (q.enthusiast != null) DiscoverState.enthusiasts = q.enthusiast;
            DiscoverState.resolutions.addAll(q.res);
            DiscoverState.tags.addAll(q.tags);
            return;
        }
        if (TRENDING.equals(section.id)) {
            DiscoverState.sort = PackQuery.SORT_TRENDING;
        } else if (NEW.equals(section.id)) {
            DiscoverState.sort = PackQuery.SORT_NEW;
        } else if (POPULAR.equals(section.id)) {
            DiscoverState.sort = PackQuery.SORT_POPULAR;
            String title = section.title == null ? "" : section.title.trim();
            DiscoverState.myVersion = !title.isEmpty() && !title.equalsIgnoreCase(englishName(POPULAR));
        } else if (ENTHUSIASTS.equals(section.id)) {
            DiscoverState.sort = PackQuery.SORT_POPULAR;
            DiscoverState.enthusiasts = DiscoverState.ENTHUSIASTS_ONLY;
        } else if (PVP.equals(section.id) || BEDWARS.equals(section.id) || OVERLAY.equals(section.id)) {
            DiscoverState.sort = PackQuery.SORT_POPULAR;
            DiscoverState.tags.add(section.id);
        }
    }
}
