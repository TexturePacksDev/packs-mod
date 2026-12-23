package gg.texturepacks.mod.core.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What the versions share about Resource Packs screens that are not the game's own: mods and
 * custom clients (OneClient, Packed Packs, ...) put their own screen in its place. Those are
 * mostly recognised by what they replace; the class name is the second way, for clients that swap
 * the screen before Packs gets to see the vanilla one.
 */
public final class PackScreens {
    private static final String[] LISTS = {"resourcepack", "texturepack", "packedpack", "packselection", "packshell", "packorganizer"};
    private static final String[] SCREENS = {"screen", "gui", "menu"};
    /** Screens about packs that are not the list of packs. */
    private static final String[] OTHER = {"option", "config", "setting", "confirm", "prompt", "download", "progress",
            "warning", "error", "loading", "folder", "create", "edit", "convert", "server"};

    private static final int MARGIN = 4;

    private PackScreens() {
    }

    /** True when a class name reads like a Resource Packs screen of another mod or client. */
    public static boolean looksLikeOne(String className) {
        if (className == null || className.startsWith("gg.texturepacks.")) return false;
        String name = className.substring(className.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT).replace("_", "");
        return any(name, LISTS) && any(name, SCREENS) && !any(name, OTHER);
    }

    /**
     * Where Browse Packs goes on a screen that draws no vanilla buttons, so its layout cannot be
     * read: the top right corner, or for OneClient's own screen (account and settings are there)
     * the middle of its top bar.
     */
    public static Box corner(String className, int width, int full) {
        if (className != null && className.endsWith(".PackShellScreen")) return new Box((width - full) / 2, 2, full, 16);
        return new Box(width - 6 - full, 6, full, 20);
    }

    private static boolean any(String name, String[] parts) {
        for (String p : parts) {
            if (name.contains(p)) return true;
        }
        return false;
    }

    /** A rectangle on the screen in GUI pixels. */
    public static final class Box {
        public final int x;
        public final int y;
        public final int w;
        public final int h;

        public Box(int x, int y, int w, int h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        public boolean contains(int px, int py) {
            return px >= x && py >= y && px < x + w && py < y + h;
        }

        /** True when the two are closer than one pixel. */
        public boolean touches(Box o) {
            return x < o.x + o.w + 1 && x + w + 1 > o.x && y < o.y + o.h + 1 && y + h + 1 > o.y;
        }
    }

    /**
     * Where Browse Packs goes on a Resource Packs screen with a layout Packs does not know: in the
     * free strip above the highest buttons, its right edge on theirs, clear of the centred title.
     * Without a strip: in a gap of the top row of buttons, else anywhere free near the top right.
     *
     * @param taken  the screen's buttons (ones outside the window are ignored)
     * @param titleW the width of the screen's title, centred over the buttons
     * @param full   the width with the label
     * @param icon   the width without it, when the label does not fit
     */
    public static Box header(int width, int height, Iterable<Box> taken, int titleW, int full, int icon) {
        int left = width;
        int right = 0;
        int top = height;
        for (Box b : taken) {
            if (b.x < 0 || b.y < 0 || b.x + b.w > width || b.y + b.h > height) continue;
            left = Math.min(left, b.x);
            right = Math.max(right, b.x + b.w);
            top = Math.min(top, b.y);
        }
        int strip = right > left ? top : 0;
        // At most a vanilla button's height, at least what the font and the icon need.
        int h = Math.min(20, strip - 2);
        if (h >= 16) {
            int y = Math.min(6, (strip - h) / 2);
            int titleRight = (left + right) / 2 + (titleW + 1) / 2 + 6;
            Box label = new Box(right - full, y, full, h);
            if (label.x >= titleRight && free(label, taken)) return label;
            Box small = new Box(right - icon, y, icon, h);
            if (small.x >= titleRight && free(small, taken)) return small;
        }
        Box gap = gap(width, taken, (width + titleW) / 2 + 6, full, icon);
        if (gap != null) return gap;
        // The first free place for the icon from the top right corner.
        for (int y = 4; y + 20 <= height - 4; y += 24) {
            for (int x = width - icon - 4; x >= width / 2; x -= 4) {
                Box b = new Box(x, y, icon, 20);
                if (free(b, taken)) return b;
            }
        }
        return new Box(Math.max(0, width - icon - 4), 4, icon, 20);
    }

    /** The rightmost gap in the top row of buttons that holds the label, else the icon; or null. */
    private static Box gap(int width, Iterable<Box> taken, int titleRight, int full, int icon) {
        Box first = null;
        for (Box b : taken) {
            if (b.h >= 16 && b.h <= 24 && b.y >= 0 && b.y <= 48 && (first == null || b.y < first.y)) first = b;
        }
        if (first == null) return null;
        List<Box> row = new ArrayList<Box>();
        for (Box b : taken) {
            if (b.y < first.y + first.h && b.y + b.h > first.y) row.add(b);
        }
        for (int w : new int[]{full, icon}) {
            Box best = null;
            for (Box b : row) {
                // The space between b and what is left of it.
                int from = 0;
                for (Box o : row) {
                    if (o != b && o.x < b.x) from = Math.max(from, o.x + o.w);
                }
                int space = b.x - from;
                if (space < w + 2 * MARGIN) continue;
                int x = space <= w + 24 ? from + (space - w) / 2 : b.x - 2 * MARGIN - w;
                Box box = new Box(x, first.y, w, Math.min(20, first.h));
                boolean overTitle = x < titleRight && x + w > width - titleRight;
                if (!overTitle && free(box, taken) && (best == null || x > best.x)) best = box;
            }
            if (best != null) return best;
        }
        return null;
    }

    private static boolean free(Box box, Iterable<Box> taken) {
        for (Box b : taken) {
            if (box.touches(b)) return false;
        }
        return true;
    }
}
