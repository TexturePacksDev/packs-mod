package gg.texturepacks.mod.apply;

import gg.texturepacks.mod.gui.compat.Gfx;

/**
 * Seamless apply (review item 5): a resource reload that Packs starts keeps the current screen on
 * show (vanilla already draws the screen under its loading overlay while that fades in) with a
 * slim progress bar along the top edge, and ends without the Mojang loading screen and without a
 * fade in or out. {@code LoadingOverlayMixin} does the drawing; it only takes over the overlay of a
 * reload {@link PackApplier} armed, and only when the Seamless Apply setting is on and safe mode
 * is off. Without the hook (or when it fails) vanilla's loading screen shows as before.
 */
public final class SeamlessReload {
    /** Bar height in GUI pixels. */
    private static final int BAR_H = 2;
    private static final int TRACK = 0x66000000;
    private static final int FILL = 0xFFFFFFFF;

    private static boolean armed;
    /** Overlays taken over (tests, diagnostics). */
    public static volatile int claimed;
    /** Frames drawn by the hook (evidence that the mixin runs). */
    public static volatile long frames;
    /** Reloads the hook ended itself (no fade out). */
    public static volatile int finished;
    /** Reloads that fell back to vanilla's loading screen after an error in the hook. */
    public static volatile int fallbacks;

    private SeamlessReload() {
    }

    /** Around Packs' own {@code reloadResourcePacks()} call: the overlay it makes is ours. */
    static void arm(boolean on) {
        armed = on;
    }

    static void disarm() {
        armed = false;
    }

    /** Called from the overlay's constructor: true (once) when Packs asked for this reload. */
    public static boolean claim() {
        if (!armed) return false;
        armed = false;
        claimed++;
        return true;
    }

    /** The slim bar along the top edge: a dark track and a white fill, like vanilla's loading bar. */
    public static void drawBar(Gfx g, int width, float progress) {
        g.fill(0, 0, width, BAR_H, TRACK);
        int w = Math.round(width * Math.max(0f, Math.min(1f, progress)));
        if (w > 0) g.fill(0, 0, w, BAR_H, FILL);
    }
}
