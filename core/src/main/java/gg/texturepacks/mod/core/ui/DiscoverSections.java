package gg.texturepacks.mod.core.ui;

import gg.texturepacks.mod.core.api.PackQuery;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Shared Discover home curation across every Minecraft version and loader:
 * <ul>
 *   <li>"Downloads" at the top: packs downloaded through the mod (omitted when empty);</li>
 *   <li>"Used by players here" next (omitted when empty; never mixed with enthusiast packs);</li>
 *   <li>"Recently viewed" local row, without packs already under Downloads (omitted when empty);</li>
 *   <li>Non-redundant catalog rows (drops generic Popular when Trending is present, appends distinct
 *       tag categories PvP, Bedwars, Overlays, and deduplicates across rows);</li>
 *   <li>Pack Enthusiasts category shown only to Pack Enthusiasts; non-enthusiasts instead see
 *       distinct Pack Enthusiast packs scattered across the catalog sections.</li>
 * </ul>
 */
public final class DiscoverSections {
    public static final String TRENDING = "trending";
    public static final String NEW = "new";
    public static final String POPULAR = "popular";
    public static final String ENTHUSIASTS = "enthusiasts";
    public static final String RECENT = "packs:recent";
    public static final String PLAYERS = "packs:players";
    public static final String DOWNLOADS = "packs:downloads";
    public static final String PVP = "pvp";
    public static final String BEDWARS = "bedwars";
    public static final String OVERLAY = "overlay";

    /** Most packs the Recently viewed row holds. */
    private static final int RECENT_ROW = 12;

    public static final List<String> CATEGORY_TAGS = Collections.unmodifiableList(
            Arrays.asList(PVP, BEDWARS, OVERLAY));

    private DiscoverSections() {
    }

    /** Local-only sections that have no server "See all" list behind them. */
    public static boolean isLocal(String id) {
        return RECENT.equals(id) || PLAYERS.equals(id) || DOWNLOADS.equals(id);
    }

    /** Plain English title for well-known section ids. */
    public static String englishName(String id) {
        if (TRENDING.equals(id)) return "Trending";
        if (NEW.equals(id)) return "New";
        if (POPULAR.equals(id)) return "Popular";
        if (ENTHUSIASTS.equals(id)) return "Pack Enthusiasts";
        if (PVP.equals(id)) return "PvP";
        if (BEDWARS.equals(id)) return "Bedwars";
        if (OVERLAY.equals(id)) return "Overlays";
        return "";
    }

    /** Builds the home sections without a Downloads row. */
    public static Catalog.Home planHome(Catalog.Home source, List<ModCard> playerPacks, List<ModCard> recents,
                                        Map<String, List<ModCard>> categories, boolean isEnthusiast) {
        return planHome(source, null, playerPacks, recents, categories, isEnthusiast);
    }

    /** Builds the displayed home sections from server home data, downloads, live player packs, recents and category rows. */
    public static Catalog.Home planHome(Catalog.Home source, List<ModCard> downloads, List<ModCard> playerPacks,
                                        List<ModCard> recents, Map<String, List<ModCard>> categories,
                                        boolean isEnthusiast) {
        if (source == null) return null;
        Catalog.Home out = new Catalog.Home();

        Set<String> downloaded = new HashSet<String>();
        if (downloads != null && !downloads.isEmpty()) {
            Catalog.Section downloadRow = new Catalog.Section();
            downloadRow.id = DOWNLOADS;
            downloadRow.items = new ArrayList<ModCard>(downloads);
            out.sections.add(downloadRow);
            for (ModCard c : downloads) downloaded.add(c.slug);
        }

        if (playerPacks != null && !playerPacks.isEmpty()) {
            Catalog.Section playersRow = new Catalog.Section();
            playersRow.id = PLAYERS;
            playersRow.items = new ArrayList<ModCard>(playerPacks);
            out.sections.add(playersRow);
        }

        List<ModCard> viewed = new ArrayList<ModCard>();
        if (recents != null) {
            for (ModCard c : recents) {
                if (viewed.size() < RECENT_ROW && c != null && !downloaded.contains(c.slug)) viewed.add(c);
            }
        }
        if (!viewed.isEmpty()) {
            Catalog.Section recentRow = new Catalog.Section();
            recentRow.id = RECENT;
            recentRow.items = viewed;
            out.sections.add(recentRow);
        }

        boolean hasTrending = false;
        for (Catalog.Section s : source.sections) {
            if (TRENDING.equals(s.id) && s.items != null && !s.items.isEmpty()) {
                hasTrending = true;
                break;
            }
        }

        List<ModCard> enthusiastPool = new ArrayList<ModCard>();
        Catalog.Section enthusiastsSection = null;
        List<Catalog.Section> catalogSections = new ArrayList<Catalog.Section>();
        for (Catalog.Section s : source.sections) {
            if (s.items == null || s.items.isEmpty()) continue;
            if (ENTHUSIASTS.equals(s.id)) {
                enthusiastsSection = copySection(s);
                for (ModCard c : s.items) {
                    if (c != null && c.enthusiast) enthusiastPool.add(c);
                }
                continue;
            }
            boolean versionedPopular = POPULAR.equals(s.id) && s.query != null && s.query.fmt != null;
            if (POPULAR.equals(s.id) && hasTrending && !versionedPopular) continue;
            catalogSections.add(copySection(s));
        }

        if (categories != null) {
            for (String tag : CATEGORY_TAGS) {
                List<ModCard> cards = categories.get(tag);
                if (cards == null || cards.isEmpty()) continue;
                Catalog.Section cat = new Catalog.Section();
                cat.id = tag;
                cat.title = englishName(tag);
                cat.query = new Catalog.SectionQuery();
                cat.query.sort = PackQuery.SORT_POPULAR;
                cat.query.tags = new ArrayList<String>(Collections.singletonList(tag));
                cat.items = new ArrayList<ModCard>(cards);
                catalogSections.add(cat);
            }
        }

        // Deduplicate visible cards across catalog sections (keeping fallback items at tail so wide grids stay full).
        Set<String> seen = new HashSet<String>();
        for (Catalog.Section s : catalogSections) {
            List<ModCard> fresh = new ArrayList<ModCard>(s.items.size());
            List<ModCard> fallback = new ArrayList<ModCard>();
            Set<String> inRow = new HashSet<String>();
            for (ModCard c : s.items) {
                if (c == null || c.slug == null || !inRow.add(c.slug)) continue;
                if (!seen.contains(c.slug)) fresh.add(c);
                else fallback.add(c);
            }
            fresh.addAll(fallback);
            s.items = fresh;
            int mark = Math.min(6, fresh.size());
            for (int i = 0; i < mark; i++) seen.add(fresh.get(i).slug);
        }

        // Non-enthusiasts: scatter distinct Pack Enthusiast packs across actual catalog sections.
        if (!isEnthusiast && !enthusiastPool.isEmpty() && !catalogSections.isEmpty()) {
            int cursor = 0;
            for (int rowIdx = 0; rowIdx < catalogSections.size(); rowIdx++) {
                Catalog.Section s = catalogSections.get(rowIdx);
                if (s.items.isEmpty()) continue;
                Set<String> present = new HashSet<String>();
                for (ModCard c : s.items) present.add(c.slug);
                int[] slots = (rowIdx % 2 == 0) ? new int[]{1, 3} : new int[]{2, 4};
                int inserted = 0;
                for (int slot : slots) {
                    if (inserted >= 2 || slot > s.items.size()) break;
                    ModCard pick = nextEnthusiast(enthusiastPool, present, cursor);
                    if (pick == null) break;
                    cursor = (enthusiastPool.indexOf(pick) + 1) % enthusiastPool.size();
                    s.items.add(slot, pick);
                    present.add(pick.slug);
                    inserted++;
                }
            }
        }

        out.sections.addAll(catalogSections);

        if (isEnthusiast && enthusiastsSection != null && !enthusiastsSection.items.isEmpty()) {
            out.sections.add(enthusiastsSection);
        }
        return out;
    }

    private static ModCard nextEnthusiast(List<ModCard> pool, Set<String> present, int start) {
        int n = pool.size();
        for (int i = 0; i < n; i++) {
            ModCard c = pool.get((start + i) % n);
            if (c != null && c.slug != null && !present.contains(c.slug)) return c;
        }
        return null;
    }

    private static Catalog.Section copySection(Catalog.Section s) {
        Catalog.Section copy = new Catalog.Section();
        copy.id = s.id;
        copy.title = s.title;
        copy.query = s.query;
        copy.items = new ArrayList<ModCard>(s.items);
        return copy;
    }
}
