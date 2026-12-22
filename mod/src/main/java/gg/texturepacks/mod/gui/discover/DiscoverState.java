package gg.texturepacks.mod.gui.discover;

import gg.texturepacks.mod.core.api.PackQuery;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * What Discover shows, remembered for the whole game session (SPEC section 4): query, sort,
 * filters, home or results, and the scroll of each. Main thread only.
 */
public final class DiscoverState {
    public static final List<String> SORTS = java.util.Arrays.asList(
            PackQuery.SORT_POPULAR, PackQuery.SORT_TRENDING, PackQuery.SORT_NEW, PackQuery.SORT_LIKED);
    public static final String ENTHUSIASTS_ALL = "all";
    public static final String ENTHUSIASTS_ONLY = "only";

    public static String query = "";
    public static String sort = PackQuery.SORT_POPULAR;
    public static final Set<Integer> resolutions = new TreeSet<Integer>();
    public static final Set<String> tags = new LinkedHashSet<String>();
    public static boolean myVersion;
    public static String enthusiasts = ENTHUSIASTS_ALL;
    /** True after "See all" or a sort change: the full list even without a query or filters. */
    public static boolean browsing;
    /** The home section whose "See all" opened the list (its name heads the results), or null. */
    public static String fromSection;
    /** That section's title as the server wrote it. */
    public static String fromTitle;

    /** True while "See all" of the Downloads row is open: the local list, no server query. */
    public static boolean downloads;

    public static double homeScroll;
    public static double resultsScroll;
    /** The loaded result pages, kept so reopening shows the same list at the same place. */
    public static ResultsModel results;

    private DiscoverState() {
    }

    public static boolean resultsMode() {
        return !query.trim().isEmpty() || activeFilters() > 0 || myVersion || browsing || downloads;
    }

    /**
     * Filters the player chose. {@link #myVersion} is left out: only a "See all" whose server query
     * asks for a version sets it, and version compatibility is never shown as a filter.
     */
    public static int activeFilters() {
        int n = resolutions.size() + tags.size();
        if (ENTHUSIASTS_ONLY.equals(enthusiasts)) n++;
        return n;
    }

    /**
     * True when the list to show is the downloads. A search, a filter or a sort leaves it for the
     * server's results.
     */
    public static boolean showsDownloads() {
        if (downloads && (!query.trim().isEmpty() || activeFilters() > 0 || browsing)) leaveDownloads();
        return downloads;
    }

    public static void leaveDownloads() {
        if (!downloads) return;
        downloads = false;
        fromSection = null;
        fromTitle = null;
    }

    /** Back to the home sections: clears the query, filters and sort. */
    public static void reset() {
        query = "";
        sort = PackQuery.SORT_POPULAR;
        resolutions.clear();
        tags.clear();
        myVersion = false;
        enthusiasts = ENTHUSIASTS_ALL;
        browsing = false;
        downloads = false;
        fromSection = null;
        fromTitle = null;
        resultsScroll = 0;
        if (results != null) results.cancel();
        results = null;
    }

    public static void clearFilters() {
        resolutions.clear();
        tags.clear();
        myVersion = false;
        enthusiasts = ENTHUSIASTS_ALL;
    }

    /** The list query for the current state. */
    public static PackQuery query(int packFormat) {
        PackQuery q = PackQuery.popular().withQuery(query).withSort(sort);
        if (!resolutions.isEmpty()) q = q.withResolutions(new ArrayList<Integer>(resolutions));
        if (!tags.isEmpty()) q = q.withTags(new ArrayList<String>(tags));
        if (myVersion) q = q.withFormat(packFormat);
        if (ENTHUSIASTS_ONLY.equals(enthusiasts)) q = q.withEnthusiast(enthusiasts);
        return q.withLimit(24);
    }
}
