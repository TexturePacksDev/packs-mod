package gg.texturepacks.mod.legacy.platform;

import gg.texturepacks.mod.core.platform.GameInfo;
import gg.texturepacks.mod.legacy.PacksLegacyMod;
import net.minecraft.client.Minecraft;
import net.minecraftforge.common.ForgeVersion;

import java.io.File;

/** {@link GameInfo} for Minecraft 1.8.9 on Forge. Pack format 1. */
public final class LegacyGameInfo implements GameInfo {
    private final File gameDir;
    private final File resourcePacksDir;

    /** Main thread (asks the game for its folders, no disk access). */
    public LegacyGameInfo() {
        Minecraft mc = Minecraft.getMinecraft();
        this.gameDir = mc.mcDataDir;
        // Launchers can move the folder: ask the game's repository, never assume gameDir/resourcepacks.
        this.resourcePacksDir = mc.getResourcePackRepository().getDirResourcepacks();
    }

    @Override
    public String modVersion() {
        return PacksLegacyMod.VERSION;
    }

    @Override
    public String mcVersion() {
        return "1.8.9";
    }

    @Override
    public int packFormat() {
        return 1;
    }

    @Override
    public String loader() {
        return "forge";
    }

    @Override
    public String loaderVersion() {
        return ForgeVersion.getVersion();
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
