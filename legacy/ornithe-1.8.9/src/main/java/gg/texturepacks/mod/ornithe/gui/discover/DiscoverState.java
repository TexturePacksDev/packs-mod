package gg.texturepacks.mod.ornithe.gui.discover;

import gg.texturepacks.mod.core.api.PackQuery;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Session-persistent Discover state (query, sort, filters, scroll). */
public final class DiscoverState {
    public static final List<String> SORTS = Arrays.asList(
            PackQuery.SORT_POPULAR, PackQuery.SORT_TRENDING, PackQuery.SORT_NEW, PackQuery.SORT_LIKED);
    public static final String ENTHUSIASTS_ALL = "all";
    public static final String ENTHUSIASTS_ONLY = "only";

    public static String query = "";
    public static String sort = PackQuery.SORT_POPULAR;
    public static final Set<Integer> resolutions = new TreeSet<Integer>();
    public static final Set<String> tags = new LinkedHashSet<String>();
    public static boolean myVersion;
    public static String enthusiasts = ENTHUSIASTS_ALL;
    public static boolean browsing;
    public static String fromSection;
    public static String fromTitle;

    /** True while "See all" of the Downloads row is open: the local list, no server query. */
    public static boolean downloads;

    public static double homeScroll;
    public static double resultsScroll;
    public static ResultsModel results;

    private DiscoverState() {
    }

    public static boolean resultsMode() {
        return !query.trim().isEmpty() || activeFilters() > 0 || myVersion || browsing || downloads;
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

    /**
     * Filters the player chose. {@link #myVersion} is left out: only a "See all" whose server query asks for a
     * version sets it, and version compatibility is never shown as a filter.
     */
    public static int activeFilters() {
        int n = resolutions.size() + tags.size();
        if (ENTHUSIASTS_ONLY.equals(enthusiasts)) n++;
        return n;
    }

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

    public static PackQuery query(int packFormat) {
        PackQuery q = PackQuery.popular().withQuery(query).withSort(sort);
        if (!resolutions.isEmpty()) q = q.withResolutions(new ArrayList<Integer>(resolutions));
        if (!tags.isEmpty()) q = q.withTags(new ArrayList<String>(tags));
        if (myVersion) q = q.withFormat(packFormat);
        if (ENTHUSIASTS_ONLY.equals(enthusiasts)) q = q.withEnthusiast(enthusiasts);
        return q.withLimit(24);
    }
}
