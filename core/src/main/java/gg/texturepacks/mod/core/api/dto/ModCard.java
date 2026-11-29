package gg.texturepacks.mod.core.api.dto;

import java.util.Collections;
import java.util.List;

/** A pack as shown on a card (API.md "ModCard"). Public fields for Gson 2.2.4. */
public class ModCard implements Normalizable {
    /** What the mod accepts as a slug: the backend's pattern (src/mod/mod-input.ts), at most 200 characters. */
    public static final java.util.regex.Pattern SLUG = java.util.regex.Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,199}");

    public String slug;
    public String title;
    public Author author;
    /** Resolution in pixels (16 for 16x). */
    public int res;
    /** Native pack format. */
    public int fmt;
    /** Representative Minecraft version of the native format, for example "1.8.9". */
    public String ver;
    public List<String> tags;
    public long downloads;
    public long likes;
    public boolean enthusiast;
    /** Listed on the site but never downloadable (backend deviation A1: ModCard.exclusive). */
    public boolean exclusive;
    /** PNG icon URL (/mod/v1/img/64/...png). */
    public String icon;
    /** JPEG 16:9 thumbnail URL (/mod/v1/img/320/...jpg). */
    public String thumb;
    public String sha256;
    /** Last update, epoch seconds. */
    public long updated;

    public static class Author {
        public String name;
        public String username;
    }

    @Override
    public void normalize() {
        // Server text is drawn with the game's font: formatting codes must not recolour it.
        title = gg.texturepacks.mod.core.util.Texts.plain(title);
        if (title == null || title.isEmpty()) title = slug == null ? "" : slug;
        ver = ver == null ? "" : gg.texturepacks.mod.core.util.Texts.plain(ver);
        if (author != null) {
            author.name = gg.texturepacks.mod.core.util.Texts.plain(author.name);
            author.username = gg.texturepacks.mod.core.util.Texts.plain(author.username);
        }
        if (tags != null) tags.removeAll(java.util.Collections.singleton(null));
    }

    /** True when {@code slug} can be put in an API path safely. */
    public static boolean isValidSlug(String slug) {
        return slug != null && SLUG.matcher(slug).matches() && !slug.contains("..");
    }

    public List<String> tagsOrEmpty() {
        return tags == null ? Collections.<String>emptyList() : tags;
    }

    public String authorName() {
        return author == null ? "" : (author.name != null ? author.name : (author.username != null ? author.username : ""));
    }

    @Override
    public String toString() {
        return "ModCard{" + slug + "}";
    }
}
