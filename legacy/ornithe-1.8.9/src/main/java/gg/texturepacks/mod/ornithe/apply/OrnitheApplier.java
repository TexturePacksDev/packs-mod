package gg.texturepacks.mod.ornithe.apply;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.install.ApplyHistory;
import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.gui.Toasts;
import gg.texturepacks.mod.ornithe.gui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.GameOptions;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.client.resource.pack.ResourcePacks;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Changes the selected resource packs on Ornithe 1.8.9 with full parity: puts the new pack on top
 * of the selected stack, debounces changes into ONE reload, skips no-op reloads, deletes replaced
 * files after reload, supports Undo, and draws one "Applying" frame before the synchronous 1.8.9
 * reload runs at the next client tick start.
 */
public final class OrnitheApplier {
    private static final long DEBOUNCE_MS = 150;
    private static final OrnitheApplier INSTANCE = new OrnitheApplier();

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
    private boolean armed;
    private int armedFrames;
    private String applyingTitle;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<Runnable>();
    private int reloads;
    private long lastReloadMs = -1;
    private long lastClickToAppliedMs = -1;
    private int generation;
    private int selectedGeneration = -1;
    private final Set<String> selected = new HashSet<String>();
    private int undoGeneration = -1;
    private boolean undoable;

    private OrnitheApplier() {
    }

    public static OrnitheApplier get() {
        return INSTANCE;
    }

    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    public void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    private static ResourcePacks repo() {
        return Minecraft.getInstance().getResourcePacks();
    }

    public static List<String> liveStack() {
        List<String> out = new ArrayList<String>();
        for (ResourcePacks.UnopenedPack e : repo().getSelectedPacks()) out.add(PackStack.fileId(e.getName()));
        return out;
    }

    public List<String> stack() {
        if (pending != null) return new ArrayList<String>(pending);
        return liveStack();
    }

    public int generation() {
        return generation;
    }

    public void onResourcesReloaded() {
        generation++;
    }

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

    private static ResourcePacks.UnopenedPack entry(String fileName) {
        if (fileName == null) return null;
        ResourcePacks.UnopenedPack ci = null;
        for (ResourcePacks.UnopenedPack e : repo().getAvailablePacks()) {
            String name = e.getName();
            if (fileName.equals(name)) return e;
            if (ci == null && fileName.equalsIgnoreCase(name)) ci = e;
        }
        return ci;
    }

    public boolean isAvailable(String fileName) {
        return entry(fileName) != null;
    }

    public void rescan() {
        repo().reload();
        generation++;
    }

    public String[] incompatibleQuestion(String fileName) {
        ResourcePacks.UnopenedPack e = entry(fileName);
        if (e == null) return null;
        int fmt = e.getFormat();
        if (fmt == 1) return null;
        return new String[]{I18n.translate("resourcePack.incompatible.confirm.title"),
                I18n.translate(fmt > 1 ? "resourcePack.incompatible.confirm.new" : "resourcePack.incompatible.confirm.old")};
    }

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

    public void remove(String fileName, String title, Done done) {
        List<String> before = stack();
        List<String> after = PackStack.without(before, PackStack.fileId(fileName), null);
        core().history().record(before, after, title, false, System.currentTimeMillis());
        next.toastPack = null;
        request(after, done, title);
    }

    public boolean canUndo() {
        PacksCore core = OrnitheClient.coreOrNull();
        if (core == null) return false;
        if (undoGeneration != generation) {
            undoable = core.history().canUndo(stack());
            undoGeneration = generation;
        }
        return undoable;
    }

    public ApplyHistory.Change lastChange() {
        PacksCore core = OrnitheClient.coreOrNull();
        return core == null ? null : core.history().last();
    }

    public boolean undo(Done done) {
        ApplyHistory.Change change = core().history().undo(stack());
        if (change == null) return false;
        next.toastPack = change.title;
        next.toastKey = "packs.toast.undone";
        next.toastClickNanos = System.nanoTime();
        List<String> known = new ArrayList<String>();
        for (ResourcePacks.UnopenedPack e : repo().getAvailablePacks()) known.add(PackStack.fileId(e.getName()));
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

    public void tick() {
        if (armed || pending == null) return;
        if (System.currentTimeMillis() < dueAt) return;
        List<String> current = liveStack();
        if (PackStack.same(current, availableOf(pending))) {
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

    public void renderOverlay() {
        if (!armed) return;
        Minecraft mc = Minecraft.getInstance();
        Window sr = new Window(mc);
        Ui.setupOverlayProjection(mc, sr);
        String text = applyingTitle == null ? I18n.translate("packs.get.applying")
                : I18n.translate("packs.apply.applying", Ui.trim(applyingTitle, 200));
        int w = mc.textRenderer.getWidth(text) + 16;
        int x = (sr.getWidth() - w) / 2;
        int y = sr.getHeight() / 2 - 12;
        GlStateManager.disableDepthTest();
        Ui.tooltipPanel(x, y, w, 24);
        mc.textRenderer.drawWithShadow(text, x + 8, y + 8, 0xFFFFFF);
        GlStateManager.enableDepthTest();
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        armedFrames++;
    }

    public void tickStart() {
        if (!armed || armedFrames < 1) return;
        armed = false;
        execute(Minecraft.getInstance());
    }

    private static List<String> availableOf(List<String> wanted) {
        List<String> known = new ArrayList<String>();
        for (ResourcePacks.UnopenedPack e : repo().getAvailablePacks()) known.add(PackStack.fileId(e.getName()));
        return PackStack.available(wanted, known);
    }

    private void execute(Minecraft mc) {
        ResourcePacks repo = mc.getResourcePacks();
        List<String> target = availableOf(pending);
        pending = null;
        Batch batch = next;
        next = new Batch();
        List<ResourcePacks.UnopenedPack> entries = new ArrayList<ResourcePacks.UnopenedPack>();
        for (String id : target) {
            ResourcePacks.UnopenedPack e = entry(PackStack.fileName(id));
            if (e != null) entries.add(e);
        }
        repo.setSelectedPacks(entries);
        generation++;
        writeOptions(mc, repo);
        reloads++;
        long start = System.nanoTime();
        Log.info("Packs: reloading resources for " + entries.size() + " selected packs");
        Throwable error = null;
        try {
            mc.reloadResources();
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
            Toasts.show(I18n.translate(batch.toastKey, Ui.trim(batch.toastPack, 110), seconds(total)));
        }
        for (Done d : batch.callbacks) d.onDone(true, reloadMs);
        afterReload(batch);
    }

    private void afterReload(Batch batch) {
        final PacksCore core = OrnitheClient.coreOrNull();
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

    private static void writeOptions(Minecraft mc, ResourcePacks repo) {
        GameOptions gs = mc.options;
        gs.resourcePacks.clear();
        gs.incompatibleResourcePacks.clear();
        for (ResourcePacks.UnopenedPack e : repo.getSelectedPacks()) {
            gs.resourcePacks.add(e.getName());
            if (e.getFormat() != 1) gs.incompatibleResourcePacks.add(e.getName());
        }
        gs.save();
    }

    private static PacksCore core() {
        PacksCore core = OrnitheClient.coreOrNull();
        if (core == null) throw new IllegalStateException("Packs core not ready");
        return core;
    }

    public static String seconds(long millis) {
        return String.format(Locale.ROOT, "%.1f", millis / 1000.0);
    }
}
