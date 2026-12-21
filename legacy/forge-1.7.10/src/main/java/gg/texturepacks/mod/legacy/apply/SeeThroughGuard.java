package gg.texturepacks.mod.legacy.apply;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.install.SeeThrough;

/**
 * See-through check before a pack is applied on 1.7.10.
 * <p>
 * Minecraft 1.7.10 has no JSON block models and draws the solid block pass without alpha testing,
 * so neither texture alpha nor custom block models can make normally solid blocks see-through.
 * {@link #beforeApply} therefore proceeds immediately while preserving the full public API.
 */
public final class SeeThroughGuard {
    /** Texture alpha never makes a solid block see-through on 1.7.10. */
    public static final boolean TEXTURE_ALPHA = false;
    /** Preserved for API compatibility with the 1.8.9 line. */
    public static final boolean LEGACY_MODELS = true;

    /** The answer: true to go ahead (nothing found, or Apply anyway), false to leave the pack off. */
    public interface Then {
        void decided(boolean apply);
    }

    private static int checking;
    private static long lastCheckMs = -1;
    private static SeeThrough.Report lastReport;
    private static int asked;

    private SeeThroughGuard() {
    }

    /** True while a check runs before an apply (always false on 1.7.10). */
    public static boolean checking() {
        return checking > 0;
    }

    /** How long the last check took on its worker, in ms (smoke log). */
    public static long lastCheckMs() {
        return lastCheckMs;
    }

    /** The last check's answer (smoke checks), or null. */
    public static SeeThrough.Report lastReport() {
        return lastReport;
    }

    /** How many times the question was shown this session (smoke checks). */
    public static int asked() {
        return asked;
    }

    public static void beforeApply(final PacksCore core, final String fileName, final String title, final Then then) {
        then.decided(true);
    }
}
