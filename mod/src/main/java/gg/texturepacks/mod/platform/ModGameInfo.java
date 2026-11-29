package gg.texturepacks.mod.platform;

import gg.texturepacks.mod.core.platform.GameInfo;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;

import java.io.File;

/** {@link GameInfo} from the mod loader (Fabric or NeoForge, through {@link Loader}) and the game's constants. */
public final class ModGameInfo implements GameInfo {
    private final String modVersion;
    private final String mcVersion;
    private final String loaderVersion;
    private final File gameDir;
    private final File resourcePacksDir;

    /** Main thread (reads loader metadata and the game's resource pack folder, no disk access). */
    public ModGameInfo() {
        String own = Loader.modVersion("packs");
        // Our own version carries "+<mc>" in the jar name only; strip build metadata.
        int plus = own.indexOf('+');
        this.modVersion = plus > 0 ? own.substring(0, plus) : own;
        this.mcVersion = Loader.modVersion("minecraft");
        this.loaderVersion = Loader.version();
        java.nio.file.Path dir = Loader.gameDir();
        this.gameDir = dir != null ? dir.toFile() : Minecraft.getInstance().gameDirectory;
        // Launchers can move the folder with --resourcePackDir: ask the game, never assume gameDir/resourcepacks.
        this.resourcePacksDir = Minecraft.getInstance().getResourcePackDirectory().toFile();
    }

    @Override
    public String modVersion() {
        return modVersion;
    }

    @Override
    public String mcVersion() {
        return mcVersion;
    }

    /**
     * The running game's resource pack format, asked from the game at run time. The
     * {@code SharedConstants} fields are compile-time constants: javac copies them into this class,
     * so one jar on a neighbouring version (the 1.21.8 jar on 1.21.7) would report the format of
     * the version it was built against.
     */
    @Override
    public int packFormat() {
        int f = packFormat;
        if (f > 0) return f;
        //? if >=1.21.9 {
        f = SharedConstants.getCurrentVersion().packVersion(net.minecraft.server.packs.PackType.CLIENT_RESOURCES).major();
        //?} elif >=1.21.6 {
        /*f = SharedConstants.getCurrentVersion().packVersion(net.minecraft.server.packs.PackType.CLIENT_RESOURCES);
        *///?} else {
        /*f = SharedConstants.getCurrentVersion().getPackVersion(net.minecraft.server.packs.PackType.CLIENT_RESOURCES);
        *///?}
        packFormat = f;
        return f;
    }

    private volatile int packFormat;

    @Override
    public String loader() {
        return Loader.name();
    }

    @Override
    public String loaderVersion() {
        return loaderVersion;
    }

    @Override
    public File gameDir() {
        return gameDir;
    }

    @Override
    public File resourcePacksDir() {
        return resourcePacksDir;
    }
}
