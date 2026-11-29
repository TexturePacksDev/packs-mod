package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.apply.PackApplier;
import net.minecraft.network.chat.Component;

/**
 * The short-lived Undo after an apply or remove (SPEC section 4: "Applied <Pack> · Undo" for 8 s).
 * The pack page shows it in its own status block, under Get, as the green Applied line with an
 * Undo button; a floating panel covered buttons at small window sizes. The Library has its own
 * Undo button for longer. State only; main thread.
 */
public final class Snackbar {
    public static final long SHOW_MS = 8000;

    private static Component text;
    private static String slug;
    private static boolean undo;
    private static long until;

    private Snackbar() {
    }

    /** Shows the note for a pack's change for 8 s. */
    public static void show(String packSlug, Component message, boolean withUndo) {
        slug = packSlug;
        text = message;
        undo = withUndo;
        until = System.currentTimeMillis() + SHOW_MS;
    }

    public static boolean active() {
        return text != null && System.currentTimeMillis() < until;
    }

    /** True while the note is about this pack and offers Undo. */
    public static boolean undoFor(String packSlug) {
        return active() && undo && packSlug != null && packSlug.equals(slug) && PackApplier.get().canUndo();
    }

    public static Component text() {
        return text;
    }

    public static void hide() {
        text = null;
    }

    /** The Undo press: restores the stack from before the change (one reload). */
    public static boolean undo() {
        boolean done = PackApplier.get().undo(null);
        if (done) hide();
        return done;
    }
}
