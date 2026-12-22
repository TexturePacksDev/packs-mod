package gg.texturepacks.mod.legacy.gui.discover;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.PackQuery;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.cache.JsonCache;
import gg.texturepacks.mod.core.tasks.Cancellable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The pages of one list query. The first page goes through the stale-while-revalidate cache (it
 * paints from disk at once); later pages load when the grid scrolls near its end (infinite
 * scroll). Results arrive on the main thread and call {@link #onChange}.
 */
public final class ResultsModel {
    public final PackQuery query;
    /** A fixed list from this computer (the downloads), never paged or loaded. */
    public final boolean local;
    public final List<ModCard> items = new ArrayList<ModCard>();
    private final Set<String> slugs = new HashSet<String>();
    public String next;
    public int total;
    public boolean firstPage;
    public boolean loadingMore;
    public boolean offline;
    /** The first page failed (nothing to show). */
    public ApiException error;
    /** A later page failed: infinite scroll stops until {@link #retryMore}. */
    public ApiException moreError;
    /** Bumped when the list restarts, so answers for an older list are dropped. */
    private int generation;
    private Cancellable first;
    private Cancellable more;
    private Runnable onChange = NOTHING;
    private static final Runnable NOTHING = new Runnable() {
        @Override
        public void run() {
        }
    };
    private boolean cancelled;

    public ResultsModel(PackQuery query) {
        this.query = query;
        this.local = false;
    }

    private ResultsModel(List<ModCard> cards) {
        this.query = PackQuery.popular();
        this.local = true;
        add(cards);
        total = items.size();
        firstPage = true;
    }

    /** The downloads as a result list. */
    public static ResultsModel local(List<ModCard> cards) {
        return new ResultsModel(cards);
    }

    public void setOnChange(Runnable onChange) {
        this.onChange = onChange == null ? NOTHING : onChange;
    }

    public void start(PacksCore core) {
        Catalog.Page cached = core.json().peek(ApiClient.packsPath(query), Catalog.Page.class);
        if (cached != null) acceptFirst(cached);
        first = core.json().load(ApiClient.packsPath(query), Catalog.Page.class, PacksCore.LIST_MAX_AGE_MS,
                new JsonCache.Listener<Catalog.Page>() {
                    @Override
                    public void onData(Catalog.Page page, boolean fresh) {
                        if (cancelled) return;
                        acceptFirst(page);
                        onChange.run();
                    }

                    @Override
                    public void onError(ApiException e, boolean hasData) {
                        if (cancelled) return;
                        if (hasData) {
                            offline = e.isOffline();
                        } else {
                            error = e;
                        }
                        onChange.run();
                    }
                });
    }

    /**
     * The first page arrived (disk copy or a changed revalidation). When it only confirms what is
     * shown, later pages stay; when it changed, the list restarts from it (scroll is kept by the
     * caller, so the screen does not jump).
     */
    private void acceptFirst(Catalog.Page page) {
        if (firstPage && sameStart(page)) {
            total = page.total;
            return;
        }
        items.clear();
        slugs.clear();
        add(page.items);
        next = page.next;
        total = page.total;
        firstPage = true;
        error = null;
        // The list restarted: a page still loading belongs to the old list.
        generation++;
        if (more != null) more.cancel();
        more = null;
        loadingMore = false;
        moreError = null;
    }

    private boolean sameStart(Catalog.Page page) {
        if (page.items.size() > items.size()) return false;
        for (int i = 0; i < page.items.size(); i++) {
            if (!page.items.get(i).slug.equals(items.get(i).slug)) return false;
        }
        return true;
    }

    private void add(List<ModCard> cards) {
        for (ModCard c : cards) {
            if (slugs.add(c.slug)) items.add(c);
        }
    }

    public boolean hasMore() {
        return next != null;
    }

    /**
     * Loads the next page (one at a time); no-op at the end and after a failed page (the bottom
     * Retry calls {@link #retryMore}), so an outage never turns infinite scroll into a request loop.
     */
    public void loadMore(PacksCore core) {
        if (cancelled || loadingMore || moreError != null || next == null || !firstPage) return;
        loadingMore = true;
        final int gen = generation;
        final String cursor = next;
        final PackQuery nextQuery = query.withCursor(cursor);
        more = core.json().load(ApiClient.packsPath(nextQuery), Catalog.Page.class, PacksCore.LIST_MAX_AGE_MS,
                new JsonCache.Listener<Catalog.Page>() {
                    private boolean appended;

                    @Override
                    public void onData(Catalog.Page page, boolean fresh) {
                        if (cancelled || appended || gen != generation) return;
                        appended = true;
                        loadingMore = false;
                        if (cursor.equals(next)) {
                            add(page.items);
                            next = page.next;
                        }
                        onChange.run();
                    }

                    @Override
                    public void onError(ApiException e, boolean hasData) {
                        if (cancelled || appended || gen != generation) return;
                        loadingMore = false;
                        if (!hasData) moreError = e;
                        onChange.run();
                    }
                });
        onChange.run();
    }

    /** The bottom Retry: tries the failed page again, keeping everything loaded so far. */
    public void retryMore(PacksCore core) {
        moreError = null;
        loadMore(core);
    }

    public void cancel() {
        cancelled = true;
        if (first != null) first.cancel();
        if (more != null) more.cancel();
    }
}
