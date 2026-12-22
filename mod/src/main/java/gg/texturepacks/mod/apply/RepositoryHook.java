package gg.texturepacks.mod.apply;

import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.safety.Hooks;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.repository.PackRepository;

import java.util.ArrayList;
import java.util.List;

/**
 * Lets a pack file that just arrived be selected by the reload's own folder scan, so applying it
 * costs vanilla's one scan instead of a second one on the render thread first. The selection is
 * parked here; {@code PackRepositoryMixin} calls {@link #afterDiscover} at the end of
 * {@code PackRepository.reload()}, which vanilla's {@code Minecraft.reloadResourcePacks()} runs
 * before it opens the selected packs. Without the mixin ({@link #active()} false) the applier scans
 * first, as before. The hook only counts as in place once its handler really ran (the game's first
 * folder scan at start runs it): a mixin whose injector matched nothing never claims to work.
 *
 * <p>Some clients (Lunar Client) reload resources without scanning the folder again. A Packs reload
 * that ends with its selection still parked proves that; {@link PackApplier} then scans itself and
 * reloads once more, and {@link #reloadSkipsScan()} turns the hook off for the rest of the session,
 * so later applies scan first and cost one reload again. Lunar Client is known from the start by the
 * class loader it runs the game in, so it never pays for the reload that finds that out.
 */
public final class RepositoryHook {
    /** Implemented by PackRepository through the mixin (kept for the mixin; not proof on its own). */
    public interface Hooked {
    }

    private static List<String> pending;
    private static volatile boolean ran;
    /** False on Lunar Client, or once a Packs reload ran without a folder scan (the client skips it). */
    private static volatile boolean reloadScans = !lunar(Minecraft.class.getClassLoader());

    private RepositoryHook() {
    }

    /** Lunar Client loads the game through its class loader named Genesis (seen in its stack traces). */
    private static boolean lunar(ClassLoader game) {
        boolean lunar = game != null && "Genesis".equals(game.getName());
        if (lunar) Log.info("Packs: Lunar Client, the resource pack folder is scanned before a reload");
        return lunar;
    }

    /**
     * True once the mixin's handler ran at the end of a repository scan, as long as the game's
     * reload is known to scan (and not in safe mode).
     */
    public static boolean active() {
        return ran && reloadScans && !Hooks.off();
    }

    /** The stack to select once the next scan of the game's resource pack repository has run. */
    static void selectAfterDiscover(List<String> ids) {
        pending = ids;
    }

    /** The parked stack (bottom first) while a reload has not scanned yet, else null. */
    static List<String> parked() {
        List<String> ids = pending;
        return ids == null ? null : new ArrayList<String>(ids);
    }

    /** Takes the parked stack back: null when the reload's scan already selected it. */
    static List<String> takeParked() {
        List<String> ids = pending;
        pending = null;
        return ids;
    }

    /** This client's resource reload does not scan resourcepacks/: Packs scans first from now on. */
    static void reloadSkipsScan() {
        if (!reloadScans) return;
        reloadScans = false;
        Log.info("Packs: this client reloads resources without scanning the resource pack folder; Packs scans it first from now on");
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
