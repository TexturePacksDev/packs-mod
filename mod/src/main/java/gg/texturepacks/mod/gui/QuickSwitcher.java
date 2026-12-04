package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.apply.SeeThroughGuard;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.get.GetFlow;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.PacksBaseScreen;
import gg.texturepacks.mod.gui.pack.TextLine;
import net.minecraft.client.gui.layouts.FrameLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * The quick switcher (SPEC section 6): a small popup over the game with the player's liked
 * packs, numbered 1 to 9. A number key or a click applies that pack with one reload (or takes it
 * off when it is the one on); a liked pack that is not installed for this version is fetched with
 * a normal Get. Opened by its own key, which is unbound until the player picks one in Key Binds.
 * Built from memory only (likes, recently applied, the library manifest, recently viewed cards): no disk, no
 * network on open. Drawn like the other popups: a flat scrim, a flat {@link Theme#MODAL} panel with a
 * 1 px border and the {@link Theme#modalTitle} at its top left, vanilla buttons; the pack that is on
 * says "Applied" in green.
 */
public final class QuickSwitcher extends PacksBaseScreen {
    public static final int MAX = 9;
    private static final int ROW_W = 220;
    /** Panel padding around the layout. */
    private static final int PAD_X = 16;
    private static final int PAD_Y = 14;
    /** The title's inset from the panel's top left corner. */
    private static final int TITLE_INSET = 10;
    /** Panel top to the layout: the title inset, the 1.5x title (12 px) and a gap. */
    private static final int TOP = TITLE_INSET + 12 + 8;

    /** One pack in the list. */
    static final class Entry {
        String slug;
        String title;
        /** The install for this version, or null (then a Get fetches it). */
        Library.Entry install;
        ModCard card;
        boolean applied;
    }

    private final Screen parent;
    private final List<Entry> entries = new ArrayList<Entry>();
    private LinearLayout layout = LinearLayout.vertical();

    public QuickSwitcher(Screen parent) {
        super(Component.translatable("packs.switcher.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        entries.clear();
        collect();
        layout = LinearLayout.vertical();
        layout.spacing(4).defaultCellSetting().alignHorizontallyCenter();
        if (entries.isEmpty()) {
            TextLine none = new TextLine(ROW_W);
            PacksCore core = PacksClient.coreOrNull();
            boolean signedIn = core != null && core.likes().signedIn();
            none.set(Component.translatable(signedIn ? "packs.switcher.empty" : "packs.switcher.empty_signed_out"), Colors.SECONDARY);
            layout.addChild(none);
            TextLine how = new TextLine(ROW_W);
            how.set(Component.translatable(signedIn ? "packs.switcher.how" : "packs.switcher.how_signed_out"), Colors.SECONDARY);
            layout.addChild(how);
        }
        for (int i = 0; i < entries.size(); i++) {
            final int index = i;
            layout.addChild(new SleekButton(ROW_W, 20, label(i), Theme.Style.SECONDARY, () -> choose(index)));
        }
        if (!entries.isEmpty()) {
            TextLine hint = new TextLine(ROW_W);
            hint.set(entries.size() == 1 ? Component.translatable("packs.switcher.hint.one")
                    : Component.translatable("packs.switcher.hint", entries.size()), Colors.SECONDARY);
            layout.addChild(hint);
        }
        layout.addChild(new SleekButton(ROW_W, 20, CommonComponents.GUI_CANCEL, Theme.Style.SECONDARY, this::onClose));
        layout.visitWidgets(this::addRenderableWidget);
        repositionElements();
    }

    /**
     * Liked packs with an install for this version first, then the ones a Get would fetch.
     * Signed out (no likes): the packs applied lately, installed ones only.
     */
    private void collect() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return;
        int fmt = core.game().packFormat();
        PackApplier applier = PackApplier.get();
        List<Entry> later = new ArrayList<Entry>();
        boolean signedIn = core.likes().signedIn();
        List<String> slugs = signedIn ? core.likes().list() : core.recents().appliedList();
        for (String slug : slugs) {
            if (entries.size() + later.size() >= MAX * 2) break;
            Entry e = new Entry();
            e.slug = slug;
            for (Library.Entry l : core.library().allOf(slug)) {
                if (l.color == null && l.fmt == fmt) {
                    e.install = l;
                    break;
                }
            }
            e.card = signedIn ? core.likes().card(slug) : null;
            if (e.card == null) e.card = core.recents().card(slug);
            e.title = e.install != null ? e.install.title : e.card != null ? e.card.title : null;
            if (e.title == null || e.title.isEmpty()) continue;
            e.applied = e.install != null && applier.isSelected(e.install.file);
            if (e.install != null) entries.add(e);
            else if (signedIn && e.card != null && ModCard.isValidSlug(e.card.slug)) later.add(e);
        }
        for (Entry e : later) entries.add(e);
        while (entries.size() > MAX) entries.remove(entries.size() - 1);
    }

    private Component label(int i) {
        Entry e = entries.get(i);
        Component text = Component.translatable("packs.switcher.entry", i + 1, Ui.trim(font, e.title, ROW_W - 90));
        if (e.applied) {
            return Component.translatable("packs.switcher.entry", text, Component.translatable("packs.get.applied").withColor(Colors.SUCCESS));
        }
        if (e.install == null) {
            return Component.translatable("packs.switcher.entry", text, Component.translatable("packs.pack.get").withColor(Colors.SECONDARY));
        }
        return text;
    }

    /** Number of packs listed (tests). */
    public int count() {
        return entries.size();
    }

    /** Picks entry {@code i}: applies it, takes it off when it is on, or starts its Get. */
    public void choose(int i) {
        if (i < 0 || i >= entries.size()) return;
        final Entry e = entries.get(i);
        final PacksCore core = PacksClient.coreOrNull();
        onClose();
        if (core == null) return;
        if (e.install == null) {
            GetFlow flow = GetFlow.of(e.card);
            flow.reset();
            flow.start();
            return;
        }
        final String file = e.install.file;
        if (e.applied) {
            PackApplier.get().remove(file, e.title, null);
            return;
        }
        SeeThroughGuard.beforeApply(core, file, e.title, true, ok -> {
            if (ok && !PackApplier.get().apply(file, e.title, null, false, System.nanoTime(), null)) {
                gg.texturepacks.mod.gui.compat.Mc.toast(Component.translatable("packs.get.not_a_pack"), null);
            }
        });
    }

    @Override
    protected boolean handleKey(Object rawEvent, int key, int modifiers) {
        int digit = Keys.digit(key);
        if (digit >= 1 && digit <= entries.size()) {
            choose(digit - 1);
            return true;
        }
        return false;
    }

    @Override
    protected void repositionElements() {
        layout.arrangeElements();
        // The panel (title space above the layout, padding below) is what sits centred
        FrameLayout.centerInRectangle(layout, new ScreenRectangle(0, (TOP - PAD_Y) / 2, width, height));
    }

    @Override
    public void onClose() {
        Screens.set(minecraft, parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void drawMenuBackground(Gfx g) {
        g.fill(0, 0, width, height, Theme.MODAL_SCRIM);
        int px = layout.getX() - PAD_X;
        int py = layout.getY() - TOP;
        Theme.modalSurface(g, px, py, layout.getWidth() + 2 * PAD_X, layout.getHeight() + TOP + PAD_Y, 0);
        Theme.modalTitle(g, px + TITLE_INSET, py + TITLE_INSET, getTitle());
    }
}
