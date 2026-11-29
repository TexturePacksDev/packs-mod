package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.install.LibraryScan;
import gg.texturepacks.mod.core.install.PackImport;
import gg.texturepacks.mod.gui.compat.Mc;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Drag and drop of pack zips onto any Packs screen (SPEC section 6): the files are copied into
 * resourcepacks/ on the IO thread ({@link PackImport}: real packs only, never over another file),
 * then the Library scan hashes them and asks the server what they are, and a toast names the pack
 * ("Imported Dewier 140k") or the count. On the Packs screen the Library tab opens with them.
 */
public final class Drops {
    private static List<String> lastImported = Collections.emptyList();

    private Drops() {
    }

    /** The file names the last drop created (tests). */
    public static List<String> lastImported() {
        return lastImported;
    }

    public static void onDrop(Screen screen, List<Path> paths) {
        final PacksCore core = PacksClient.coreOrNull();
        if (core == null || paths == null || paths.isEmpty()) return;
        final List<File> files = new ArrayList<File>(paths.size());
        for (Path p : paths) files.add(p.toFile());
        final File dir = core.game().resourcePacksDir();
        // Big copies (up to 20 files of up to 1 GB) run on the install pool, not the single IO thread
        // that saves settings, likes and profiles.
        core.executors().install(() -> {
            final PackImport.Result result = PackImport.importZips(files, dir);
            Minecraft.getInstance().execute(() -> imported(core, result));
            return null;
        });
    }

    private static void imported(PacksCore core, final PackImport.Result result) {
        lastImported = new ArrayList<String>(result.imported);
        if (result.imported.isEmpty()) {
            Mc.toast(Component.translatable("packs.import.none"), Component.translatable("packs.import.none.detail"));
            return;
        }
        // Identify: the scan hashes the new files and asks the server which packs they are.
        core.scanLibrary(true, (items, done) -> {
            if (!done) return;
            String title = null;
            if (items != null && result.imported.size() == 1) {
                for (LibraryScan.Item it : items) {
                    if (it.file.equals(result.imported.get(0))) title = it.title();
                }
            }
            Component message = result.skipped > 0 ? (result.skipped == 1 ? Component.translatable("packs.import.skipped.one") : Component.translatable("packs.import.skipped", result.skipped)) : null;
            if (title != null) Mc.toast(Component.translatable("packs.import.done", title), message);
            else Mc.toast(result.imported.size() == 1 ? Component.translatable("packs.import.done.count.one")
                    : Component.translatable("packs.import.done.count", result.imported.size()), message);
        });
    }
}
