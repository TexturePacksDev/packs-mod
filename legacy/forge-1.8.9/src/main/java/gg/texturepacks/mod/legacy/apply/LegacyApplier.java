package gg.texturepacks.mod.legacy.apply;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.install.ApplyHistory;
import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.gui.Toasts;
import gg.texturepacks.mod.legacy.gui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.resources.ResourcePackRepository;
import net.minecraft.client.settings.GameSettings;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Changes the selected resource packs on 1.8.9 (SPEC section 4, "Apply"), with the rules of the
 * modern line: the new pack goes on top of the selected stack (the others stay; an older file of
 * the same pack swaps out), changes are debounced into ONE reload, a change that ends where it
 * started reloads nothing, old files are deleted after the reload, every change can be undone.
 * <p>
 * 1.8.9 differences: the repository does not rescan the folder on reload, so a new file is
 * scanned first ({@code updateRepositoryEntriesAll}, what the vanilla Resource Packs screen does
 * when it opens); and {@code refreshResources()} is synchronous, freezing the game until the new
 * textures are loaded. So before it runs, one frame with an "Applying" panel is drawn and shown,
 * and the reload starts at the start of the next client tick (where vanilla's own Resource Packs
 * screen reloads, outside the frame's render section). Client thread only.
 * <p>
 * Screens ask {@link #isSelected} for every row on every frame: the answer comes from a set that is
 * rebuilt only when the {@link #generation()} changes (a Packs change, or any resource reload,
 * vanilla's Resource Packs screen included).
 */
public final class LegacyApplier {
    private static final long DEBOUNCE_MS = 150;
    private static final LegacyApplier INSTANCE = new LegacyApplier();

    /** Called on the client thread when the requested stack is live (or already was). */
    public interface Done {
        void onDone(boolean changed, long reloadMs);
    }

    private static final class Batch {
        final List<Done> callbacks = new ArrayList<Done>();
        final List<String> deleteAfter = new ArrayList<String>();
        String toastPack;
        String toastKey;
        long toastClickNanos;
    }

    private List<String> pending;
    private long dueAt;
    private Batch next = new Batch();
    /** The reload is armed: the Applying frame is being drawn; it runs at the next frame start. */
    private boolean armed;
    private int armedFrames;
    private String applyingTitle;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<Runnable>();
    private int reloads;
    private long lastReloadMs = -1;
    private long lastClickToAppliedMs = -1;
    /** Bumped whenever the stack the screens show may have changed. */
    private int generation;
    private int selectedGeneration = -1;
    private final Set<String> selected = new HashSet<String>();
    private int undoGeneration = -1;
    private boolean undoable;

    private LegacyApplier() {
    }

    public static LegacyApplier get() {
        return INSTANCE;
    }

    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    public void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    private static ResourcePackRepository repo() {
        return Minecraft.getMinecraft().getResourcePackRepository();
    }

    /** The selected stack as pack ids ("file/<name>"), bottom first (the order 1.8.9 loads them). */
    public static List<String> liveStack() {
        List<String> out = new ArrayList<String>();
        for (ResourcePackRepository.Entry e : repo().getRepositoryEntries()) out.add(PackStack.fileId(e.getResourcePackName()));
        return out;
    }

    /** The stack the player will see: the pending one, else the game's selection. */
    public List<String> stack() {
        if (pending != null) return new ArrayList<String>(pending);
        return liveStack();
    }

    /** Changes whenever the selected stack (pending or live) may have changed. */
    public int generation() {
        return generation;
    }

    /** Any resource reload (ours, vanilla's Resource Packs screen, a language change). */
    public void onResourcesReloaded() {
        generation++;
    }

    /** True when the file is in the stack the player will see (no allocation once cached). */
    public boolean isSelected(String fileName) {
        if (fileName == null) return false;
        if (selectedGeneration != generation) {
            selected.clear();
            for (String id : stack()) {
                String f = PackStack.fileName(id);
                if (f != null) selected.add(f);
            }
            selectedGeneration = generation;
        }
        return selected.contains(fileName);
    }

    /** File names of the selected packs (never deleted). */
    public Set<String> selectedFiles() {
        Set<String> out = new HashSet<String>();
        for (String id : liveStack()) out.add(PackStack.fileName(id));
        if (pending != null) {
            for (String id : pending) {
                String f = PackStack.fileName(id);
                if (f != null) out.add(f);
            }
        }
        return out;
    }

    public boolean busy() {
        return pending != null || armed || SeeThroughGuard.checking();
    }

    /** True in the frame whose image shows the Applying panel while the reload waits (smoke walk). */
    public boolean overlayDrawn() {
        return armed && armedFrames >= 1;
    }

    public int reloads() {
        return reloads;
    }

    public long lastReloadMs() {
        return lastReloadMs;
    }

    public long lastClickToAppliedMs() {
        return lastClickToAppliedMs;
    }

    private static ResourcePackRepository.Entry entry(String fileName) {
        if (fileName == null) return null;
        ResourcePackRepository.Entry ci = null;
        for (ResourcePackRepository.Entry e : repo().getRepositoryEntriesAll()) {
            String name = e.getResourcePackName();
            if (fileName.equals(name)) return e;
            if (ci == null && fileName.equalsIgnoreCase(name)) ci = e;
        }
        return ci;
    }

    /** True when the game knows a pack by this file (after a folder scan). */
    public boolean isAvailable(String fileName) {
        return entry(fileName) != null;
    }

    /** Rescans resourcepacks/ (new files only open their zip once), like the vanilla screen does. */
    public void rescan() {
        repo().updateRepositoryEntriesAll();
        generation++;
    }

    /** Vanilla's question for a pack made for another version, or null when it is a 1.8.9 pack. */
    public String[] incompatibleQuestion(String fileName) {
        ResourcePackRepository.Entry e = entry(fileName);
        if (e == null) return null;
        int fmt = e.func_183027_f();
        if (fmt == 1) return null;
        return new String[]{I18n.format("resourcePack.incompatible.confirm.title"),
                I18n.format(fmt > 1 ? "resourcePack.incompatible.confirm.new" : "resourcePack.incompatible.confirm.old")};
    }

    /**
     * Puts a file on top of the stack; {@code replaces} are older files of the same pack.
     *
     * @return false when the game does not accept the file as a pack
     */
    public boolean apply(String fileName, String title, Collection<String> replaces, boolean deleteReplaced,
                         long clickNanos, Done done) {
        String id = PackStack.fileId(fileName);
        if (!isAvailable(fileName)) rescan();
        if (!isAvailable(fileName)) return false;
        List<String> before = stack();
        List<String> replaceIds = new ArrayList<String>();
        if (replaces != null) {
            for (String f : replaces) {
                if (!f.equalsIgnoreCase(fileName)) replaceIds.add(PackStack.fileId(f));
            }
        }
        List<String> after = PackStack.putOnTop(PackStack.withoutAll(before, replaceIds, null), id, null);
        core().history().record(before, after, title, true, System.currentTimeMillis());
        if (deleteReplaced && replaces != null) {
            for (String f : replaces) {
                if (!f.equalsIgnoreCase(fileName)) next.deleteAfter.add(f);
            }
        }
        next.toastPack = title;
        next.toastKey = "packs.toast.applied";
        next.toastClickNanos = clickNanos;
        request(after, done, title);
        return true;
    }

    /** Takes a file out of the stack (the file stays). */
    public void remove(String fileName, String title, Done done) {
        List<String> before = stack();
        List<String> after = PackStack.without(before, PackStack.fileId(fileName), null);
        core().history().record(before, after, title, false, System.currentTimeMillis());
        next.toastPack = null;
        request(after, done, title);
    }

    public boolean canUndo() {
        PacksCore core = LegacyClient.coreOrNull();
        if (core == null) return false;
        // The history only changes through this class (each change bumps the generation).
        if (undoGeneration != generation) {
            undoable = core.history().canUndo(stack());
            undoGeneration = generation;
        }
        return undoable;
    }

    public ApplyHistory.Change lastChange() {
        PacksCore core = LegacyClient.coreOrNull();
        return core == null ? null : core.history().last();
    }

    /** Restores the stack from before the last Packs change. */
    public boolean undo(Done done) {
        ApplyHistory.Change change = core().history().undo(stack());
        if (change == null) return false;
        next.toastPack = change.title;
        next.toastKey = "packs.toast.undone";
        next.toastClickNanos = System.nanoTime();
        List<String> known = new ArrayList<String>();
        for (ResourcePackRepository.Entry e : repo().getRepositoryEntriesAll()) known.add(PackStack.fileId(e.getResourcePackName()));
        request(PackStack.available(change.before, known), done, change.title);
        return true;
    }

    private void request(List<String> stack, Done done, String title) {
        pending = stack;
        generation++;
        dueAt = System.currentTimeMillis() + DEBOUNCE_MS;
        applyingTitle = title;
        if (done != null) next.callbacks.add(done);
    }

    /** Every client tick: arms the debounced reload (the Applying frame is drawn first). */
    public void tick() {
        if (armed || pending == null) return;
        if (System.currentTimeMillis() < dueAt) return;
        List<String> current = liveStack();
        if (PackStack.same(current, availableOf(pending))) {
            // Asked for what is already live (apply then undo within the debounce): no reload at all.
            pending = null;
            generation++;
            Batch batch = next;
            next = new Batch();
            for (Done d : batch.callbacks) d.onDone(false, 0);
            afterReload(batch);
            return;
        }
        armed = true;
        armedFrames = 0;
    }

    /** End of a frame: draws the Applying panel while armed (this frame is shown during the freeze). */
    public void renderOverlay() {
        if (!armed) return;
        Minecraft mc = Minecraft.getMinecraft();
        ScaledResolution sr = new ScaledResolution(mc);
        Ui.setupOverlayProjection(mc, sr);
        String text = applyingTitle == null ? I18n.format("packs.get.applying")
                : I18n.format("packs.apply.applying", Ui.trim(applyingTitle, 200));
        int w = mc.fontRendererObj.getStringWidth(text) + 16;
        int x = (sr.getScaledWidth() - w) / 2;
        int y = sr.getScaledHeight() / 2 - 12;
        GlStateManager.disableDepth();
        Ui.tooltipPanel(x, y, w, 24);
        mc.fontRendererObj.drawStringWithShadow(text, x + 8, y + 8, 0xFFFFFF);
        GlStateManager.enableDepth();
        armedFrames++;
    }

    /**
     * Start of a client tick: once one Applying frame was drawn and shown, the (synchronous) reload
     * runs here, where vanilla's Resource Packs screen runs it (outside the render section, so the
     * framebuffer and a shader group are not in the middle of a frame).
     */
    public void tickStart() {
        if (!armed || armedFrames < 1) return;
        armed = false;
        execute(Minecraft.getMinecraft());
    }

    private static List<String> availableOf(List<String> wanted) {
        List<String> known = new ArrayList<String>();
        for (ResourcePackRepository.Entry e : repo().getRepositoryEntriesAll()) known.add(PackStack.fileId(e.getResourcePackName()));
        return PackStack.available(wanted, known);
    }

    private void execute(Minecraft mc) {
        ResourcePackRepository repo = mc.getResourcePackRepository();
        List<String> target = availableOf(pending);
        pending = null;
        Batch batch = next;
        next = new Batch();
        List<ResourcePackRepository.Entry> entries = new ArrayList<ResourcePackRepository.Entry>();
        for (String id : target) {
            ResourcePackRepository.Entry e = entry(PackStack.fileName(id));
            if (e != null) entries.add(e);
        }
        repo.setRepositories(entries);
        generation++;
        writeOptions(mc, repo);
        reloads++;
        long start = System.nanoTime();
        Log.info("Packs: reloading resources for " + entries.size() + " selected packs");
        Throwable error = null;
        try {
            mc.refreshResources();
        } catch (RuntimeException e) {
            error = e;
        }
        long now = System.nanoTime();
        long reloadMs = (now - start) / 1000000L;
        lastReloadMs = reloadMs;
        if (error != null) Log.warn("resource reload failed: " + error);
        if (batch.toastPack != null) {
            long total = (now - batch.toastClickNanos) / 1000000L;
            lastClickToAppliedMs = total;
            Log.info("Packs: applied, click to applied " + total + " ms (reload " + reloadMs + " ms)");
            // The title is cut first, so "applied in 1.4 s" still fits the two lines of the note.
            Toasts.show(I18n.format(batch.toastKey, Ui.trim(batch.toastPack, 110), seconds(total)));
        }
        for (Done d : batch.callbacks) d.onDone(true, reloadMs);
        afterReload(batch);
    }

    /** Old files leave once the reload let go of them; then the screens refresh. */
    private void afterReload(Batch batch) {
        final PacksCore core = LegacyClient.coreOrNull();
        if (core != null) {
            final List<String> delete = new ArrayList<String>(batch.deleteAfter);
            final Set<String> inUse = selectedFiles();
            final File dir = core.game().resourcePacksDir();
            core.executors().io(new Runnable() {
                @Override
                public void run() {
                    try {
                        for (String f : delete) {
                            if (!inUse.contains(f)) core.library().deleteManaged(dir, f);
                        }
                        core.library().retryDeletes(dir, inUse);
                    } catch (Exception e) {
                        Log.debug("cleanup after reload failed: " + e);
                    }
                }
            });
        }
        generation++;
        for (Runnable r : listeners) r.run();
    }

    /** options.txt as the vanilla 1.8.9 Resource Packs screen writes it. */
    private static void writeOptions(Minecraft mc, ResourcePackRepository repo) {
        GameSettings gs = mc.gameSettings;
        gs.resourcePacks.clear();
        gs.incompatibleResourcePacks.clear();
        for (ResourcePackRepository.Entry e : repo.getRepositoryEntries()) {
            gs.resourcePacks.add(e.getResourcePackName());
            if (e.func_183027_f() != 1) gs.incompatibleResourcePacks.add(e.getResourcePackName());
        }
        gs.saveOptions();
    }

    private static PacksCore core() {
        PacksCore core = LegacyClient.coreOrNull();
        if (core == null) throw new IllegalStateException("Packs core not ready");
        return core;
    }

    /** 1432 ms as "1.4". */
    public static String seconds(long millis) {
        return String.format(Locale.ROOT, "%.1f", millis / 1000.0);
    }
}
