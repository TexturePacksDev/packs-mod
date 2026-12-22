package gg.texturepacks.mod.test;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.apply.RepositoryHook;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.gui.Screens;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import gg.texturepacks.mod.gui.PacksScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.network.chat.Component;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * A client whose resource reload does not scan resourcepacks/ first (Lunar Client): a pack file
 * that just arrived must still be applied, the first time with a scan of Packs' own and a second
 * reload, and from then on with a scan first and one reload. {@code SkipReloadScanMixin} makes the
 * game behave that way while {@link #on} is set. Runs last ({@code -Ppacks.gametest.only=compat}
 * runs only this): it leaves the repository hook off for the rest of the session.
 */
@SuppressWarnings("UnstableApiUsage")
public class ClientWithoutReloadScan implements FabricClientGameTest {
    /** While true, Minecraft.reloadResourcePacks() skips its folder scan (test mixin). */
    public static volatile boolean on;
    /** Reloads that skipped their scan (proof the mixin ran). */
    public static volatile int skipped;
    /** While true, the reload's scan runs but does not see {@link #NEW_FILES} (test mixin). */
    public static volatile boolean hideNew;
    /** Reloads that scanned without the new files. */
    public static volatile int hid;
    private static final String[] NEW_FILES = {"Packs compat lunar.zip", "Packs compat lunar 2.zip"};

    private static final int TIMEOUT = 20 * 60;
    private static final String FIRST = "Packs compat test.zip";
    private static final String SECOND = "Packs compat test 2.zip";
    private static final String SCREEN = "Packs compat screen.zip";

    @Override
    public void runTest(ClientGameTestContext context) {
        String only = System.getProperty("packs.gametest.only");
        if (only != null && !only.isEmpty() && !only.contains("compat")) return;
        String api = System.getProperty("packs.api");
        if (api == null || !api.startsWith("fixtures:")) {
            System.out.println("[packs-gametest] compat: skipped (not in fixture mode)");
            return;
        }
        Path zip = Paths.get(api.substring("fixtures:".length()), "files", "bare-bones.zip");
        context.waitForScreen(TitleScreen.class);
        context.waitFor(client -> PacksClient.coreOrNull() != null, TIMEOUT);
        cleanUp(context);
        context.waitFor(client -> RepositoryHook.active(), TIMEOUT);

        resourcePacksScreenKeepsApply(context, zip);
        requestDuringFirstReload(context, zip);

        on = true;
        try {
            // ---- First apply on such a client: the reload ends without the file; Packs scans and reloads again.
            copy(context, zip, FIRST);
            boolean unseen = context.computeOnClient(client -> !PackApplier.get().isAvailable(FIRST));
            check(unseen, "the new file is not known to the game before the apply");
            int before = context.computeOnClient(client -> PackApplier.get().reloads());
            final boolean[] seen = new boolean[2];
            boolean ok = context.computeOnClient(client -> PackApplier.get().apply(FIRST, "Compat test", null, false, System.nanoTime(),
                    (changed, ms) -> {
                        seen[0] = true;
                        seen[1] = PackApplier.get().isSelected(FIRST);
                    }));
            check(ok, "apply takes the new file");
            waitApplied(context);
            int after = context.computeOnClient(client -> PackApplier.get().reloads());
            check(skipped > 0, "the test client skipped the folder scan in its reload (" + skipped + ")");
            check(seen[0] && seen[1], "the apply callback sees the new file selected (what GetFlow checks)");
            check(context.computeOnClient(client -> PackApplier.get().isSelected(FIRST)), "the new file is in the selected stack");
            check(context.computeOnClient(client -> client.options.resourcePacks.contains(PackStack.fileId(FIRST))),
                    "options.txt lists the new file (it stays on after a restart)");
            check(after == before + 2, "the first apply needs a second reload on such a client (" + (after - before) + ")");
            check(!context.computeOnClient(client -> RepositoryHook.active()), "the reload-scan hook is off for the rest of the session");

            // ---- Next apply: Packs scans first, one reload.
            copy(context, zip, SECOND);
            int before2 = context.computeOnClient(client -> PackApplier.get().reloads());
            boolean ok2 = context.computeOnClient(client -> PackApplier.get().apply(SECOND, "Compat test 2", null, false, System.nanoTime(), null));
            check(ok2, "apply takes the second new file");
            waitApplied(context);
            int after2 = context.computeOnClient(client -> PackApplier.get().reloads());
            check(context.computeOnClient(client -> PackApplier.get().isSelected(SECOND)), "the second new file is selected");
            check(after2 == before2 + 1, "later applies cost one reload again (" + (after2 - before2) + ")");
        } finally {
            on = false;
        }
        cleanUp(context);
        System.out.println("[packs-gametest] compat checks passed");
    }

    /**
     * Packs opened from vanilla's Resource Packs screen (its Browse Packs button): a pack applied
     * there must still be on after Packs and then that screen close (its Done writes its own list).
     */
    private static void resourcePacksScreenKeepsApply(ClientGameTestContext context, Path zip) {
        copy(context, zip, SCREEN);
        context.setScreen(() -> new PackSelectionScreen(Minecraft.getInstance().getResourcePackRepository(), repo -> {
            Minecraft mc = Minecraft.getInstance();
            mc.options.updateResourcePacks(repo);
            Screens.set(mc, new TitleScreen());
        }, Minecraft.getInstance().getResourcePackDirectory(), Component.translatable("resourcePack.title")));
        context.waitFor(client -> Screens.current(client) instanceof PackSelectionScreen, TIMEOUT);
        context.waitTicks(3);
        context.runOnClient(client -> PacksClient.openScreen(Screens.current(client)));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        boolean ok = context.computeOnClient(client -> PackApplier.get().apply(SCREEN, "Compat test", null, false, System.nanoTime(), null));
        check(ok, "apply from Packs opened over the Resource Packs screen");
        waitApplied(context);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).closeAll());
        context.waitFor(client -> Screens.current(client) instanceof PackSelectionScreen, TIMEOUT);
        context.waitTicks(3);
        String before = context.computeOnClient(client -> client.options.resourcePacks + " sel=" + client.getResourcePackRepository().getSelectedIds());
        boolean reloadOnDone = context.computeOnClient(client -> {
            Screens.current(client).onClose();
            return Screens.hasOverlay(client);
        });
        String after = context.computeOnClient(client -> client.options.resourcePacks + " sel=" + client.getResourcePackRepository().getSelectedIds());
        System.out.println("[packs-gametest] DONE before=" + before + " after=" + after);
        context.waitFor(client -> Screens.current(client) instanceof TitleScreen, TIMEOUT);
        check(!reloadOnDone, "Done on that Resource Packs screen does not reload again (no loading screen)");
        waitApplied(context);
        check(context.computeOnClient(client -> PackApplier.get().isSelected(SCREEN)),
                "the pack stays on after Done on the Resource Packs screen Packs was opened from");
        cleanUp(context);
    }

    /**
     * Lunar Client's real reload: its scan runs (the repository hook takes the parked stack) but
     * does not find a file that just arrived. A second apply made while that first reload runs
     * must keep the first pack: both end up selected.
     */
    private static void requestDuringFirstReload(ClientGameTestContext context, Path zip) {
        copy(context, zip, NEW_FILES[0]);
        // The second one is an overlay: a second full pack would replace the first.
        copyOverlay(context, zip, NEW_FILES[1]);
        hideNew = true;
        try {
            int before = context.computeOnClient(client -> PackApplier.get().reloads());
            boolean ok = context.computeOnClient(client -> PackApplier.get().apply(NEW_FILES[0], "Lunar 1", null, false, System.nanoTime(), null));
            check(ok, "apply takes a file the client's scan cannot see");
            context.waitFor(client -> PackApplier.get().reloads() > before, TIMEOUT);
            check(context.computeOnClient(client -> PackApplier.get().isSelected(NEW_FILES[0])),
                    "during the first reload the first pack still counts as selected");
            boolean ok2 = context.computeOnClient(client -> PackApplier.get().apply(NEW_FILES[1], "Lunar 2", null, false, System.nanoTime(), null));
            check(ok2, "a second apply during the first reload is taken");
            waitApplied(context);
            check(hid > 0, "the test client scanned without the new files (" + hid + ")");
            check(context.computeOnClient(client -> PackApplier.get().isSelected(NEW_FILES[0])), "the first pack is still selected");
            check(context.computeOnClient(client -> PackApplier.get().isSelected(NEW_FILES[1])), "the second pack is selected");
            check(context.computeOnClient(client -> client.options.resourcePacks.contains(PackStack.fileId(NEW_FILES[0]))
                    && client.options.resourcePacks.contains(PackStack.fileId(NEW_FILES[1]))), "options.txt lists both packs");
        } finally {
            hideNew = false;
        }
        cleanUp(context);
        // The scan-skipping check below needs the repository hook on again.
        context.runOnClient(client -> {
            try {
                java.lang.reflect.Field f = RepositoryHook.class.getDeclaredField("reloadScans");
                f.setAccessible(true);
                f.setBoolean(null, true);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    /**
     * The game's folder scan with the new test files that are not selected yet moved out of the
     * folder for its duration (Lunar re-reads the selected packs only).
     */
    public static void scanWithoutNewFiles(net.minecraft.server.packs.repository.PackRepository repo) {
        File dir = PacksClient.coreOrNull().game().resourcePacksDir();
        File away = new File(dir.getParentFile(), "packs-gametest-hidden");
        away.mkdirs();
        java.util.List<String> moved = new java.util.ArrayList<String>();
        for (String f : NEW_FILES) {
            if (repo.getSelectedIds().contains(PackStack.fileId(f))) continue;
            if (new File(dir, f).renameTo(new File(away, f))) moved.add(f);
        }
        if (!moved.isEmpty()) hid++;
        try {
            repo.reload();
        } finally {
            for (String f : moved) {
                if (!new File(away, f).renameTo(new File(dir, f))) throw new AssertionError("could not put back " + f);
            }
        }
    }

    /** A pack with only {@code zip}'s pack.mcmeta: nothing to replace a full pack with. */
    private static void copyOverlay(ClientGameTestContext context, Path zip, String name) {
        File dir = context.computeOnClient(client -> PacksClient.coreOrNull().game().resourcePacksDir());
        try (ZipFile in = new ZipFile(zip.toFile());
             ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(dir.toPath().resolve(name)))) {
            out.putNextEntry(new ZipEntry("pack.mcmeta"));
            in.getInputStream(in.getEntry("pack.mcmeta")).transferTo(out);
            out.closeEntry();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static void copy(ClientGameTestContext context, Path zip, String name) {
        File dir = context.computeOnClient(client -> PacksClient.coreOrNull().game().resourcePacksDir());
        try {
            Files.copy(zip, dir.toPath().resolve(name), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    /** Takes the test files out of the stack and deletes them. */
    private static void cleanUp(ClientGameTestContext context) {
        for (String f : new String[]{FIRST, SECOND, SCREEN, NEW_FILES[0], NEW_FILES[1]}) {
            boolean selected = context.computeOnClient(client -> PackApplier.get().isSelected(f));
            if (selected) {
                context.runOnClient(client -> PackApplier.get().remove(f, f, null));
                waitApplied(context);
            }
        }
        context.waitTicks(5);
        context.runOnClient(client -> {
            PacksCore core = PacksClient.coreOrNull();
            for (String f : new String[]{FIRST, SECOND, SCREEN, NEW_FILES[0], NEW_FILES[1]}) {
                File file = new File(core.game().resourcePacksDir(), f);
                if (file.isFile() && !file.delete()) file.deleteOnExit();
            }
        });
    }

    private static void waitApplied(ClientGameTestContext context) {
        context.waitTicks(2);
        context.waitFor(client -> !PackApplier.get().busy() && !Screens.hasOverlay(client), TIMEOUT);
        context.waitTicks(3);
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        System.out.println("[packs-gametest] PASS " + what);
    }
}
