package gg.texturepacks.mod.core.platform;

import java.io.File;
import java.util.Locale;

/** Facts about the running game, implemented by each Minecraft version. Cheap to call. */
public interface GameInfo {
    /** Version of the Packs mod, for example {@code 0.1.0}. */
    String modVersion();

    /** Minecraft version name, for example {@code 1.21.11} or {@code 26.3}. */
    String mcVersion();

    /** Major resource pack format of this game version, for example 75 for 1.21.11. */
    int packFormat();

    /** Loader id: {@code fabric}, {@code neoforge}, {@code forge}. */
    String loader();

    /** Loader version, for example {@code 0.20.1}. */
    String loaderVersion();

    /** The game directory (holds resourcepacks/ and options.txt). */
    File gameDir();

    /** Coarse operating system name sent in the sign-in challenge: windows, macos, linux or other. */
    default String os() {
        String name = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (name.contains("win")) return "windows";
        if (name.contains("mac") || name.contains("darwin")) return "macos";
        if (name.contains("linux") || name.contains("nux")) return "linux";
        return "other";
    }

    /** The folder Minecraft loads resource packs from. */
    default File resourcePacksDir() {
        return new File(gameDir(), "resourcepacks");
    }

    /** Folder for the mod's own state (settings, library manifest, caches). */
    default File packsDir() {
        return new File(gameDir(), "packs");
    }
}
