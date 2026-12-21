package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.install.ApplyHistory;
import gg.texturepacks.mod.core.install.LibraryScan;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.platform.LegacyMainThread;
import gg.texturepacks.mod.legacy.apply.LegacyApplier;
import gg.texturepacks.mod.legacy.apply.SeeThroughGuard;
import gg.texturepacks.mod.legacy.get.GetFlow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiScreenResourcePacks;
import net.minecraft.client.gui.GuiYesNo;
import net.minecraft.client.gui.GuiYesNoCallback;
import net.minecraft.client.resources.ResourcePackRepository;
import org.lwjgl.opengl.GL11;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Library on 1.7.10: installed packs as a list in the vanilla Resource Packs list's language
 * (32 px pack icon, title, Applied or Off, one quiet detail line), Packs installs first, then the
 * player's other packs (identified ones get their title and page). Row actions: Apply, Remove
 * or Update; Page; Delete (only files Packs made, with vanilla's confirm). Show: All Packs or
 * Liked (core Likes, the same list as the pack page's heart). Applying asks first when the pack makes
 * solid blocks see-through. Footer: Undo, Open pack folder, Pack order (the vanilla Resource
 * Packs screen), and Done.
 */
public final class LibraryPanel extends Panel {
    private static final int ID_UNDO = 300;
    private static final int ID_FOLDER = 301;
    private static final int ID_ORDER = 302;
    private static final int ID_SHOW = 303;
    private static final int ID_ROW = 1000;
    private static final int ROW_H = 36;
    private static final int HEADER_H = 16;
    private static final int A_PRIMARY = 0;
    private static final int A_PAGE = 1;
    private static final int A_DELETE = 2;
    /** Show only liked packs (remembered for the game session). */
    private static boolean likedOnly;

    private final Scroll scroll = new Scroll();
    private List<LibraryScan.Item> items;
    private boolean scanning;
    private GuiButton undo;
    private GuiButton show;
    private final List<GuiButton> rowButtons = new ArrayList<GuiButton>();
    private int left;
    private int contentW;
    private final Runnable onApplied = new Runnable() {
        @Override
        public void run() {
            rescan();
        }
    };

    @Override
    public int footerHeight() {
        return 56;
    }

    @Override
    public float scroll() {
        return scroll.value;
    }

    @Override
    public void init(int width, int height) {
        PacksCore likesCore = LegacyClient.coreOrNull();
        if (likesCore != null) likesCore.likes().refresh();
        contentW = Math.min(width - 32, 460);
        left = (width - contentW) / 2 - 4;
        int y = height - 52;
        int bw = Math.min(120, (width - 24) / 3);
        int x0 = width / 2 - (bw * 3 + 8) / 2;
        undo = add(new GuiButton(ID_UNDO, x0, y, bw, 20, Ui.tr("packs.library.undo")));
        add(new GuiButton(ID_FOLDER, x0 + bw + 4, y, bw, 20, Ui.trim(Ui.tr("packs.library.folder_button"), bw - 8)));
        GuiButton order = add(new GuiButton(ID_ORDER, x0 + 2 * (bw + 4), y, bw, 20, Ui.tr("packs.library.order")));
        screen.setTooltip(order, Ui.tr("packs.library.order.tooltip"));
        show = addList(new GuiButton(ID_SHOW, 0, 0, 120, 20, showLabel()));
        screen.setTooltip(show, Ui.tr("packs.library.show.tooltip"));
        rowButtons.clear();
        // The old row buttons are gone with the old screen layout: forget them (no stale rows).
        rowKind.clear();
        rowItem.clear();
        LegacyApplier.get().removeListener(onApplied);
        LegacyApplier.get().addListener(onApplied);
        LegacyClient.whenReady(new Runnable() {
            @Override
            public void run() {
                rescan();
            }
        });
    }

    private void rescan() {
        PacksCore core = LegacyClient.coreOrNull();
        if (core == null || scanning) return;
        scanning = true;
        core.scanLibrary(true, new PacksCore.ScanListener() {
            @Override
            public void onScan(List<LibraryScan.Item> list, boolean done) {
                if (list != null) items = list;
                if (done) scanning = false;
            }
        });
    }

    private GuiButton rowButton(int index) {
        while (rowButtons.size() <= index) {
            GuiButton b = new GuiButton(ID_ROW + rowButtons.size(), 0, 0, 50, 20, "");
            rowButtons.add(b);
            addList(b);
        }
        return rowButtons.get(index);
    }

    @Override
    public void drawList(int mouseX, int mouseY, float partialTicks) {
        for (GuiButton b : rowButtons) b.visible = false;
        show.visible = false;
        PacksCore core = LegacyClient.coreOrNull();
        int top = screen.top();
        int bottom = screen.bottom();
        int y = top + 4 - (int) scroll.value;
        int y0 = y;
        undo.enabled = LegacyApplier.get().canUndo();
        ApplyHistory.Change last = LegacyApplier.get().lastChange();
        if (undo.enabled && last != null) {
            screen.setTooltip(undo, Ui.tr(last.applied ? "packs.library.undo.applied" : "packs.library.undo.removed", last.title));
        } else {
            screen.setTooltip(undo, null);
        }
        if (items == null) {
            Ui.centered(Ui.tr("packs.discover.loading"), width / 2, top + 20, Ui.GREY);
            scroll.set(0, bottom - top);
            return;
        }
        if (items.isEmpty()) {
            Ui.centered(Ui.tr("packs.library.empty"), width / 2, top + 20, Ui.GREY);
            scroll.set(0, bottom - top);
            return;
        }
        // Show: All Packs or Liked, at the top right of the list.
        show.width = Math.max(100, Ui.width(show.displayString) + 16);
        show.xPosition = left + contentW - show.width;
        show.yPosition = y;
        show.visible = y + 20 > top && y < bottom;
        y += 24;
        int button = 0;
        boolean managedHeader = false;
        boolean otherHeader = false;
        int shown = 0;
        for (LibraryScan.Item item : items) {
            if (likedOnly && (core == null || item.slug() == null || !core.likes().contains(item.slug()))) continue;
            shown++;
            if (item.managed() && !managedHeader) {
                managedHeader = true;
                Ui.text(Ui.tr("packs.library.section.packs"), left, y + 4, Ui.GREY);
                y += HEADER_H;
            } else if (!item.managed() && !otherHeader) {
                otherHeader = true;
                Ui.text(Ui.tr("packs.library.section.other"), left, y + 4, Ui.GREY);
                y += HEADER_H;
            }
            if (y + ROW_H > top && y < bottom) {
                button = drawRow(core, item, y, mouseX, mouseY, button);
            }
            y += ROW_H;
        }
        if (shown == 0) {
            boolean signedOut = core == null || !core.likes().signedIn();
            Ui.centered(Ui.tr(signedOut ? "packs.library.no_likes_signed_out" : "packs.library.no_likes"), width / 2, y + 12, Ui.GREY);
            y += 30;
        }
        scroll.set(y - y0 + 6, bottom - top);
    }

    private int drawRow(PacksCore core, LibraryScan.Item item, int y, int mouseX, int mouseY, int button) {
        boolean applied = LegacyApplier.get().isSelected(item.file);
        // Icon: the server's for identified packs, else the pack's own (the vanilla screen's icon).
        boolean iconDrawn = false;
        if (item.card != null && item.card.icon != null) iconDrawn = Tex.get().draw(Tex.get().image(item.card.icon, false), left, y, 32, 32);
        if (!iconDrawn) {
            ResourcePackRepository.Entry e = repoEntry(item.file);
            if (e != null) {
                e.bindTexturePackIcon(Minecraft.getMinecraft().getTextureManager());
                GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
                Ui.drawModalRectWithCustomSizedTexture(left, y, 0, 0, 32, 32, 32, 32);
            } else {
                Ui.image(Ui.UNKNOWN_PACK, left, y, 32, 32, 64, 64, 1f);
            }
        }
        int tx = left + 38;
        // Buttons on the right.
        boolean outdated = item.updateAvailable;
        String primary;
        if (applied) primary = Ui.tr(outdated ? "packs.get.update" : "packs.get.remove");
        else primary = Ui.tr(outdated ? "packs.get.update" : "packs.get.apply");
        int bx = left + contentW;
        if (item.managed()) {
            GuiButton del = rowButton(button++);
            setRow(del, A_DELETE, item, Ui.tr("packs.library.delete"), 50);
            bx -= del.width;
            place(del, bx, y + 6);
            bx -= 4;
        }
        if (item.slug() != null) {
            GuiButton page = rowButton(button++);
            setRow(page, A_PAGE, item, Ui.tr("packs.library.page"), 44);
            bx -= page.width;
            place(page, bx, y + 6);
            bx -= 4;
        }
        GuiButton main = rowButton(button++);
        setRow(main, A_PRIMARY, item, primary, Math.max(56, Ui.width(primary) + 12));
        bx -= main.width;
        place(main, bx, y + 6);
        GetFlow flow = item.slug() == null ? null : GetFlow.peek(item.slug());
        if (flow != null && flow.running()) {
            main.enabled = false;
            main.displayString = flow.stage() == GetFlow.Stage.DOWNLOADING ? Ui.tr("packs.players.percent", Math.round(flow.progress() * 100)) : Ui.tr("packs.players.getting");
        }
        int textW = bx - 6 - tx;
        RowText text = rowText(item, textW);
        Ui.text(text.title, tx, y + 2, Ui.WHITE);
        if (applied) Ui.text(Ui.tr("packs.get.applied"), tx, y + 12, Ui.GREEN);
        else if (outdated) Ui.text(Ui.tr("packs.library.update_available"), tx, y + 12, Ui.YELLOW);
        else Ui.text(Ui.tr("packs.library.off"), tx, y + 12, Ui.GREY);
        Ui.text(text.detail, tx, y + 22, Ui.DARK_GREY);
        if (text.titleCut && mouseX >= tx && mouseX < tx + textW && mouseY >= y + 2 && mouseY < y + 11) {
            screen.tip(item.title(), mouseX, mouseY);
        }
        return button;
    }

    /** A row's title and detail line cut to one width (made once per item and width, not per frame). */
    private static final class RowText {
        int width = -1;
        String title;
        String detail;
        boolean titleCut;
    }

    private final java.util.IdentityHashMap<LibraryScan.Item, RowText> rowTexts = new java.util.IdentityHashMap<LibraryScan.Item, RowText>();

    private RowText rowText(LibraryScan.Item item, int width) {
        RowText t = rowTexts.get(item);
        if (t == null) {
            // Items are replaced as a whole by each scan: drop the old ones rather than grow.
            if (rowTexts.size() >= 512) rowTexts.clear();
            t = new RowText();
            rowTexts.put(item, t);
        }
        if (t.width != width) {
            t.width = width;
            t.title = Ui.trim(item.title(), width);
            t.titleCut = Ui.width(item.title()) > width;
            t.detail = Ui.trim(detail(item), width);
        }
        return t;
    }

    private static String showLabel() {
        return Ui.tr("packs.library.show") + ": " + Ui.tr(likedOnly ? "packs.library.show.liked" : "packs.library.show.all");
    }

    private static void place(GuiButton b, int x, int y) {
        b.xPosition = x;
        b.yPosition = y;
        b.visible = true;
        b.enabled = true;
    }

    private void setRow(GuiButton b, int action, LibraryScan.Item item, String label, int w) {
        b.displayString = label;
        b.width = w;
        // Small Integers are shared and a known key is replaced in place: nothing is allocated per frame.
        rowKind.put(b, action);
        rowItem.put(b, item);
    }

    private final java.util.IdentityHashMap<GuiButton, Integer> rowKind = new java.util.IdentityHashMap<GuiButton, Integer>();
    private final java.util.IdentityHashMap<GuiButton, LibraryScan.Item> rowItem = new java.util.IdentityHashMap<GuiButton, LibraryScan.Item>();

    private static String detail(LibraryScan.Item item) {
        StringBuilder sb = new StringBuilder();
        String sep = Ui.tr("packs.separator");
        if (item.entry != null && "converted".equals(item.entry.kind)) sb.append(Ui.tr("packs.library.converted", "1.7.10"));
        else if (item.card != null && item.card.ver != null && !item.card.ver.isEmpty()) sb.append(Ui.tr("packs.pack.made_for", item.card.ver));
        if (item.folder) {
            if (sb.length() > 0) sb.append(sep);
            sb.append(Ui.tr("packs.library.folder"));
        } else if (item.size > 0) {
            if (sb.length() > 0) sb.append(sep);
            sb.append(Ui.size(item.size));
        }
        return sb.toString();
    }

    /** The game's packs by file name, read again only when the applier's generation moves (a scan or a reload). */
    private final java.util.Map<String, ResourcePackRepository.Entry> repoEntries = new java.util.HashMap<String, ResourcePackRepository.Entry>();
    private int repoGeneration = Integer.MIN_VALUE;

    private ResourcePackRepository.Entry repoEntry(String file) {
        int generation = LegacyApplier.get().generation();
        if (generation != repoGeneration) {
            repoGeneration = generation;
            repoEntries.clear();
            for (Object o : Minecraft.getMinecraft().getResourcePackRepository().getRepositoryEntriesAll()) {
                ResourcePackRepository.Entry e = (ResourcePackRepository.Entry) o;
                repoEntries.put(e.getResourcePackName(), e);
            }
        }
        return repoEntries.get(file);
    }

    @Override
    public void drawListOverlay(int mouseX, int mouseY) {
        scroll.draw(left + contentW + 8, screen.top(), screen.bottom());
    }

    @Override
    public void action(GuiButton b) {
        final PacksCore core = LegacyClient.coreOrNull();
        if (core == null) return;
        if (b.id == ID_UNDO) {
            LegacyApplier.get().undo(null);
            return;
        }
        if (b.id == ID_FOLDER) {
            Ui.openFolder(core.game().resourcePacksDir());
            return;
        }
        if (b.id == ID_ORDER) {
            Minecraft.getMinecraft().displayGuiScreen(new GuiScreenResourcePacks(screen));
            return;
        }
        if (b.id == ID_SHOW) {
            likedOnly = !likedOnly;
            show.displayString = showLabel();
            scroll.value = 0;
            PacksCore c = LegacyClient.coreOrNull();
            if (likedOnly && c != null) c.likes().refresh();
            return;
        }
        Integer kind = rowKind.get(b);
        final LibraryScan.Item item = rowItem.get(b);
        if (kind == null || item == null) return;
        int action = kind;
        if (action == A_PAGE) {
            ModCard card = item.card;
            if (card == null && item.entry != null) {
                card = new ModCard();
                card.slug = item.entry.slug;
                card.title = item.entry.title;
                card.normalize();
            }
            if (card != null) Minecraft.getMinecraft().displayGuiScreen(new PackScreen(screen, card));
        } else if (action == A_DELETE) {
            confirmDelete(core, item);
        } else if (action == A_PRIMARY) {
            primary(core, item);
        }
    }

    private void primary(PacksCore core, final LibraryScan.Item item) {
        boolean applied = LegacyApplier.get().isSelected(item.file);
        if (item.updateAvailable && item.card != null) {
            GetFlow flow = GetFlow.of(item.card);
            flow.reset();
            flow.start();
            return;
        }
        if (applied) {
            LegacyApplier.get().remove(item.file, item.title(), null);
            return;
        }
        if (!LegacyApplier.get().isAvailable(item.file)) LegacyApplier.get().rescan();
        String[] question = LegacyApplier.get().incompatibleQuestion(item.file);
        if (question != null) {
            final GuiScreen back = screen;
            Minecraft.getMinecraft().displayGuiScreen(new GuiYesNo(new GuiYesNoCallback() {
                @Override
                public void confirmClicked(boolean result, int id) {
                    Minecraft.getMinecraft().displayGuiScreen(back);
                    if (result) apply(item);
                }
            }, question[0], question[1], 0));
            return;
        }
        apply(item);
    }

    private void apply(final LibraryScan.Item item) {
        PacksCore core = LegacyClient.coreOrNull();
        if (core == null) return;
        // Packs that make solid blocks see-through are asked about once (some servers ban them).
        SeeThroughGuard.beforeApply(core, item.file, item.title(), new SeeThroughGuard.Then() {
            @Override
            public void decided(boolean go) {
                if (!go) return;
                boolean ok = LegacyApplier.get().apply(item.file, item.title(), null, false, System.nanoTime(), null);
                if (!ok) {
                    // Most often a pack made for a newer version in a resourcepacks/ folder shared with it.
                    Log.warn("the game did not accept " + Log.safe(item.file) + " as a resource pack");
                    Toasts.show(Ui.tr("packs.library.not_accepted", Ui.trim(item.title(), 110)));
                }
            }
        });
    }

    private void confirmDelete(final PacksCore core, final LibraryScan.Item item) {
        if (!item.managed()) return;
        final GuiScreen back = screen;
        Minecraft.getMinecraft().displayGuiScreen(new GuiYesNo(new GuiYesNoCallback() {
            @Override
            public void confirmClicked(boolean result, int id) {
                Minecraft.getMinecraft().displayGuiScreen(back);
                if (result) delete(core, item);
            }
        }, Ui.tr("packs.library.delete.title", item.title()), Ui.tr("packs.library.delete.message"), 0));
    }

    private void delete(final PacksCore core, final LibraryScan.Item item) {
        final File dir = core.game().resourcePacksDir();
        final Runnable now = new Runnable() {
            @Override
            public void run() {
                core.executors().io(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            core.library().deleteManaged(dir, item.file);
                        } catch (Exception e) {
                            Log.debug("delete failed: " + e);
                        }
                        LegacyMainThread.enqueue(new Runnable() {
                            @Override
                            public void run() {
                                LegacyApplier.get().rescan();
                                rescan();
                            }
                        });
                    }
                });
            }
        };
        if (LegacyApplier.get().isSelected(item.file)) {
            // An applied file leaves the stack first (Windows keeps open zips locked).
            LegacyApplier.get().remove(item.file, item.title(), new LegacyApplier.Done() {
                @Override
                public void onDone(boolean changed, long reloadMs) {
                    now.run();
                }
            });
        } else {
            now.run();
        }
    }

    @Override
    public void mouseClickedAnywhere(int mouseX, int mouseY, int button) {
        if (button == 0) scroll.press(mouseX, mouseY, left + contentW + 8, screen.top(), screen.bottom());
    }

    @Override
    public void mouseDragged(int mouseX, int mouseY) {
        scroll.drag(mouseY, screen.top(), screen.bottom());
    }

    @Override
    public void mouseReleased() {
        scroll.release();
    }

    @Override
    public void wheel(int direction, int mouseX, int mouseY) {
        scroll.wheel(direction);
    }

    @Override
    public void removed() {
        LegacyApplier.get().removeListener(onApplied);
    }

    /** Smoke clicks: the shown row button of the pack {@code slug} (its recolor or the plain pack) with that label. */
    /** Smoke: shows only liked packs (or every pack). */
    public static void showLikedForSmoke(boolean only) {
        likedOnly = only;
    }

    /** Smoke clicks: the Show button. */
    public GuiButton showButtonForSmoke() {
        return show;
    }

    public GuiButton rowButtonForSmoke(String slug, boolean recolor, String label) {
        for (GuiButton b : rowButtons) {
            LibraryScan.Item item = rowItem.get(b);
            if (item == null || !b.visible || item.entry == null || !slug.equals(item.entry.slug) || (item.entry.color != null) != recolor) continue;
            if (label.equals(b.displayString)) return b;
        }
        return null;
    }

    /** Smoke: rows known. */
    public int rows() {
        return items == null ? -1 : items.size();
    }

    /** Smoke: applies a file like the row's Apply (the see-through question included). */
    public boolean applyForSmoke(String file) {
        if (items == null) return false;
        for (LibraryScan.Item item : items) {
            if (item.file.equals(file)) {
                apply(item);
                return true;
            }
        }
        return false;
    }
}
