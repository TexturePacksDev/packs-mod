package gg.texturepacks.mod.platform;

import java.nio.file.Path;
//? if fabric {
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
//?} else {
/*import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
*///?}

/**
 * Loader facts facade backed by {@link PlatformLoader}. Defaults to the built-in loader adapter
 * so early mixin-plugin calls work before mod initialization; additional loaders (e.g. Ornithe,
 * Forge, Quilt) can plug in via {@link #register(PlatformLoader)}.
 */
public final class Loader {
    private static volatile PlatformLoader active = defaultLoader();

    private Loader() {
    }

    /** Installs a custom loader backend (called by loader entrypoints or tests). */
    public static void register(PlatformLoader loader) {
        if (loader != null) active = loader;
    }

    public static String name() {
        return active.name();
    }

    public static String version() {
        return active.version();
    }

    public static String modVersion(String id) {
        return active.modVersion(id);
    }

    public static Path gameDir() {
        return active.gameDir();
    }

    public static boolean isLoaded(String id) {
        return active.isLoaded(id);
    }

    private static PlatformLoader defaultLoader() {
        return new PlatformLoader() {
            @Override
            public String name() {
                //? if fabric {
                return "fabric";
                //?} else {
                /*return "neoforge";
                *///?}
            }

            @Override
            public String version() {
                //? if fabric {
                return modVersion("fabricloader");
                //?} else {
                /*return modVersion("neoforge");
                *///?}
            }

            @Override
            public String modVersion(String id) {
                try {
                    //? if fabric {
                    ModContainer c = FabricLoader.getInstance().getModContainer(id).orElse(null);
                    return c == null ? "unknown" : c.getMetadata().getVersion().getFriendlyString();
                    //?} else {
                    /*return ModList.get().getModContainerById(id).map(c -> c.getModInfo().getVersion().toString()).orElse("unknown");
                    *///?}
                } catch (RuntimeException e) {
                    return "unknown";
                }
            }

            @Override
            public Path gameDir() {
                try {
                    //? if fabric {
                    return FabricLoader.getInstance().getGameDir();
                    //?} else {
                    /*return FMLPaths.GAMEDIR.get();
                    *///?}
                } catch (Throwable t) {
                    return null;
                }
            }

            @Override
            public boolean isLoaded(String id) {
                try {
                    //? if fabric {
                    return FabricLoader.getInstance().isModLoaded(id);
                    //?} else {
                    /*return ModList.get().isLoaded(id);
                    *///?}
                } catch (RuntimeException e) {
                    return false;
                }
            }
        };
    }
}
