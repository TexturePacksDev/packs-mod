package gg.texturepacks.mod.ornithe.apply;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.install.ApplyHistory;
import gg.texturepacks.mod.core.install.PackKinds;
import gg.texturepacks.mod.core.install.PackMeta;
import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.core.install.SoundPacks;
import gg.texturepacks.mod.core.util.Io;
import gg.texturepacks.mod.core.util.Json;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.gui.Toasts;
import gg.texturepacks.mod.ornithe.gui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.GameOptions;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.client.resource.metadata.ResourcePackMetadata;
import net.minecraft.client.resource.pack.ResourcePack;
import net.minecraft.client.resource.pack.ResourcePacks;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Changes the selected resource packs on Ornithe 1.8.9 with full parity: puts the new pack on top
 * of the selected stack, debounces changes into ONE reload, skips no-op reloads, deletes replaced
 * files after reload, supports Undo, and draws one "Applying" frame before the synchronous 1.8.9
 * reload runs at the next client tick start.
 */
public final class OrnitheApplier {
    private static final long DEBOUNCE_MS = 50;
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
        /** The file the last apply of this batch put on top, else null. */
        String target;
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
    /** True when the last reload lost every pack (the game could not stitch the textures). */
    private boolean lastRolledBack;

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
                // File names compare without case, like the game's own lookup (Windows, macOS).
                if (f != null) selected.add(f.toLowerCase(Locale.ROOT));
            }
            selectedGeneration = generation;
        }
        return selected.contains(fileName.toLowerCase(Locale.ROOT));
    }

    public Set<String> selectedFiles() {
        Set<String> out = new HashSet<String>();
        for (String id : liveStack()) {
            String f = PackStack.fileName(id);
            if (f != null) out.add(f.toLowerCase(Locale.ROOT));
        }
        if (pending != null) {
            for (String id : pending) {
                String f = PackStack.fileName(id);
                if (f != null) out.add(f.toLowerCase(Locale.ROOT));
            }
        }
        return out;
    }

    public boolean busy() {
        return pending != null || armed || SeeThroughGuard.checking() || checkingKinds();
    }

    /** True while an apply finds out which selected packs are overlays. */
    private static boolean checkingKinds() {
        PacksCore core = OrnitheClient.coreOrNull();
        return core != null && core.packKinds().busy();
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

    /**
     * True when the last reload ended with no pack at all although packs were asked for: 1.8.9
     * clears every pack when it cannot stitch the textures. Packs then puts the packs from before back.
     */
    public boolean lastReloadRolledBack() {
        return lastRolledBack;
    }

    /**
     * The packs the game knows: the folder scan's list, then selected packs the scan does not list
     * (Lunar Client selects packs from subfolders of resourcepacks/ that way).
     */
    private static List<ResourcePacks.UnopenedPack> knownEntries() {
        List<ResourcePacks.UnopenedPack> out = new ArrayList<ResourcePacks.UnopenedPack>(repo().getAvailablePacks());
        Set<String> names = new HashSet<String>();
        for (ResourcePacks.UnopenedPack e : out) names.add(e.getName());
        for (ResourcePacks.UnopenedPack e : repo().getSelectedPacks()) {
            if (names.add(e.getName())) out.add(e);
        }
        return out;
    }

    private static List<String> knownIds() {
        List<String> known = new ArrayList<String>();
        for (ResourcePacks.UnopenedPack e : knownEntries()) known.add(PackStack.fileId(e.getName()));
        return known;
    }

    /**
     * Reads {@code pack_format} from the pack's {@code pack.mcmeta} using the core's lenient
     * {@link PackMeta} parser (tolerant of BOMs, comments, string numbers, and {@code supported_formats}),
     * closing any opened zip handle immediately so Windows can still delete replaced files.
     * Returns {@code 1} when format 1 is supported or {@code pack_format} is omitted inside a valid
     * {@code "pack"} object, or {@code -1} if {@code pack.mcmeta} is missing or unreadable.
     */
    private static int format(ResourcePacks.UnopenedPack e) {
        String name = e.getName();
        File file = new File(repo().getDirectory(), name);
        if (file.isDirectory()) {
            File metaFile = new File(file, "pack.mcmeta");
            if (!metaFile.isFile()) return -1;
            InputStream in = null;
            try {
                in = new FileInputStream(metaFile);
                String text = stripBom(new String(Io.readAll(in, 256 * 1024), Json.UTF8));
                return formatOf(PackMeta.parse(text));
            } catch (Exception ex) {
                return -1;
            } finally {
                closeQuietly(in);
            }
        }
        if (file.isFile()) {
            try {
                PackMeta meta = PackMeta.read(file);
                if (meta != null) return formatOf(meta);
            } catch (Exception ignored) {
            }
        }
        try {
            ResourcePack pack = e.open();
            if (pack != null) {
                ResourcePackMetadata section = pack.getMetadataSection(repo().metadataSerializers, "pack");
                if (section != null) return section.getFormat();
            }
            return e.getFormat();
        } catch (Exception ex) {
            return -1;
        } finally {
            if (!repo().getSelectedPacks().contains(e)) {
                e.close();
            }
        }
    }

    private static int formatOf(PackMeta meta) {
        if (meta == null) return -1;
        if (meta.supports(1)) return 1;
        if (meta.packFormat != null) return meta.packFormat.major;
        return 1;
    }

    private static String stripBom(String text) {
        return text != null && !text.isEmpty() && text.charAt(0) == '\uFEFF' ? text.substring(1) : text;
    }

    private static void closeQuietly(InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static ResourcePacks.UnopenedPack entry(String fileName) {
        if (fileName == null) return null;
        ResourcePacks.UnopenedPack ci = null;
        for (ResourcePacks.UnopenedPack e : knownEntries()) {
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
        int fmt = format(e);
        if (fmt == 1 || fmt < 0) return null;
        return new String[]{I18n.translate("resourcePack.incompatible.confirm.title"),
                I18n.translate(fmt > 1 ? "resourcePack.incompatible.confirm.new" : "resourcePack.incompatible.confirm.old")};
    }

    public boolean apply(String fileName, final String title, Collection<String> replaces, final boolean deleteReplaced,
                         final long clickNanos, final Done done) {
        // Always scanned first: a listed file of the same name may be an older file the scan has
        // not seen change. Unchanged files are not opened again, so this costs a folder listing.
        rescan();
        ResourcePacks.UnopenedPack found = entry(fileName);
        if (found == null || format(found) < 0) return false;
        final String name = found.getName(); // the name as the game has it (case)
        final List<String> older = replaces == null ? new ArrayList<String>() : new ArrayList<String>(replaces);
        // Which selected packs are overlays is read off the client thread; the stack changes then.
        core().packKinds().when(core(), new PackKinds.Ids() {
            @Override
            public List<String> get() {
                List<String> ids = stack();
                ids.add(PackStack.fileId(name));
                return ids;
            }
        }, new PackKinds.Then() {
            @Override
            public void run(Map<String, PackKinds.Kind> kinds) {
                select(name, title, older, deleteReplaced, clickNanos, done, kinds);
            }
        });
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
        List<String> after = PackStack.apply(PackStack.withoutAll(before, replaceIds, null), id, kinds, null, null);
        core().history().record(before, after, title, true, System.currentTimeMillis());
        if (deleteReplaced) {
            for (String f : replaces) {
                if (!f.equalsIgnoreCase(fileName)) next.deleteAfter.add(f);
            }
        }
        next.toastPack = title;
        next.toastKey = "packs.toast.applied";
        next.toastClickNanos = clickNanos;
        next.target = fileName;
        request(after, done, title);
    }

    public void remove(String fileName, String title, Done done) {
        List<String> before = stack();
        List<String> after = PackStack.without(before, PackStack.fileId(fileName), null);
        core().history().record(before, after, title, false, System.currentTimeMillis());
        next.toastPack = null;
        if (fileName != null && fileName.equalsIgnoreCase(next.target)) next.target = null;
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
        request(PackStack.available(change.before, knownIds()), done, change.title);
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
        if (armed || pending == null || checkingKinds()) return; // a second click is still being looked at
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
        return PackStack.available(wanted, knownIds());
    }

    private void execute(Minecraft mc) {
        ResourcePacks repo = mc.getResourcePacks();
        List<String> target = availableOf(pending);
        pending = null;
        Batch batch = next;
        next = new Batch();
        List<ResourcePacks.UnopenedPack> before = new ArrayList<ResourcePacks.UnopenedPack>(repo.getSelectedPacks());
        List<ResourcePacks.UnopenedPack> entries = new ArrayList<ResourcePacks.UnopenedPack>();
        for (String id : target) {
            ResourcePacks.UnopenedPack e = entry(PackStack.fileName(id));
            if (e != null) {
                // Close any cached ZipFile when overwriting the same filename so reload reads fresh bytes.
                if (batch.target != null && batch.target.equalsIgnoreCase(e.getName())) {
                    e.close();
                }
                entries.add(e);
            }
        }
        reloads++;
        long start = System.nanoTime();
        Log.info("Packs: reloading resources for " + entries.size() + " selected packs");
        // Taken before the selection changes: what 1.8.9 knows now, and the entries it does not.
        Kept kept = kept(mc);
        // Read now, while every entry of both stacks is at hand (see reload).
        boolean keepSounds = silent(before, entries);
        Throwable error = reload(mc, repo, entries, kept, keepSounds);
        // Release Windows zip locks on packs that were removed or replaced so deleteAfter succeeds.
        List<ResourcePacks.UnopenedPack> activeNow = repo.getSelectedPacks();
        for (ResourcePacks.UnopenedPack prev : before) {
            if (!activeNow.contains(prev)) prev.close();
        }
        // 1.8.9 catches a texture stitching error itself: it clears every pack, reloads the
        // defaults and saves that. The packs from before (without the new one) go back on.
        lastRolledBack = !entries.isEmpty() && repo.getSelectedPacks().isEmpty();
        if (lastRolledBack) {
            Log.warn("Packs: the game could not load the textures and turned every pack off; restoring the packs from before");
            List<ResourcePacks.UnopenedPack> restore = new ArrayList<ResourcePacks.UnopenedPack>();
            for (ResourcePacks.UnopenedPack e : before) {
                if (batch.target == null || !batch.target.equalsIgnoreCase(e.getName())) restore.add(e);
            }
            if (!restore.isEmpty()) {
                reloads++;
                reload(mc, repo, restore, kept, keepSounds);
            } else {
                writeOptions(mc, repo, kept); // the game saved an empty list: the kept entries go back
            }
            batch.deleteAfter.clear(); // the older version of the pack stays
        }
        long now = System.nanoTime();
        long reloadMs = (now - start) / 1000000L;
        lastReloadMs = reloadMs;
        if (error != null) Log.warn("resource reload failed: " + error);
        if (lastRolledBack && batch.toastPack != null) {
            Toasts.show(I18n.translate("packs.apply.textures_failed", Ui.trim(batch.toastPack, 110)));
        } else if (batch.toastPack != null) {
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
                            if (f != null && !inUse.contains(f.toLowerCase(Locale.ROOT))) core.library().deleteManaged(dir, f);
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

    /** True while a reload of Packs' own leaves the sound system as it is. */
    private static boolean keepingSounds;

    /** Asked by SoundManagerMixin at the start of the game's sound reload (client thread). */
    public static boolean keepingSounds() {
        return keepingSounds;
    }

    /** True when no pack selected before or after the change ships sounds. */
    private static boolean silent(List<ResourcePacks.UnopenedPack> before, List<ResourcePacks.UnopenedPack> after) {
        File dir = core().game().resourcePacksDir();
        List<File> files = new ArrayList<File>();
        for (ResourcePacks.UnopenedPack e : before) files.add(new File(dir, e.getName()));
        for (ResourcePacks.UnopenedPack e : after) files.add(new File(dir, e.getName()));
        return SoundPacks.none(files);
    }

    /** Selects the packs, writes options.txt and reloads (synchronous); the error, if one got out. */
    private Throwable reload(Minecraft mc, ResourcePacks repo, List<ResourcePacks.UnopenedPack> entries, Kept kept,
                             boolean keepSounds) {
        repo.setSelectedPacks(entries);
        generation++;
        writeOptions(mc, repo, kept);
        // No pack on either side ships sounds: restarting the sound system (a large part of the
        // freeze) would rebuild exactly what is loaded. SoundManagerMixin leaves it out.
        keepingSounds = keepSounds;
        try {
            mc.reloadResources();
            return null;
        } catch (RuntimeException e) {
            return e;
        } finally {
            keepingSounds = false;
            generation++;
        }
    }

    /** options.txt entries 1.8.9 does not know (see {@link #writeOptions}). */
    private static final class Kept {
        final List<String> names = new ArrayList<String>();
        final List<String> incompatible = new ArrayList<String>();
    }

    /**
     * The entries of options.txt that are not packs 1.8.9 knows: neither in the folder scan nor
     * selected. Taken before Packs changes the selection, so a pack it takes out (also one only
     * the selection knows, like a Lunar Client subfolder pack) does not stay listed.
     */
    private static Kept kept(Minecraft mc) {
        GameOptions gs = mc.options;
        Set<String> known = new HashSet<String>();
        for (ResourcePacks.UnopenedPack e : knownEntries()) known.add(e.getName());
        Kept kept = new Kept();
        for (String name : gs.resourcePacks) {
            if (!known.contains(name)) kept.names.add(name);
        }
        for (String name : gs.incompatibleResourcePacks) {
            if (kept.names.contains(name)) kept.incompatible.add(name);
        }
        return kept;
    }

    /**
     * options.txt as the vanilla 1.8.9 Resource Packs screen writes it, except that entries 1.8.9
     * does not know stay first, in their order: on a client that shares options.txt between
     * versions (Lunar Client) they are a newer version's packs ("file/..." ids, "vanilla"). 1.8.9
     * itself skips names it does not find, so keeping them changes nothing here.
     */
    private static void writeOptions(Minecraft mc, ResourcePacks repo, Kept kept) {
        GameOptions gs = mc.options;
        gs.resourcePacks.clear();
        gs.incompatibleResourcePacks.clear();
        gs.resourcePacks.addAll(kept.names);
        gs.incompatibleResourcePacks.addAll(kept.incompatible);
        for (ResourcePacks.UnopenedPack e : repo.getSelectedPacks()) {
            gs.resourcePacks.add(e.getName());
            if (format(e) != 1) gs.incompatibleResourcePacks.add(e.getName());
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
