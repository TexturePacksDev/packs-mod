package gg.texturepacks.mod.gui.discover;

import gg.texturepacks.mod.core.api.PackQuery;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.ui.DiscoverSections;
import gg.texturepacks.mod.gui.Colors;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;

/** Home section ids to translated names and to the list query behind "See all". */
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

    /** True for local-only sections that have no server "See all" list behind them. */
    public static boolean isLocal(String id) {
        return DiscoverSections.isLocal(id);
    }

    public static Component name(Catalog.Section section) {
        return name(section.id, section.title);
    }

    /**
     * {@code packs.section.<id>} when the server's title is the plain name of a row we know;
     * otherwise the server's own title, because it says more (for example "Popular for 1.21.11").
     */
    public static Component name(String id, String serverTitle) {
        if (RECENT.equals(id)) return Component.translatable("packs.section.recent");
        if (PLAYERS.equals(id)) return Component.translatable("packs.section.players");
        if (DOWNLOADS.equals(id)) return Component.translatable("packs.section.downloads");
        String key = "packs.section." + id;
        boolean known = id != null && !id.isEmpty() && Language.getInstance().has(key);
        boolean plain = serverTitle == null || serverTitle.isEmpty() || serverTitle.equalsIgnoreCase(DiscoverSections.englishName(id));
        if (known && plain) return Component.translatable(key);
        return Component.literal(serverTitle == null || serverTitle.isEmpty() ? String.valueOf(id) : serverTitle);
    }

    static String englishName(String id) {
        return DiscoverSections.englishName(id);
    }

    /** Gold only for Pack Enthusiasts (SPEC colour rule), white otherwise. */
    public static int color(Catalog.Section section) {
        return color(section.id);
    }

    public static int color(String id) {
        return ENTHUSIASTS.equals(id) ? Colors.GOLD : Colors.TEXT;
    }

    /**
     * Sets the Discover state to the full list behind a home section. When the server says which
     * query built the row ({@code section.query}), exactly that is applied; otherwise the mod maps
     * the id, and "Popular" only filters by version when the server's title says the row was
     * made for one (the server falls back to the general list when a version has too few packs).
     */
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
        }
    }
}
