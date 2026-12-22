package gg.texturepacks.mod.legacy.apply;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.install.ApplyHistory;
import gg.texturepacks.mod.core.install.PackKinds;
import gg.texturepacks.mod.core.install.PackMeta;
import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.core.install.SoundPacks;
import gg.texturepacks.mod.core.util.Io;
import gg.texturepacks.mod.core.util.Json;
import gg.texturepacks.mod.core.util.Listeners;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.gui.Toasts;
import gg.texturepacks.mod.legacy.gui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.resources.ResourcePackRepository;
import net.minecraft.client.resources.data.PackMetadataSection;
import net.minecraft.client.settings.GameSettings;
import org.lwjgl.opengl.GL11;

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
 * Changes the selected resource packs on 1.7.10 (SPEC section 4, "Apply"), with the rules of the
 * modern line: the new pack goes on top of the selected stack (the others stay; an older file of
 * the same pack swaps out), changes are debounced into ONE reload, a change that ends where it
 * started reloads nothing, old files are deleted after the reload, every change can be undone.
 * <p>
 * 1.7.10 differences: the repository does not rescan the folder on reload, so a new file is
 * scanned first ({@code updateRepositoryEntriesAll}, what the vanilla Resource Packs screen does
 * when it opens); and {@code refreshResources()} is synchronous, freezing the game until the new
 * textures are loaded. So before it runs, one frame with an "Applying" panel is drawn and shown,
 * and the reload starts at the start of the next client tick (where vanilla's own Resource Packs
 * screen reloads, outside the frame's render section). Client thread only.
 * <p>
 * Screens ask {@link #isSelected} for every row on every frame: the answer comes from a set that is
 * rebuilt only when the {@link #generation()} changes (a Packs change, or any resource reload,
 * vanilla's Resource Packs screen included).
 * <p>
 * Clients: Lunar Client selects packs from subfolders of resourcepacks/ without listing them in the
 * folder scan, so the packs the game knows are the scan's list plus the selected ones. Several
 * versions can share one options.txt (Lunar, Feather, the vanilla launcher): entries 1.7.10 does not
 * know (a newer version's "file/..." ids) are kept when Packs writes it.
 */
public final class LegacyApplier {
    private static final long DEBOUNCE_MS = 50;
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
        /** The file the last apply of this batch put on top, else null. */
        String target;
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
    /** True when the last reload lost every pack (the game could not stitch the textures). */
    private boolean lastRolledBack;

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

    /** The selected stack as pack ids ("file/<name>"), bottom first (the order 1.7.10 loads them). */
    @SuppressWarnings("unchecked")
    public static List<String> liveStack() {
        List<String> out = new ArrayList<String>();
        List<ResourcePackRepository.Entry> entries = repo().getRepositoryEntries();
        for (ResourcePackRepository.Entry e : entries) out.add(PackStack.fileId(e.getResourcePackName()));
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
                // File names compare without case, like the game's own lookup (Windows, macOS).
                if (f != null) selected.add(f.toLowerCase(Locale.ROOT));
            }
            selectedGeneration = generation;
        }
        return selected.contains(fileName.toLowerCase(Locale.ROOT));
    }

    /** File names of the selected packs (lowercased, never deleted). */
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
        PacksCore core = LegacyClient.coreOrNull();
        return core != null && core.packKinds().busy();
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

    /**
     * True when the last reload ended with no pack at all although packs were asked for: 1.7.10
     * clears every pack when it cannot stitch the textures (a pack too big for the graphics card).
     * Packs then puts the packs from before back.
     */
    public boolean lastReloadRolledBack() {
        return lastRolledBack;
    }

    /**
     * The packs the game knows: the folder scan's list, then selected packs the scan does not list
     * (Lunar Client selects packs from subfolders of resourcepacks/ that way). Dropping those would
     * turn them off and save that.
     */
    @SuppressWarnings("unchecked")
    private static List<ResourcePackRepository.Entry> knownEntries() {
        List<ResourcePackRepository.Entry> all = repo().getRepositoryEntriesAll();
        List<ResourcePackRepository.Entry> active = repo().getRepositoryEntries();
        List<ResourcePackRepository.Entry> out = new ArrayList<ResourcePackRepository.Entry>(all);
        Set<String> names = new HashSet<String>();
        for (ResourcePackRepository.Entry e : out) names.add(e.getResourcePackName());
        for (ResourcePackRepository.Entry e : active) {
            if (names.add(e.getResourcePackName())) out.add(e);
        }
        return out;
    }

    private static List<String> knownIds() {
        List<String> known = new ArrayList<String>();
        for (ResourcePackRepository.Entry e : knownEntries()) known.add(PackStack.fileId(e.getResourcePackName()));
        return known;
    }

    /**
     * Reads {@code pack_format} from the pack's {@code pack.mcmeta} using the core's lenient
     * {@link PackMeta} parser (tolerant of BOMs, comments, string numbers, and {@code supported_formats}),
     * closing any opened zip handle immediately so Windows can still delete replaced files.
     * Returns {@code 1} when format 1 is supported or {@code pack_format} is omitted inside a valid
     * {@code "pack"} object, or {@code -1} if {@code pack.mcmeta} is missing or unreadable.
     */
    private static int format(ResourcePackRepository.Entry e) {
        String name = e.getResourcePackName();
        File file = new File(repo().getDirResourcepacks(), name);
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
            PackMetadataSection section = (PackMetadataSection) e.getResourcePack()
                    .getPackMetadata(repo().rprMetadataSerializer, "pack");
            return section == null ? -1 : section.getPackFormat();
        } catch (Exception ex) {
            return -1;
        } finally {
            // Avoid leaking an open FileResourcePack handle if this entry isn't active yet.
            if (!repo().getRepositoryEntries().contains(e)) {
                e.closeResourcePack();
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

    private static ResourcePackRepository.Entry entry(String fileName) {
        if (fileName == null) return null;
        ResourcePackRepository.Entry ci = null;
        for (ResourcePackRepository.Entry e : knownEntries()) {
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

    /** Question for a pack made for another version, or null when it is a 1.7.10 (format 1) pack. */
    public String[] incompatibleQuestion(String fileName) {
        ResourcePackRepository.Entry e = entry(fileName);
        if (e == null) return null;
        int fmt = format(e);
        if (fmt == 1 || fmt < 0) return null;
        String titleKey = "resourcePack.incompatible.confirm.title";
        String title = I18n.format(titleKey);
        if (titleKey.equals(title)) title = "Are you sure you want to load this resource pack?";
        String bodyKey = fmt > 1 ? "resourcePack.incompatible.confirm.new" : "resourcePack.incompatible.confirm.old";
        String body = I18n.format(bodyKey);
        if (bodyKey.equals(body)) {
            body = fmt > 1
                    ? "This resource pack was made for a newer version of Minecraft and may not work properly."
                    : "This resource pack was made for an older version of Minecraft and may not work properly.";
        }
        return new String[]{title, body};
    }

    /**
     * Puts a file in the stack ({@link PackStack#apply}); {@code replaces} are older files of the same pack.
     *
     * @return false when the game does not accept the file as a pack
     */
    public boolean apply(String fileName, final String title, Collection<String> replaces, final boolean deleteReplaced,
                         final long clickNanos, final Done done) {
        // Always scanned first: a listed file of the same name may be an older file the scan has
        // not seen change (an update that got the name of the file it replaced). Unchanged files
        // are not opened again, so this costs a folder listing.
        rescan();
        ResourcePackRepository.Entry e = entry(fileName);
        if (e == null || format(e) < 0) return false;
        final String name = e.getResourcePackName(); // the name as the game has it (case)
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

    /** Takes a file out of the stack (the file stays). */
    public void remove(String fileName, String title, Done done) {
        List<String> before = stack();
        List<String> after = PackStack.without(before, PackStack.fileId(fileName), null);
        core().history().record(before, after, title, false, System.currentTimeMillis());
        next.toastPack = null;
        if (fileName != null && fileName.equalsIgnoreCase(next.target)) next.target = null;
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

    /** Every client tick: arms the debounced reload (the Applying frame is drawn first). */
    public void tick() {
        if (armed || pending == null || checkingKinds()) return; // a second click is still being looked at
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
        ScaledResolution sr = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
        Ui.setupOverlayProjection(mc, sr);
        String text = applyingTitle == null ? I18n.format("packs.get.applying")
                : I18n.format("packs.apply.applying", Ui.trim(applyingTitle, 200));
        int w = mc.fontRenderer.getStringWidth(text) + 16;
        int x = (sr.getScaledWidth() - w) / 2;
        int y = sr.getScaledHeight() / 2 - 12;
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        Ui.tooltipPanel(x, y, w, 24);
        mc.fontRenderer.drawStringWithShadow(text, x + 8, y + 8, 0xFFFFFF);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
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
        return PackStack.available(wanted, knownIds());
    }

    @SuppressWarnings("unchecked")
    private void execute(Minecraft mc) {
        ResourcePackRepository repo = mc.getResourcePackRepository();
        List<String> target = availableOf(pending);
        pending = null;
        Batch batch = next;
        next = new Batch();
        List<ResourcePackRepository.Entry> before = new ArrayList<ResourcePackRepository.Entry>(repo.getRepositoryEntries());
        List<ResourcePackRepository.Entry> entries = new ArrayList<ResourcePackRepository.Entry>();
        for (String id : target) {
            ResourcePackRepository.Entry e = entry(PackStack.fileName(id));
            if (e != null) {
                // If an updated zip overwrote the same filename, close its cached ZipFile so
                // refreshResources() reads the fresh archive instead of a stale handle.
                if (batch.target != null && batch.target.equalsIgnoreCase(e.getResourcePackName())) {
                    e.closeResourcePack();
                }
                entries.add(e);
            }
        }
        reloads++;
        long start = System.nanoTime();
        Log.info("Packs: reloading resources for " + entries.size() + " selected packs");
        // Taken before the selection changes: what 1.7.10 knows now, and the entries it does not.
        List<String> kept = kept(mc);
        // Read now, while every entry of both stacks is at hand (see reload).
        boolean keepSounds = silent(before, entries);
        Throwable error = reload(mc, repo, entries, kept, keepSounds);
        // Release Windows zip locks on packs that were removed or replaced so deleteAfter succeeds.
        List<ResourcePackRepository.Entry> activeNow = repo.getRepositoryEntries();
        for (ResourcePackRepository.Entry prev : before) {
            if (!activeNow.contains(prev)) prev.closeResourcePack();
        }
        // 1.7.10 catches a texture stitching error itself: it clears every pack, reloads the
        // defaults and saves that. The packs from before (without the new one) go back on.
        lastRolledBack = !entries.isEmpty() && repo.getRepositoryEntries().isEmpty();
        if (lastRolledBack) {
            Log.warn("Packs: the game could not load the textures and turned every pack off; restoring the packs from before");
            List<ResourcePackRepository.Entry> restore = new ArrayList<ResourcePackRepository.Entry>();
            for (ResourcePackRepository.Entry e : before) {
                if (batch.target == null || !batch.target.equalsIgnoreCase(e.getResourcePackName())) restore.add(e);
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
            Toasts.show(I18n.format("packs.apply.textures_failed", Ui.trim(batch.toastPack, 110)));
        } else if (batch.toastPack != null) {
            long total = (now - batch.toastClickNanos) / 1000000L;
            lastClickToAppliedMs = total;
            Log.info("Packs: applied, click to applied " + total + " ms (reload " + reloadMs + " ms)");
            // The title is cut first, so "applied in 1.4 s" still fits the two lines of the note.
            Toasts.show(I18n.format(batch.toastKey, Ui.trim(batch.toastPack, 110), seconds(total)));
        }
        for (Done d : batch.callbacks) d.onDone(true, reloadMs);
        afterReload(batch);
    }

    /** True when no pack selected before or after the change ships sounds. */
    private static boolean silent(List<ResourcePackRepository.Entry> before, List<ResourcePackRepository.Entry> after) {
        File dir = core().game().resourcePacksDir();
        List<File> files = new ArrayList<File>();
        for (ResourcePackRepository.Entry e : before) files.add(new File(dir, e.getResourcePackName()));
        for (ResourcePackRepository.Entry e : after) files.add(new File(dir, e.getResourcePackName()));
        return SoundPacks.none(files);
    }

    /** Selects the entries, writes options.txt and reloads (synchronous); the error, if one got out. */
    private Throwable reload(final Minecraft mc, ResourcePackRepository repo, List<ResourcePackRepository.Entry> entries, List<String> kept,
                             boolean keepSounds) {
        repo.func_148527_a(entries);
        generation++;
        writeOptions(mc, repo, kept);
        try {
            if (keepSounds) {
                // No pack on either side ships sounds: restarting the sound system (a large part
                // of the freeze) would rebuild exactly what is loaded.
                boolean soundsKept = Listeners.without(mc.getResourceManager(), mc.getSoundHandler(), new Runnable() {
                    @Override
                    public void run() {
                        mc.refreshResources();
                    }
                });
                if (soundsKept) Log.info("Packs: no pack ships sounds, reloaded without restarting the sound system");
            } else {
                mc.refreshResources();
            }
            return null;
        } catch (RuntimeException e) {
            return e;
        } finally {
            generation++;
        }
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

    /**
     * The entries of options.txt that are not packs 1.7.10 knows: neither in the folder scan nor
     * selected. Taken before Packs changes the selection, so a pack it takes out (also one only
     * the selection knows, like a Lunar Client subfolder pack) does not stay listed.
     */
    @SuppressWarnings("unchecked")
    private static List<String> kept(Minecraft mc) {
        GameSettings gs = mc.gameSettings;
        Set<String> known = new HashSet<String>();
        for (ResourcePackRepository.Entry e : knownEntries()) known.add(e.getResourcePackName());
        List<String> kept = new ArrayList<String>();
        List<String> resourcePacks = gs.resourcePacks;
        for (String name : resourcePacks) {
            if (!known.contains(name)) kept.add(name);
        }
        return kept;
    }

    /**
     * options.txt as the vanilla 1.7.10 Resource Packs screen writes it, except that entries 1.7.10
     * does not know stay first, in their order: on a client that shares options.txt between
     * versions (Lunar Client) they are a newer version's packs ("file/..." ids, "vanilla"). 1.7.10
     * itself skips names it does not find, so keeping them changes nothing here.
     */
    @SuppressWarnings("unchecked")
    private static void writeOptions(Minecraft mc, ResourcePackRepository repo, List<String> kept) {
        GameSettings gs = mc.gameSettings;
        List<String> resourcePacks = gs.resourcePacks;
        List<ResourcePackRepository.Entry> entries = repo.getRepositoryEntries();
        resourcePacks.clear();
        resourcePacks.addAll(kept);
        for (ResourcePackRepository.Entry e : entries) {
            resourcePacks.add(e.getResourcePackName());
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
