package gg.texturepacks.mod.gui.compat;

import net.minecraft.server.packs.repository.Pack;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Packs that options.txt never lists although they are selected: loaders hide their mods' own
 * resource packs (Fabric API through {@code fabric$isHidden()} or {@code fabric_isHidden()}, which it
 * also uses to leave them out of vanilla's {@code Options.updateResourcePacks}; NeoForge through
 * {@code isHidden()}). Packs must
 * write options.txt the same way, or vanilla's Resource Packs screen sees a different list on Done
 * and reloads everything once more (the full loading screen). Found by name, so it works with
 * either loader, both or neither.
 */
public final class HiddenPacks {
    // Fabric API's older resource loader calls it fabric_isHidden, and leaves those packs out of
    // updateResourcePacks only from 1.21.6 on; before that vanilla lists them, so Packs must too.
    //? if >=1.21.6 {
    private static final String[] NAMES = {"fabric$isHidden", "fabric_isHidden", "isHidden"};
    //?} else {
    /*private static final String[] NAMES = {"fabric$isHidden", "isHidden"};
    *///?}
    private static final ConcurrentHashMap<Class<?>, Optional<Method>> CACHE =
            new ConcurrentHashMap<Class<?>, Optional<Method>>();

    private HiddenPacks() {
    }

    public static boolean isHidden(Pack pack) {
        Method m = method(pack);
        if (m == null) return false;
        try {
            return Boolean.TRUE.equals(m.invoke(pack));
        } catch (Throwable t) {
            return false;
        }
    }

    private static Method method(Pack pack) {
        return CACHE.computeIfAbsent(pack.getClass(), HiddenPacks::find).orElse(null);
    }

    private static Optional<Method> find(Class<?> type) {
        for (String name : NAMES) {
            try {
                Method m = type.getMethod(name);
                if (m.getReturnType() == boolean.class) {
                    m.setAccessible(true);
                    return Optional.of(m);
                }
            } catch (Throwable ignored) {
                // not this loader
            }
        }
        return Optional.empty();
    }
}
