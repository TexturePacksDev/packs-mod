package gg.texturepacks.mod.apply;

import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.safety.Hooks;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.repository.PackRepository;

import java.util.List;

/**
 * Lets a pack file that just arrived be selected by the reload's own folder scan, so applying it
 * costs vanilla's one scan instead of a second one on the render thread first. The selection is
 * parked here; {@code PackRepositoryMixin} calls {@link #afterDiscover} at the end of
 * {@code PackRepository.reload()}, which {@code Minecraft.reloadResourcePacks()} runs before it
 * opens the selected packs. Without the mixin ({@link #active()} false) the applier scans first,
 * as before. The hook only counts as in place once its handler really ran (the game's first
 * folder scan at start runs it): a mixin whose injector matched nothing never claims to work.
 */
public final class RepositoryHook {
    /** Implemented by PackRepository through the mixin (kept for the mixin; not proof on its own). */
    public interface Hooked {
    }

    private static List<String> pending;
    private static volatile boolean ran;

    private RepositoryHook() {
    }

    /** True once the mixin's handler ran at the end of a repository scan (and not in safe mode). */
    public static boolean active() {
        return ran && !Hooks.off();
    }

    /** The stack to select once the next scan of the game's resource pack repository has run. */
    static void selectAfterDiscover(List<String> ids) {
        pending = ids;
    }

    /** Called by the mixin at the end of every PackRepository.reload() (the server's too: ignored). */
    public static void afterDiscover(PackRepository repo) {
        Hooks.repositoryCalls++;
        if (Hooks.off()) return;
        ran = true;
        List<String> ids = pending;
        if (ids == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || repo != mc.getResourcePackRepository()) return;
        pending = null;
        repo.setSelected(PackStack.available(ids, repo.getAvailableIds()));
    }
}
