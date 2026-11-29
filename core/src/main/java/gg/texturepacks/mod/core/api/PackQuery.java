package gg.texturepacks.mod.core.api;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Parameters of {@code GET /mod/v1/packs}. Immutable; {@link #toQueryString()} is the cache key too. */
public final class PackQuery {
    public static final String SORT_POPULAR = "popular";
    public static final String SORT_TRENDING = "trending";
    public static final String SORT_NEW = "new";
    public static final String SORT_LIKED = "liked";

    public final String q;
    public final String sort;
    public final List<Integer> res;
    public final List<String> tags;
    public final Integer fmt;
    /** null, "only" or "hide". */
    public final String enthusiast;
    public final int limit;
    public final String cursor;

    private PackQuery(String q, String sort, List<Integer> res, List<String> tags, Integer fmt, String enthusiast, int limit, String cursor) {
        this.q = q == null ? "" : q.trim();
        this.sort = sort == null ? SORT_POPULAR : sort;
        this.res = Collections.unmodifiableList(new ArrayList<Integer>(res == null ? Collections.<Integer>emptyList() : res));
        this.tags = Collections.unmodifiableList(new ArrayList<String>(tags == null ? Collections.<String>emptyList() : tags));
        this.fmt = fmt;
        this.enthusiast = enthusiast;
        this.limit = Math.max(1, Math.min(100, limit));
        this.cursor = cursor;
    }

    public static PackQuery popular() {
        return new PackQuery("", SORT_POPULAR, null, null, null, null, 24, null);
    }

    public PackQuery withQuery(String text) {
        return new PackQuery(text, sort, res, tags, fmt, enthusiast, limit, null);
    }

    public PackQuery withSort(String newSort) {
        return new PackQuery(q, newSort, res, tags, fmt, enthusiast, limit, null);
    }

    public PackQuery withResolutions(List<Integer> resolutions) {
        return new PackQuery(q, sort, resolutions, tags, fmt, enthusiast, limit, null);
    }

    public PackQuery withTags(List<String> newTags) {
        return new PackQuery(q, sort, res, newTags, fmt, enthusiast, limit, null);
    }

    /** Only packs made for (or converted to) this pack format; null for all. */
    public PackQuery withFormat(Integer format) {
        return new PackQuery(q, sort, res, tags, format, enthusiast, limit, null);
    }

    public PackQuery withEnthusiast(String mode) {
        return new PackQuery(q, sort, res, tags, fmt, mode, limit, null);
    }

    public PackQuery withLimit(int newLimit) {
        return new PackQuery(q, sort, res, tags, fmt, enthusiast, newLimit, cursor);
    }

    public PackQuery withCursor(String next) {
        return new PackQuery(q, sort, res, tags, fmt, enthusiast, limit, next);
    }

    /** {@code ?q=..&sort=..}; parameters in a fixed order so equal queries share cache entries. */
    public String toQueryString() {
        StringBuilder sb = new StringBuilder();
        add(sb, "q", q.isEmpty() ? null : q);
        add(sb, "sort", sort);
        add(sb, "res", join(res));
        add(sb, "tags", join(tags));
        add(sb, "fmt", fmt == null ? null : String.valueOf(fmt));
        add(sb, "enthusiast", enthusiast);
        add(sb, "limit", String.valueOf(limit));
        add(sb, "cursor", cursor);
        return sb.toString();
    }

    private static void add(StringBuilder sb, String key, String value) {
        if (value == null || value.isEmpty()) return;
        sb.append(sb.length() == 0 ? '?' : '&').append(key).append('=').append(encode(value));
    }

    private static String join(List<?> values) {
        if (values.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (Object v : values) {
            if (sb.length() > 0) sb.append(',');
            sb.append(v);
        }
        return sb.toString();
    }

    static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PackQuery && ((PackQuery) o).toQueryString().equals(toQueryString());
    }

    @Override
    public int hashCode() {
        return toQueryString().hashCode();
    }

    @Override
    public String toString() {
        return toQueryString();
    }
}
