package gg.texturepacks.mod.core.api.dto;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/** Catalog responses (API.md "Catalog"). */
public final class Catalog {
    private Catalog() {
    }

    /**
     * Drops null cards and cards whose slug the mod could not put in a path (the server sends
     * them, so a bad one must never reach the render thread), repairs the rest; returns a non-null list.
     */
    static List<ModCard> cards(List<ModCard> list) {
        if (list == null) return new ArrayList<ModCard>();
        Iterator<ModCard> it = list.iterator();
        while (it.hasNext()) {
            ModCard c = it.next();
            if (c == null || !ModCard.isValidSlug(c.slug)) it.remove();
            else c.normalize();
        }
        return list;
    }

    static <T> List<T> nonNull(List<T> list) {
        if (list == null) return new ArrayList<T>();
        list.removeAll(Collections.singleton(null));
        return list;
    }

    /** {@code GET /mod/v1/home}. */
    public static class Home implements Normalizable {
        public List<Section> sections = new ArrayList<Section>();

        @Override
        public void normalize() {
            sections = nonNull(sections);
            Iterator<Section> it = sections.iterator();
            while (it.hasNext()) {
                Section s = it.next();
                s.normalize();
                if (s.items.isEmpty()) it.remove();
            }
        }
    }

    public static class Section implements Normalizable {
        /** trending, new, popular, enthusiasts */
        public String id;
        public String title;
        public List<ModCard> items = new ArrayList<ModCard>();
        /**
         * The list "See all" opens, exactly as the server built the row (optional; API.md
         * "Catalog"). Null means the mod falls back to its own mapping of the section id.
         */
        public SectionQuery query;

        @Override
        public void normalize() {
            if (id == null) id = "";
            title = title == null ? "" : gg.texturepacks.mod.core.util.Texts.plain(title);
            items = cards(items);
            if (query != null) query.normalize();
        }
    }

    /** The {@code /mod/v1/packs} parameters behind a home row. */
    public static class SectionQuery implements Normalizable {
        public String sort;
        /** Pack format filter, or null for every version. */
        public Integer fmt;
        /** only, hide, or null. */
        public String enthusiast;
        public List<Integer> res = new ArrayList<Integer>();
        public List<String> tags = new ArrayList<String>();

        @Override
        public void normalize() {
            res = nonNull(res);
            tags = nonNull(tags);
            if (fmt != null && fmt <= 0) fmt = null;
            if (enthusiast != null && !"only".equals(enthusiast) && !"hide".equals(enthusiast)) enthusiast = null;
        }
    }

    /** {@code GET /mod/v1/packs}. */
    public static class Page implements Normalizable {
        public List<ModCard> items = new ArrayList<ModCard>();
        /** Opaque cursor of the next page, null at the end. */
        public String next;
        public int total;

        @Override
        public void normalize() {
            items = cards(items);
            if (next != null && next.isEmpty()) next = null;
            if (total < items.size()) total = items.size();
        }
    }

    /** {@code GET /mod/v1/filters}. */
    public static class Filters implements Normalizable {
        public List<Integer> resolutions = new ArrayList<Integer>();
        public List<Tag> tags = new ArrayList<Tag>();
        /**
         * Sorts the server accepts. The live server sends {@code [{id, label}]}; plain ids are
         * accepted too. Read {@link #sortIds} after parsing.
         */
        public List<Object> sorts = new ArrayList<Object>();
        /** The sort ids (popular, trending, new, liked), filled by {@link #normalize}. */
        public transient List<String> sortIds = new ArrayList<String>();

        @Override
        public void normalize() {
            resolutions = nonNull(resolutions);
            tags = nonNull(tags);
            Iterator<Tag> it = tags.iterator();
            while (it.hasNext()) {
                Tag t = it.next();
                if (t.id == null || t.id.isEmpty()) it.remove();
                else if (t.label == null || t.label.isEmpty()) t.label = t.id;
            }
            sorts = nonNull(sorts);
            sortIds = new ArrayList<String>();
            for (Object o : sorts) {
                Object id = o instanceof Map ? ((Map<?, ?>) o).get("id") : o;
                if (id instanceof String && !((String) id).isEmpty()) sortIds.add((String) id);
            }
        }
    }

    public static class Tag {
        public String id;
        public String label;
        public int count;
    }

    /** {@code POST /mod/v1/packs/batch} and {@code GET /mod/v1/me/history}. */
    public static class Cards implements Normalizable {
        public List<ModCard> items = new ArrayList<ModCard>();

        @Override
        public void normalize() {
            items = cards(items);
        }
    }

    /** {@code POST /mod/v1/packs/identify}. */
    public static class Identify implements Normalizable {
        public Map<String, ModCard> matches;

        @Override
        public void normalize() {
            if (matches == null) {
                matches = new java.util.HashMap<String, ModCard>();
                return;
            }
            Iterator<Map.Entry<String, ModCard>> it = matches.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, ModCard> e = it.next();
                ModCard c = e.getValue();
                if (e.getKey() == null || c == null || !ModCard.isValidSlug(c.slug)) it.remove();
                else c.normalize();
            }
        }
    }

    /** {@code GET /mod/v1/packs/<slug>}. */
    public static class Detail implements Normalizable {
        public ModCard card;
        public String description;
        public List<Screenshot> screenshots = new ArrayList<Screenshot>();
        /** Eight item tile PNG URLs at 32 px. */
        public List<String> items = new ArrayList<String>();
        public long size;
        public List<Person> authors = new ArrayList<Person>();
        public Versions versions;
        public Recolors recolors;
        public InstallInfo install;
        public List<ModCard> related = new ArrayList<ModCard>();

        @Override
        public void normalize() {
            if (card != null) card.normalize();
            description = description == null ? "" : gg.texturepacks.mod.core.util.Texts.plain(description);
            screenshots = nonNull(screenshots);
            Iterator<Screenshot> shots = screenshots.iterator();
            while (shots.hasNext()) {
                if (shots.next().best() == null) shots.remove();
            }
            items = nonNull(items);
            authors = nonNull(authors);
            for (Person p : authors) {
                p.username = gg.texturepacks.mod.core.util.Texts.plain(p.username);
                p.name = gg.texturepacks.mod.core.util.Texts.plain(p.name);
                if (p.name == null) p.name = p.username == null ? "" : p.username;
            }
            if (versions != null && versions.creatorBuilds == null) versions.creatorBuilds = new ArrayList<Integer>();
            if (recolors != null) recolors.site = nonNull(recolors.site);
            related = cards(related);
        }
    }

    public static class Screenshot {
        public String w480;
        public String w960;
        public String w1280;

        /** The 960 wide image, or the closest one the server sent. */
        public String best() {
            return w960 != null ? w960 : (w1280 != null ? w1280 : w480);
        }

        /** The 480 wide image for thumbnails, or the closest one. */
        public String small() {
            return w480 != null ? w480 : best();
        }
    }

    public static class Person {
        public String username;
        public String name;
        /** 8x8 Minecraft face PNG. */
        public String head;
    }

    public static class Versions {
        @com.google.gson.annotations.SerializedName("native")
        public int nativeFormat;
        public List<Integer> creatorBuilds = new ArrayList<Integer>();
    }

    public static class Recolors {
        public List<String> site = new ArrayList<String>();
    }

    public static class InstallInfo {
        public int fmt;
        /** native, creator-build, convert */
        public String mode;
        public boolean ready;
    }
}
