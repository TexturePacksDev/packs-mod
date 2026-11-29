package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.legacy.apply.LegacyApplier;

/**
 * The short-lived Undo after an apply (SPEC section 4: "Applied <Pack> · Undo" for 8 s), shown
 * in the pack page's status row. State only; client thread.
 */
public final class Snackbar {
    public static final long SHOW_MS = 8000;

    private static String text;
    private static String slug;
    private static boolean undo;
    private static long until;

    private Snackbar() {
    }

    public static void show(String packSlug, String message, boolean withUndo) {
        slug = packSlug;
        text = message;
        undo = withUndo;
        until = System.currentTimeMillis() + SHOW_MS;
    }

    public static boolean active() {
        return text != null && System.currentTimeMillis() < until;
    }

    public static boolean undoFor(String packSlug) {
        return active() && undo && packSlug != null && packSlug.equals(slug) && LegacyApplier.get().canUndo();
    }

    public static String text() {
        return text;
    }

    public static void hide() {
        text = null;
    }

    public static boolean undo() {
        boolean done = LegacyApplier.get().undo(null);
        if (done) hide();
        return done;
    }
}
