package gg.texturepacks.mod.apply;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.install.ApplyHistory;
import gg.texturepacks.mod.core.install.PackKinds;
import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.compat.HiddenPacks;
import gg.texturepacks.mod.gui.compat.Mc;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Changes the game's selected resource packs (SPEC section 4, "Apply"):
 * <ul>
 *   <li>a new full pack replaces the player's other full packs and stays under their overlays; a
 *       new overlay goes on top and keeps everything (an older file of the same pack is swapped
 *       out either way);</li>
 *   <li>changes are debounced and applied with ONE resource reload; several clicks in a row, or a
 *       change that ends where it started, never cause two reloads;</li>
 *   <li>the previous packs stay active until the new stack is loaded (vanilla's reload keeps
 *       drawing the old textures until it swaps);</li>
 *   <li>files the mod no longer needs are deleted after the reload, when Windows has released
 *       them, and queued when it has not;</li>
 *   <li>every change can be undone (one reload again).</li>
 * </ul>
 * options.txt is written the way the vanilla Resource Packs screen writes it. Main thread only.
 */
public final class PackApplier {
    private static final long DEBOUNCE_MS = 50;
    /** The toast names the time only below this (a slow reload is not something to show off). */
    public static final long TOAST_TIME_MAX_MS = 3_000L;
    private static final PackApplier INSTANCE = new PackApplier();

    /** Called on the main thread when the requested stack is live (or was already). */
    public interface Done {
        /**
         * @param changed  false when the stack was already what was asked (no reload happened)
         * @param reloadMs how long the resource reload took
         */
        void onDone(boolean changed, long reloadMs);
    }

    /**
     * What one reload carries: its toast and the files to delete once it let go of them. A change
     * requested while a reload runs goes into the next batch, so a second apply never takes over
     * the first one's toast or loses its old file.
     */
    private static final class Batch {
        final List<Done> callbacks = new ArrayList<Done>();
        final List<String> deleteAfter = new ArrayList<String>();
        /** Pack title for the toast after the reload, and the toast's text key. */
        String toastPack;
        String toastKey;
        long toastClickNanos;
        /** options.txt is written after the reload (the new file was selected by the reload's own scan). */
        boolean writeOptionsAfter;
        /** The stack this reload was asked for while some of its files were not scanned yet, else null. */
        List<String> discovering;
        /** True once this batch was reloaded a second time after a scan of Packs' own. */
        boolean rescanned;
        /** The pack id the last apply of this batch put on top, else null (checked after the reload). */
        String target;
        /** History entry recorded by the last apply of this batch, popped if the reload rejects it. */
        ApplyHistory.Change history;

        /** This batch, then {@code later}'s requests, as one (the later toast wins). */
        Batch then(Batch later) {
            callbacks.addAll(later.callbacks);
            deleteAfter.addAll(later.deleteAfter);
            if (later.toastPack != null) {
                toastPack = later.toastPack;
                toastKey = later.toastKey;
                toastClickNanos = later.toastClickNanos;
            }
            if (later.target != null) target = later.target;
            if (later.history != null) history = later.history;
            return this;
        }
    }

    private List<String> pending;
    private long dueAt;
    /** The batch the next reload will carry (filled by requests). */
    private Batch next = new Batch();
    private CompletableFuture<Void> reloading;
    /** The batch the running reload carries. */
    private Batch reloadingBatch;
    /** Ticks the running reload has gone on with no loading overlay left (a failed reload never finishes). */
    private int orphanTicks;
    /** That many ticks (10 s) without an overlay: the reload failed and the game rolled back without telling. */
    private static final int ORPHAN_TICKS = 200;
    private long reloadStartNanos;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<Runnable>();
    private int reloads;
    private long lastReloadMs = -1;
    private long lastClickToAppliedMs = -1;

    private PackApplier() {
    }

    public static PackApplier get() {
        return INSTANCE;
    }

    /** Runs after every finished change (screens refresh their Applied labels). */
    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    public void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    private static PackRepository repo() {
        return Minecraft.getInstance().getResourcePackRepository();
    }

    /** The stack the player will see: the pending one, else the game's selection (bottom first). */
    public List<String> stack() {
        if (pending != null) return new ArrayList<String>(pending);
        // A reload is on its way to a file the game has not scanned yet: that stack is the one asked for.
        List<String> parked = RepositoryHook.parked();
        if (parked != null) return parked;
        // Lunar Client's reload takes the parked stack without selecting the new file; until Packs
        // scans and reloads again, the stack asked for is still the one the player sees.
        List<String> discovering = discovering();
        if (discovering != null) return discovering;
        return new ArrayList<String>(repo().getSelectedIds());
    }

    /** The stack the running reload was asked for with files not scanned yet, else null. */
    private List<String> discovering() {
        return reloadingBatch == null || reloadingBatch.discovering == null ? null : new ArrayList<String>(reloadingBatch.discovering);
    }

    /** True when the file is (or is about to be) in the selected stack. */
    public boolean isSelected(String fileName) {
        return fileName != null && stack().contains(PackStack.fileId(fileName));
    }

    /** File names of the selected folder packs (never deleted). */
    public Set<String> selectedFiles() {
        Set<String> out = new HashSet<String>();
        for (String id : repo().getSelectedIds()) {
            String f = PackStack.fileName(id);
            if (f != null) out.add(f);
        }
        List<String> parked = RepositoryHook.parked();
        for (List<String> ids : java.util.Arrays.asList(pending, parked, discovering())) {
            if (ids == null) continue;
            for (String id : ids) {
                String f = PackStack.fileName(id);
                if (f != null) out.add(f);
            }
        }
        return out;
    }

    /** True while a change is on its way: the see-through check, the debounce or the reload. */
    public boolean busy() {
        return pending != null || reloading != null || SeeThroughGuard.checking() || checkingKinds();
    }

    /** True while an apply finds out which selected packs are overlays. */
    private static boolean checkingKinds() {
        PacksCore core = PacksClient.coreOrNull();
        return core != null && core.packKinds().busy();
    }

    /** Number of resource reloads Packs started this session (tests). */
    public int reloads() {
        return reloads;
    }

    public long lastReloadMs() {
        return lastReloadMs;
    }

    /** Click (Get or Apply) to the reload finishing, of the last toast, in ms (tests, STATE.md). */
    public long lastClickToAppliedMs() {
        return lastClickToAppliedMs;
    }

    /** True when the game knows a pack by this file (after a folder scan). */
    public boolean isAvailable(String fileName) {
        return repo().isAvailable(PackStack.fileId(fileName));
    }

    /**
     * Rescans resourcepacks/ so a file that just arrived becomes a pack the game knows. Vanilla
     * does the same scan when its Resource Packs screen opens and at the start of every reload.
     */
    public void rescan() {
        repo().reload();
    }

    /** Whether the game thinks the file is made for this version (vanilla asks before enabling one that is not). */
    public boolean isCompatible(String fileName) {
        Pack pack = repo().getPack(PackStack.fileId(fileName));
        return pack == null || pack.getCompatibility().isCompatible();
    }

    /**
     * Vanilla's own question for a pack made for another version ("made for an older" or "a newer
     * version"), or null when the game knows nothing against it.
     */
    public Component incompatibleQuestion(String fileName) {
        Pack pack = repo().getPack(PackStack.fileId(fileName));
        return pack == null || pack.getCompatibility().isCompatible() ? null : pack.getCompatibility().getConfirmation();
    }

    /**
     * Puts a file in the stack: a full pack takes the other full packs' place, an overlay goes on
     * top (see {@link PackStack#apply}). The packs are looked at off the game thread first, so the
     * stack changes a moment later ({@link #busy} covers that). {@code replaces} are older files of
     * the same pack: they leave the stack, and are deleted after the reload when
     * {@code deleteReplaced}.
     *
     * @param clickNanos when the player asked (the toast shows the time from there)
     * @return false when the game does not accept the file as a pack
     */
    public boolean apply(final String fileName, final String title, Collection<String> replaces,
                         final boolean deleteReplaced, final long clickNanos, final Done done) {
        final String id = PackStack.fileId(fileName);
        // A file the game has not seen yet is picked up by the reload's own folder scan (the
        // repository hook); only without the hook does it take a scan of its own first.
        boolean hook = RepositoryHook.active();
        if (!repo().isAvailable(id) && !hook) rescan();
        if (!repo().isAvailable(id) && !hook) return false;
        final List<String> older = replaces == null ? new ArrayList<String>() : new ArrayList<String>(replaces);
        core().packKinds().when(core(), () -> {
            List<String> ids = stack();
            ids.add(id);
            return ids;
        }, kinds -> select(fileName, title, older, deleteReplaced, clickNanos, done, kinds));
        return true;
    }

    private void select(String fileName, String title, List<String> replaces, boolean deleteReplaced,
                        long clickNanos, Done done, Map<String, PackKinds.Kind> kinds) {
        String id = PackStack.fileId(fileName);
        List<String> before = stack();
        List<String> replaceIds = new ArrayList<String>();
        for (String f : replaces) {
            if (!f.equalsIgnoreCase(fileName)) replaceIds.add(PackStack.fileId(f));
        }
        List<String> after = PackStack.apply(PackStack.withoutAll(before, replaceIds, required()), id, kinds,
                pinnedTop(), fixedIds());
        next.history = core().history().record(before, after, title, true, System.currentTimeMillis());
        // Recently applied (the quick switcher's list while signed out).
        gg.texturepacks.mod.core.install.Library.Entry applied = core().library().byFile(fileName);
        if (applied != null && applied.slug != null && applied.color == null) core().recents().applied(applied.slug);
        if (deleteReplaced) {
            for (String f : replaces) {
                if (!f.equalsIgnoreCase(fileName)) next.deleteAfter.add(f);
            }
        }
        next.toastPack = title;
        next.toastKey = "packs.toast.applied";
        next.toastClickNanos = clickNanos;
        next.target = id;
        request(after, done);
    }

    /**
     * The packs the player chose (the stack without the ones they cannot change: required and
     * fixed-position packs such as the game's own and a server's), bottom first.
     */
    public List<String> chosenStack() {
        return chosen(stack());
    }

    private static List<String> chosen(List<String> stack) {
        Set<String> fixed = fixedIds();
        List<String> out = new ArrayList<String>(stack.size());
        for (String id : stack) {
            if (!fixed.contains(id)) out.add(id);
        }
        return out;
    }

    /**
     * Switches to a saved stack (a server's pack profile) with one reload, keeping the packs the
     * player cannot change in place. Packs of the saved stack that are gone from the folder are
     * left out. Undo restores the stack from before.
     *
     * @return false when the stack already is what was saved (no reload)
     */
    public boolean switchTo(List<String> saved, String toastName, Done done) {
        List<String> before = stack();
        List<String> wanted = PackStack.available(saved, knownFor(saved));
        Set<String> fixed = fixedIds();
        List<String> wantedChosen = new ArrayList<String>(wanted.size());
        for (String id : wanted) {
            if (!fixed.contains(id)) wantedChosen.add(id);
        }
        if (PackStack.same(chosen(before), wantedChosen)) return false;
        Set<String> top = pinnedTop();
        List<String> after = new ArrayList<String>();
        for (String id : before) {
            if (fixed.contains(id) && !top.contains(id)) after.add(id);
        }
        after.addAll(wantedChosen);
        for (String id : before) {
            if (top.contains(id)) after.add(id);
        }
        core().history().record(before, after, toastName, true, System.currentTimeMillis());
        next.toastPack = toastName;
        next.toastKey = "packs.toast.switched";
        next.toastClickNanos = System.nanoTime();
        request(after, done);
        return true;
    }

    /** Required and fixed-position packs (the game's own resources, a server's packs). */
    private static Set<String> fixedIds() {
        Set<String> out = new HashSet<String>();
        for (Pack pack : repo().getAvailablePacks()) {
            if (pack.isRequired() || pack.isFixedPosition()) out.add(pack.getId());
        }
        return out;
    }

    /** Takes a file out of the stack (the file stays). */
    public void remove(String fileName, String title, Done done) {
        List<String> before = stack();
        List<String> after = PackStack.without(before, PackStack.fileId(fileName), required());
        core().history().record(before, after, title, false, System.currentTimeMillis());
        next.toastPack = null;
        request(after, done);
    }

    /** True when the last Packs change is still what the game shows. */
    public boolean canUndo() {
        PacksCore core = PacksClient.coreOrNull();
        return core != null && core.history().canUndo(stack());
    }

    /** The title of the change Undo would take back, or null. */
    public ApplyHistory.Change lastChange() {
        PacksCore core = PacksClient.coreOrNull();
        return core == null ? null : core.history().last();
    }

    /** Restores the stack from before the last Packs change. */
    public boolean undo(Done done) {
        ApplyHistory.Change change = core().history().undo(stack());
        if (change == null) return false;
        next.toastPack = change.title;
        next.toastKey = "packs.toast.undone";
        next.toastClickNanos = System.nanoTime();
        request(PackStack.available(change.before, knownFor(change.before)), done);
        return true;
    }

    /**
     * The game's pack ids, scanned again first when a file of {@code wanted} is missing: some
     * clients (Lunar Client) keep only the selected packs listed after a reload.
     */
    private Collection<String> knownFor(List<String> wanted) {
        Collection<String> known = repo().getAvailableIds();
        for (String id : wanted) {
            if (!known.contains(id) && PackStack.fileName(id) != null) {
                rescan();
                return repo().getAvailableIds();
            }
        }
        return known;
    }

    private void request(List<String> stack, Done done) {
        // A later change (undo, a profile) took the applied pack out again: nothing left to check.
        if (next.target != null && !stack.contains(next.target)) {
            next.target = null;
            if ("packs.toast.applied".equals(next.toastKey)) {
                next.toastPack = null;
                next.toastKey = null;
            }
        }
        pending = stack;
        dueAt = System.currentTimeMillis() + DEBOUNCE_MS;
        if (done != null) next.callbacks.add(done);
    }

    /** Every client tick: starts the debounced reload once nothing else is loading. */
    public void tick(Minecraft mc) {
        if (reloading != null) {
            watchReload(mc);
            return;
        }
        if (pending == null || checkingKinds()) return; // a second click is still being looked at
        if (System.currentTimeMillis() < dueAt || Screens.hasOverlay(mc)) return;
        execute(mc);
    }

    /**
     * A reload that fails (a pack the game cannot load) makes vanilla roll back with a reload of
     * its own and never completes the first one: once no loading overlay is left for a while, the
     * reload counts as failed, so Packs is not stuck as busy for the rest of the session.
     */
    private void watchReload(Minecraft mc) {
        if (reloading.isDone() || Screens.hasOverlay(mc)) {
            orphanTicks = 0;
            return;
        }
        if (++orphanTicks < ORPHAN_TICKS) return;
        Log.warn("Packs: the resource reload ended without finishing (the game rolled back after an error)");
        finish(reloadingBatch, new IllegalStateException("resource reload did not finish"));
    }

    private void execute(Minecraft mc) {
        PackRepository repo = mc.getResourcePackRepository();
        List<String> current = new ArrayList<String>(repo.getSelectedIds());
        Collection<String> known = repo.getAvailableIds();
        List<String> target = PackStack.available(pending, known);
        // Files the game has not scanned yet stay in the request: the reload's scan selects them.
        boolean discover = RepositoryHook.active() && target.size() < pending.size();
        List<String> wanted = discover ? new ArrayList<String>(pending) : target;
        pending = null;
        final Batch batch = next;
        next = new Batch();
        if (!discover && PackStack.same(current, target)) {
            // Asked for what is already live (apply then undo within the debounce): no reload at all.
            for (Done d : batch.callbacks) d.onDone(false, 0);
            afterReload(batch);
            return;
        }
        repo.setSelected(target);
        if (discover) {
            RepositoryHook.selectAfterDiscover(wanted);
            batch.writeOptionsAfter = true;
            batch.discovering = wanted;
        } else {
            writeOptions(mc, repo);
        }
        reloadStartNanos = System.nanoTime();
        startReload(mc, batch, wanted.size());
    }

    private void startReload(final Minecraft mc, final Batch batch, int selected) {
        reloads++;
        Log.info("Packs: reloading resources for " + selected + " selected packs");
        // Seamless apply: the loading overlay this call makes keeps the screen and shows a slim bar.
        PacksCore core = PacksClient.coreOrNull();
        SeamlessReload.arm(core != null && core.settings().seamlessApply && !gg.texturepacks.mod.safety.Hooks.off());
        final CompletableFuture<Void> future;
        final long call = System.nanoTime();
        try {
            future = mc.reloadResourcePacks();
        } finally {
            SeamlessReload.disarm();
        }
        // The folder scan and opening the packs run inside that call, on the game thread.
        Log.info("Packs: reload started, the game thread was held " + (System.nanoTime() - call) / 1_000_000L + " ms");
        reloading = future;
        reloadingBatch = batch;
        orphanTicks = 0;
        // Ignored when the watchdog already ended this reload.
        future.whenComplete((ignored, error) -> mc.execute(() -> {
            if (reloading == future) finish(batch, error);
        }));
    }

    private void finish(Batch batch, Throwable error) {
        long now = System.nanoTime();
        long reloadMs = (now - reloadStartNanos) / 1_000_000L;
        lastReloadMs = reloadMs;
        reloading = null;
        reloadingBatch = null;
        List<String> unscanned = RepositoryHook.takeParked();
        Minecraft mc = Minecraft.getInstance();
        if (error == null && rescanAndReload(mc, batch, unscanned != null)) return;
        if (batch.writeOptionsAfter) writeOptions(mc, mc.getResourcePackRepository());
        if (error != null) Log.warn("resource reload failed: " + error);
        boolean live = batch.target == null || mc.getResourcePackRepository().getSelectedIds().contains(batch.target);
        if (!live) {
            // The pack did not go live: its older version stays, no "applied" toast, and no broken Undo entry.
            batch.deleteAfter.clear();
            PacksCore core = PacksClient.coreOrNull();
            if (core != null && batch.history != null && core.history().last() == batch.history) {
                core.history().undo(batch.history.after);
            }
            Log.warn("Packs: " + batch.target + " is not selected after the reload");
        }
        if (batch.toastPack != null && !live) {
            net.minecraft.client.gui.screens.Screen open = Screens.current(mc);
            if (!(open instanceof gg.texturepacks.mod.gui.pack.PackScreen)) Mc.toast(Component.translatable("packs.get.not_a_pack"), null);
        } else if (batch.toastPack != null) {
            long total = (now - batch.toastClickNanos) / 1_000_000L;
            lastClickToAppliedMs = total;
            Log.info("Packs: applied, click to applied " + total + " ms (reload " + reloadMs + " ms)");
            // The time only when it was quick: a slow reload (big profile, slow PC) shows the plain line.
            boolean timed = "packs.toast.applied".equals(batch.toastKey) || "packs.toast.undone".equals(batch.toastKey);
            // The pack page says "Applied" in its own status row, and a toast there would sit on the
            // title (top right): no toast while a pack page (or its Recolor panel) is open.
            net.minecraft.client.gui.screens.Screen open = Screens.current(mc);
            boolean packPage = open instanceof gg.texturepacks.mod.gui.pack.PackScreen || open instanceof gg.texturepacks.mod.gui.pack.RecolorScreen;
            if (!packPage) Mc.toast(!timed || total < TOAST_TIME_MAX_MS ? Component.translatable(batch.toastKey, batch.toastPack, seconds(total))
                    : Component.translatable(batch.toastKey + ".plain", batch.toastPack), null);
        }
        for (Done d : batch.callbacks) d.onDone(true, reloadMs);
        // An open Resource Packs screen still shows the packs from before: its Done would put them back.
        if (!busy()) gg.texturepacks.mod.gui.compat.PackSelectionScreens.refreshOpen(mc);
        afterReload(batch);
    }

    /**
     * A reload that was to select files the game had not scanned yet, and ended without them:
     * the client's reload did not scan resourcepacks/, or re-read only the packs already selected
     * (Lunar Client). Packs scans itself and asks for the stack once more; the next tick reloads it
     * once the loading overlay is gone, and the batch (its toast, its callbacks, its old files) moves
     * to that reload. A file that a real scan does not take as a pack stays out, and the callbacks
     * see that.
     *
     * @param skipped true when the reload ended without any scan at all
     * @return true when a second reload is on its way
     */
    private boolean rescanAndReload(Minecraft mc, Batch batch, boolean skipped) {
        List<String> wanted = batch.discovering;
        if (wanted == null || batch.rescanned) return false;
        PackRepository repo = mc.getResourcePackRepository();
        List<String> missing = new ArrayList<String>(wanted);
        missing.removeAll(repo.getSelectedIds());
        if (missing.isEmpty()) return false;
        if (skipped) RepositoryHook.reloadSkipsScan();
        repo.reload();
        List<String> target = PackStack.available(wanted, repo.getAvailableIds());
        boolean found = false;
        for (String id : missing) {
            if (target.contains(id)) found = true;
        }
        if (!found) return false;
        // The reload's own scan ran and still missed the file: its listing is not to be trusted either.
        if (!skipped) RepositoryHook.reloadSkipsScan();
        batch.rescanned = true;
        batch.discovering = null;
        batch.writeOptionsAfter = false;
        // A change asked for during the reload was made from the stack asked for (it has the file,
        // see stack()): it goes ahead as asked. Else the stack this reload was for is asked for again.
        if (pending == null) pending = target;
        else if (batch.target != null && !pending.contains(batch.target)) {
            batch.target = null;
            if ("packs.toast.applied".equals(batch.toastKey)) {
                batch.toastPack = null;
                batch.toastKey = null;
            }
        }
        next = batch.then(next);
        dueAt = System.currentTimeMillis();
        return true;
    }

    /** Old files leave once the reload let go of them; then the screens refresh. */
    private void afterReload(Batch batch) {
        final PacksCore core = PacksClient.coreOrNull();
        if (core != null) {
            final List<String> delete = new ArrayList<String>(batch.deleteAfter);
            final Set<String> inUse = selectedFiles();
            final File dir = core.game().resourcePacksDir();
            core.executors().io(() -> {
                try {
                    for (String f : delete) {
                        // Still selected after its own reload means a later change (Undo) chose it
                        // again: it stays a Packs install. Locked files are queued by deleteManaged.
                        if (!inUse.contains(f)) core.library().deleteManaged(dir, f);
                    }
                    core.library().retryDeletes(dir, inUse);
                } catch (Exception e) {
                    Log.debug("cleanup after reload failed: " + e);
                }
            });
        }
        for (Runnable r : listeners) r.run();
    }

    /**
     * options.txt as vanilla's Resource Packs screen writes it: fixed-position packs and the
     * loader's hidden mod packs are not listed. Anything else and that screen's Done would see a
     * different list and reload again.
     */
    private static void writeOptions(Minecraft mc, PackRepository repo) {
        Options options = mc.options;
        options.resourcePacks.clear();
        options.incompatibleResourcePacks.clear();
        for (Pack pack : repo.getSelectedPacks()) {
            if (pack.isFixedPosition() || HiddenPacks.isHidden(pack)) continue;
            options.resourcePacks.add(pack.getId());
            if (!pack.getCompatibility().isCompatible()) options.incompatibleResourcePacks.add(pack.getId());
        }
        options.save();
    }

    private static Set<String> pinnedTop() {
        Set<String> out = new HashSet<String>();
        for (Pack pack : repo().getSelectedPacks()) {
            if (pack.isFixedPosition() && pack.getDefaultPosition() == Pack.Position.TOP) out.add(pack.getId());
        }
        return out;
    }

    private static Set<String> required() {
        Set<String> out = new HashSet<String>();
        for (Pack pack : repo().getAvailablePacks()) {
            if (pack.isRequired()) out.add(pack.getId());
        }
        return out;
    }

    private static PacksCore core() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) throw new IllegalStateException("Packs core not ready");
        return core;
    }

    /** 1432 ms as "1.4". */
    public static String seconds(long millis) {
        return String.format(Locale.ROOT, "%.1f", millis / 1000.0);
    }
}
