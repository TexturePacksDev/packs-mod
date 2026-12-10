package gg.texturepacks.mod.gui.library;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.apply.SeeThroughGuard;
import gg.texturepacks.mod.apply.ServerProfiles;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.install.LibraryScan;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.get.GetFlow;
import gg.texturepacks.mod.gui.Links;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.Snackbar;
import gg.texturepacks.mod.gui.compat.Mc;
import gg.texturepacks.mod.gui.compat.PacksTab;
import gg.texturepacks.mod.gui.compat.Widgets;
import gg.texturepacks.mod.core.install.ApplyHistory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * Library (SPEC section 4): what is in resourcepacks/, the packs Packs installed first, then the
 * player's own files (recognised by the server from their SHA-256 when it knows them). Each row:
 * Apply or Remove, Open page, Delete (only files Packs made, after a confirm). Above the
 * list: Show (all packs or liked ones) and "Use for this server", which saves the packs that are
 * on as this server's profile (Packs switches to it on joining; the address stays local). Under
 * the list: Undo last change, Open pack folder and the vanilla Resource Packs screen for the order.
 */
public final class LibraryTab extends PacksTab implements LibraryPanel.Actions {
    private static final int BUTTON_W = 120;
    private static final int TOP_W = 150;
    /** Liked packs only, remembered for the game session. */
    private static boolean likedOnly;

    private final Screen screen;
    private final LibraryPanel panel;
    private final Button undo;
    private final Button folder;
    private final Button order;
    private final CycleButton<Boolean> show;
    private final Button profile;
    /** What the profile button was last built for (null: never). */
    private String profileKey;
    private List<LibraryScan.Item> items;
    private boolean scanning;
    private boolean rescanAfter;

    public LibraryTab(Font font, Screen screen) {
        super(Component.translatable("packs.tab.library"));
        this.screen = screen;
        this.panel = new LibraryPanel(font, this);
        undo = Button.builder(Component.translatable("packs.library.undo"), b -> {
            Snackbar.undo();
        }).width(BUTTON_W).build();
        folder = Button.builder(Component.translatable("packs.library.folder_button"), b -> openFolder()).width(BUTTON_W).build();
        order = Button.builder(Component.translatable("packs.library.order"), b -> openVanillaScreen()).width(BUTTON_W).build();
        order.setTooltip(Tooltip.create(Component.translatable("packs.library.order.tooltip")));
        show = Widgets.cycle(Component.translatable("packs.library.show"), Arrays.asList(false, true), likedOnly,
                v -> Component.translatable(v ? "packs.library.show.liked" : "packs.library.show.all"), TOP_W, (b, v) -> {
                    likedOnly = v;
                    rebuildRows();
                });
        show.setTooltip(Tooltip.create(Component.translatable("packs.library.show.tooltip")));
        profile = Button.builder(Component.translatable("packs.library.profile"), b -> saveProfile()).width(TOP_W).build();
        updateProfileButton();
        panel.setRows(new ArrayList<LibraryPanel.Row>(), Component.translatable("packs.discover.loading"));
    }

    /** The tab was selected (or the screen came back): list the folder again. */
    public void shown() {
        scan();
        // The liked list from the account (ETag; the kept list shows meanwhile).
        PacksCore core = PacksClient.coreOrNull();
        if (core != null) core.likes().refresh();
    }

    private int ticks;
    private int likesVersion = -1;

    /** Every client tick while the screen is open. */
    public void tick() {
        // The world and its saved profile change rarely: look twice a second, not every tick.
        if (ticks++ % 10 == 0) updateProfileButton();
        PacksCore core = PacksClient.coreOrNull();
        if (core != null && core.likes().version() != likesVersion) rebuildRows();
        PackApplier applier = PackApplier.get();
        boolean can = applier.canUndo();
        if (undo.active != can) undo.active = can;
        ApplyHistory.Change last = applier.lastChange();
        if (can && last != null) {
            undo.setTooltip(Tooltip.create(Component.translatable(last.applied ? "packs.library.undo.applied" : "packs.library.undo.removed", last.title)));
        } else {
            undo.setTooltip(null);
        }
    }

    /** A Packs change finished: applied flags and files may have changed. */
    public void stackChanged() {
        rebuildRows();
        scan();
    }

    private void scan() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return;
        if (scanning) {
            rescanAfter = true;
            return;
        }
        scanning = true;
        core.scanLibrary(true, (result, done) -> {
            // The plain listing arrives first, then the hashed and identified one; a failed scan
            // (null) keeps what is shown.
            if (result != null) {
                items = result;
                rebuildRows();
            }
            if (!done) return;
            scanning = false;
            if (rescanAfter) {
                rescanAfter = false;
                scan();
            }
        });
    }

    private void rebuildRows() {
        if (items == null) return;
        PacksCore core = PacksClient.coreOrNull();
        if (core != null) likesVersion = core.likes().version();
        PackApplier applier = PackApplier.get();
        List<LibraryPanel.Row> rows = new ArrayList<LibraryPanel.Row>(items.size());
        for (LibraryScan.Item it : items) {
            LibraryPanel.Row r = new LibraryPanel.Row();
            r.item = it;
            r.applied = applier.isSelected(it.file);
            String slug = it.slug();
            r.liked = core != null && slug != null && core.likes().contains(slug);
            if (likedOnly && !r.liked) continue;
            rows.add(r);
        }
        panel.setRows(rows, Component.translatable(likedOnly ? (core != null && !core.likes().signedIn() ? "packs.library.no_likes_signed_out" : "packs.library.no_likes") : "packs.library.empty"));
    }

    // ------------------------------------------------------------------ server profile

    /** "Use for this server" (or singleplayer): active in a world only; the label says which world. */
    private void updateProfileButton() {
        Minecraft mc = Minecraft.getInstance();
        String key = ServerProfiles.currentKey(mc);
        String state = key == null ? "" : key + (ServerProfiles.hasProfile(mc) ? "|saved" : "");
        if (state.equals(profileKey)) return;
        profileKey = state;
        boolean single = gg.texturepacks.mod.core.state.Profiles.SINGLEPLAYER.equals(key);
        // Outside a world there is no server to save packs for: no button at all.
        Widgets.setShown(profile, key != null);
        profile.active = key != null;
        profile.setMessage(Component.translatable(single ? "packs.library.profile.single" : "packs.library.profile"));
        profile.setTooltip(Tooltip.create(Component.translatable(key == null ? "packs.library.profile.no_world"
                : ServerProfiles.hasProfile(mc) ? "packs.library.profile.saved_tooltip" : "packs.library.profile.tooltip")));
    }

    private void saveProfile() {
        Minecraft mc = Minecraft.getInstance();
        if (!ServerProfiles.saveCurrent(mc)) return;
        profileKey = "";
        updateProfileButton();
        Mc.toast(Component.translatable("packs.library.profile.saved", ServerProfiles.currentName(mc)), null);
    }

    /** True while "Use for this server" is shown (tests: only in a world). */
    public boolean profileVisible() {
        return Widgets.isShown(profile);
    }

    /** Presses "Use for this server" (tests). */
    public void saveProfileForTest() {
        saveProfile();
    }

    /** Shows liked packs only, or everything (tests). */
    public void showLikedForTest(boolean only) {
        show.setValue(only);
        likedOnly = only;
        rebuildRows();
    }

    // ------------------------------------------------------------------ row actions

    @Override
    public void primary(final LibraryPanel.Row row) {
        final LibraryScan.Item it = row.item;
        final PackApplier applier = PackApplier.get();
        if (it.updateAvailable && it.card != null) {
            // Getting the new file, applied or not: it swaps in for the old one in the same reload.
            GetFlow.of(it.card, it.entry == null ? null : it.entry.color).start();
            rebuildRows();
            return;
        }
        if (row.applied) {
            remove(row);
            return;
        }
        // A file the game has not scanned yet is picked up by the apply's own reload; the game's
        // question for packs made for another version is asked when it knows the file.
        Component question = applier.isAvailable(it.file) ? applier.incompatibleQuestion(it.file) : null;
        if (question != null) {
            Minecraft mc = Minecraft.getInstance();
            Screens.set(mc, new ConfirmScreen(yes -> {
                Screens.set(mc, screen);
                if (yes) apply(it);
            }, Component.translatable("pack.incompatible.confirm.title"), question));
            return;
        }
        apply(it);
    }

    @Override
    public void remove(LibraryPanel.Row row) {
        final LibraryScan.Item it = row.item;
        PackApplier.get().remove(it.file, it.title(), (changed, ms) -> rebuildRows());
        Snackbar.show(it.slug(), Component.translatable("packs.snackbar.removed", it.title()), true);
        rebuildRows();
    }

    private void apply(final LibraryScan.Item it) {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return;
        // Packs that make solid blocks see-through are asked about once (some servers ban them).
        SeeThroughGuard.beforeApply(core, it.file, it.title(), ok -> {
            if (ok) applyChecked(it);
        });
    }

    private void applyChecked(LibraryScan.Item it) {
        boolean ok = PackApplier.get().apply(it.file, it.title(), null, false, System.nanoTime(), (changed, ms) -> {
            if (!PackApplier.get().isSelected(it.file)) {
                // The reload's folder scan did not take the file as a pack.
                Mc.toast(Component.translatable("packs.get.not_a_pack"), null);
            } else {
                Snackbar.show(it.slug(), Component.translatable("packs.snackbar.applied", it.title()), true);
            }
            rebuildRows();
        });
        if (!ok) Mc.toast(Component.translatable("packs.get.not_a_pack"), null);
        rebuildRows();
    }

    @Override
    public void page(LibraryPanel.Row row) {
        String slug = row.item.slug();
        if (slug != null) Links.confirm(screen, Links.packPage(slug));
    }

    @Override
    public void delete(final LibraryPanel.Row row) {
        final LibraryScan.Item it = row.item;
        if (!it.managed()) return; // never the player's own files
        final Minecraft mc = Minecraft.getInstance();
        Screens.set(mc, new ConfirmScreen(yes -> {
            Screens.set(mc, screen);
            if (yes) deleteNow(it);
        }, Component.translatable("packs.library.delete.title", it.title()), Component.translatable("packs.library.delete.message"),
                Component.translatable("packs.library.delete"), CommonComponents.GUI_CANCEL));
    }

    private void deleteNow(final LibraryScan.Item it) {
        final PacksCore core = PacksClient.coreOrNull();
        if (core == null) return;
        final File dir = core.game().resourcePacksDir();
        Runnable delete = () -> core.executors().io(() -> {
            try {
                core.library().deleteManaged(dir, it.file);
            } catch (Exception e) {
                Log.warn("delete failed: " + e);
            }
            mc().execute(this::scan);
        });
        if (PackApplier.get().isSelected(it.file)) {
            // Out of the stack first; the file goes once the reload has let go of it.
            PackApplier.get().remove(it.file, it.title(), (changed, ms) -> delete.run());
        } else {
            delete.run();
        }
    }

    private static Minecraft mc() {
        return Minecraft.getInstance();
    }

    private void openFolder() {
        PacksCore core = PacksClient.coreOrNull();
        File dir = core != null ? core.game().resourcePacksDir() : Minecraft.getInstance().getResourcePackDirectory().toFile();
        Mc.openFolder(dir.toPath());
    }

    /** Vanilla's Resource Packs screen, to change the order; it writes the options and reloads like vanilla. */
    private void openVanillaScreen() {
        final Minecraft mc = Minecraft.getInstance();
        Screens.set(mc, new PackSelectionScreen(mc.getResourcePackRepository(), repo -> {
            mc.options.updateResourcePacks(repo);
            Screens.set(mc, screen);
        }, mc.getResourcePackDirectory(), Component.translatable("resourcePack.title")));
    }

    /** Rows shown (tests). */
    public int rowCount() {
        return panel.rowCount();
    }

    /** Every row's title, state and button labels (tests). */
    public String panelStateForTest() {
        return panel.stateForTest();
    }

    public List<LibraryScan.Item> items() {
        return items;
    }

    /** The first row whose file this is, pressed like a click (tests). */
    public boolean pressPrimary(String file) {
        if (items == null) return false;
        for (LibraryScan.Item it : items) {
            if (it.file.equals(file)) {
                LibraryPanel.Row r = new LibraryPanel.Row();
                r.item = it;
                r.applied = PackApplier.get().isSelected(it.file);
                primary(r);
                return true;
            }
        }
        return false;
    }

    @Override
    public void visitChildren(Consumer<AbstractWidget> visitor) {
        visitor.accept(show);
        visitor.accept(profile);
        visitor.accept(panel);
        visitor.accept(undo);
        visitor.accept(folder);
        visitor.accept(order);
    }

    @Override
    public void doLayout(ScreenRectangle area) {
        int bottomRow = area.bottom() - 26;
        int top = area.top() + 6;
        panel.setX(area.left());
        panel.setWidth(area.width());
        // Show and Use for this server sit over the list's edges, like the search row on Discover.
        int left = area.left() + panel.listLeft();
        int listW = panel.listWidth();
        int topW = Math.min(TOP_W, (listW - 8) / 2);
        show.setWidth(topW);
        profile.setWidth(topW);
        show.setPosition(left, top);
        profile.setPosition(left + listW - topW, top);
        panel.setY(top + 20 + 6);
        panel.setHeight(Math.max(20, bottomRow - 6 - panel.getY()));
        int buttonW = Math.min(BUTTON_W, (area.width() - 16 - 2 * 8) / 3);
        undo.setWidth(buttonW);
        folder.setWidth(buttonW);
        order.setWidth(buttonW);
        int total = 3 * buttonW + 2 * 8;
        int x = area.left() + (area.width() - total) / 2;
        undo.setPosition(x, bottomRow);
        folder.setPosition(x + buttonW + 8, bottomRow);
        order.setPosition(x + 2 * (buttonW + 8), bottomRow);
    }
}
