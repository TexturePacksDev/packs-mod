package gg.texturepacks.mod.ornithe.platform;

import gg.texturepacks.mod.core.platform.GameInfo;
import gg.texturepacks.mod.ornithe.PacksOrnitheMod;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.Minecraft;

import java.io.File;
import java.util.Optional;

/** {@link GameInfo} for Minecraft 1.8.9 on Ornithe (Fabric Loader). Pack format 1. */
public final class OrnitheGameInfo implements GameInfo {
    private final File gameDir;
    private final File resourcePacksDir;
    private final String modVersion;
    private final String loaderVersion;

    /** Main thread (asks the game for its folders, no disk access). */
    public OrnitheGameInfo() {
        Minecraft mc = Minecraft.getInstance();
        this.gameDir = mc.gameDir;
        this.resourcePacksDir = mc.getResourcePacks().getDirectory();
        Optional<ModContainer> self = FabricLoader.getInstance().getModContainer(PacksOrnitheMod.MOD_ID);
        String resolved = self.isPresent() ? self.get().getMetadata().getVersion().getFriendlyString() : null;
        if (resolved != null && !resolved.isEmpty()) {
            int plus = resolved.indexOf('+');
            this.modVersion = plus > 0 ? resolved.substring(0, plus) : resolved;
        } else {
            this.modVersion = PacksOrnitheMod.VERSION;
        }
        Optional<ModContainer> loader = FabricLoader.getInstance().getModContainer("fabricloader");
        this.loaderVersion = loader.isPresent() ? loader.get().getMetadata().getVersion().getFriendlyString() : "unknown";
    }

    @Override
    public String modVersion() {
        return modVersion;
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
        return "ornithe";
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
