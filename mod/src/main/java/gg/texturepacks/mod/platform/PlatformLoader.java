package gg.texturepacks.mod.platform;

import java.nio.file.Path;

/**
 * Pluggable mod loader SPI (Fabric, NeoForge, Forge, Ornithe, Quilt, ...).
 * <p>
 * Loader entry points register an implementation at startup via {@link Loader#register(PlatformLoader)}.
 * Keeping loader queries behind this interface lets new loaders plug in without scattering loader
 * conditionals across feature code.
 */
public interface PlatformLoader {
    /** Short lowercase loader id ("fabric", "neoforge", "ornithe", "forge", ...). */
    String name();

    /** This loader's own version string ("unknown" if unavailable). */
    String version();

    /** Version of another loaded mod by id, or "unknown". */
    String modVersion(String id);

    /** The game instance folder (.minecraft or launcher profile), or null very early. */
    Path gameDir();

    /** True when a mod with {@code id} is loaded. */
    boolean isLoaded(String id);
}
