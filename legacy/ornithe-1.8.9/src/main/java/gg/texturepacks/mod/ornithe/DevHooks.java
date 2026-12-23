package gg.texturepacks.mod.ornithe;

import net.minecraft.client.Minecraft;
import net.minecraft.client.options.KeyBinding;

/** Optional development smoke hook (dev classes are stripped from release jars). */
public interface DevHooks {
    void init(KeyBinding openKey);

    void tick(Minecraft mc);

    void afterFrame();

    final class Loader {
        private Loader() {
        }

        public static DevHooks load() {
            if (System.getProperty("packs.smoke", "").isEmpty()) return null;
            try {
                return (DevHooks) Class.forName(Boolean.getBoolean("packs.smoke.entry")
                                ? "gg.texturepacks.mod.ornithe.dev.EntrySmoke" : "gg.texturepacks.mod.ornithe.dev.OrnitheSmoke")
                        .getDeclaredConstructor().newInstance();
            } catch (Throwable ignored) {
                return null;
            }
        }
    }
}
