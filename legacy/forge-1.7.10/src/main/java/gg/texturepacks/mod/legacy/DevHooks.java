package gg.texturepacks.mod.legacy;

import gg.texturepacks.mod.core.util.Log;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;

/**
 * The development smoke walk, loaded by name only when {@code -Dpacks.smoke} is set. Release jars
 * leave the walk (and the core's fixture server) out, so nothing here may name those classes.
 */
public interface DevHooks {
    void init(KeyBinding openKey);

    /** Client tick end. */
    void tick(Minecraft mc);

    /** Render tick end. */
    void afterFrame();

    final class Loader {
        private Loader() {
        }

        /** The smoke walk's hooks, or null in a normal game (or when the jar has no dev classes). */
        public static DevHooks load() {
            String dir = System.getProperty("packs.smoke");
            if (dir == null || dir.isEmpty()) return null;
            try {
                return (DevHooks) Class.forName(Boolean.getBoolean("packs.smoke.entry")
                        ? "gg.texturepacks.mod.legacy.dev.EntrySmoke" : "gg.texturepacks.mod.legacy.dev.DevSmoke$Hooks").newInstance();
            } catch (Throwable t) {
                Log.warn("packs.smoke is set, but this jar has no smoke walk: " + t);
                return null;
            }
        }
    }
}
