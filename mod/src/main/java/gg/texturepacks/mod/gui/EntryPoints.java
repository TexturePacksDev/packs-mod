package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.Mc;
import gg.texturepacks.mod.gui.compat.Widgets;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Where players find Packs (SPEC section 4), all through the loader's screen events (Fabric's
 * ScreenEvents, NeoForge's ScreenEvent), no mixin:
 * <ul>
 *   <li>a "Browse Packs" button in the vanilla Resource Packs screen, joined to the footer row of
 *       buttons found by position (no label text, no fixed offsets);</li>
 *   <li>a Packs icon button on the title screen beside the language and accessibility buttons,
 *       found by their translation keys, placed from their positions;</li>
 *   <li>the Packs key (B by default) on the title screen, pause menu, options and resource packs
 *       screens when no text field has focus.</li>
 * </ul>
 */
public final class EntryPoints {
    private static final int ICON_GAP = 4;
    private static final int FOOTER_SPACING = 8;
    /** Vanilla's footer button width (Button.Builder's default). */
    private static final int VANILLA_BUTTON_W = 150;
    /** Our own buttons, so a re-init after a resize never adds a second one. */
    private static final java.util.Set<AbstractWidget> MARKED =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<AbstractWidget, Boolean>());

    private static KeyMapping openKey;

    private EntryPoints() {
    }

    public static void setKey(KeyMapping key) {
        openKey = key;
    }

    /**
     * After a screen's init (the loader's event): adds the title icon or Browse Packs.
     *
     * @param widgets the screen's widgets now (read; positions may be changed)
     * @param add     adds a widget to the screen
     */
    public static void afterInit(Screen screen, int width, List<AbstractWidget> widgets, Consumer<AbstractWidget> add) {
        if (screen instanceof TitleScreen) addTitleButton(screen, width, widgets, add);
        if (screen instanceof PackSelectionScreen && isResourcePackScreen(screen)) addBrowseButton(screen, width, widgets, add);
    }

    // ------------------------------------------------------------------ key in menus

    /** Screens where the Packs key opens Packs (the loader glue listens to key presses there). */
    public static boolean acceptsKey(Screen screen) {
        return screen instanceof TitleScreen || screen instanceof PauseScreen || screen instanceof OptionsScreen
                || (screen instanceof PackSelectionScreen && isResourcePackScreen(screen));
    }

    /** Version-neutral screen key handler (rawEvent on 1.21.9+, key/scancode on older versions). */
    public static void onKey(Screen screen, Object rawEvent, int key, int scancode) {
        if (Keys.matches(openKey, rawEvent, key, scancode) && !Mc.controlDown() && !typing(screen)) open(screen);
    }

    /** True while a text field has focus anywhere in the screen (the key is then a letter). */
    private static boolean typing(GuiEventListener listener) {
        if (listener instanceof EditBox box) return box.isFocused();
        if (listener instanceof ContainerEventHandler container) {
            GuiEventListener focused = container.getFocused();
            return focused != null && typing(focused);
        }
        return false;
    }

    private static void open(Screen from) {
        Minecraft mc = Minecraft.getInstance();
        if (Screens.current(mc) != from) return;
        PacksClient.openScreen(from);
    }

    // ------------------------------------------------------------------ title screen

    private static void addTitleButton(Screen screen, int width, List<AbstractWidget> widgets, Consumer<AbstractWidget> add) {
        for (AbstractWidget w : widgets) {
            if (MARKED.contains(w)) return; // the screen kept its widgets: ours is still there
        }
        AbstractWidget language = find(widgets, "options.language");
        AbstractWidget accessibility = find(widgets, "options.accessibility");
        AbstractWidget anchor = accessibility != null ? accessibility : language;
        if (anchor == null) return; // another mod replaced the title screen: the key and the pack screen still work
        SpriteIconButton icon = Widgets.icon(Component.translatable("packs.title.button"), Ui.PACKS_ICON, 16, 16,
                b -> PacksClient.openScreen(screen));
        MARKED.add(icon);
        // The row the anchor sits in: square icon buttons on its line, side by side.
        List<AbstractWidget> row = new ArrayList<AbstractWidget>();
        for (AbstractWidget w : widgets) {
            if (w.getY() == anchor.getY() && w.getHeight() == anchor.getHeight() && w.getWidth() == anchor.getWidth()) row.add(w);
        }
        row.sort((a, b) -> Integer.compare(a.getX(), b.getX()));
        int rowLeft = row.get(0).getX();
        int rowRight = row.get(row.size() - 1).getX() + row.get(row.size() - 1).getWidth();
        boolean contiguous = rowRight - rowLeft == row.size() * anchor.getWidth() + (row.size() - 1) * ICON_GAP;
        boolean centered = contiguous && Math.abs((rowLeft + rowRight) - width) <= 1;
        int x = rowRight + ICON_GAP;
        if (centered) {
            // 26.x puts friends, language and accessibility in one centred row: stay centred.
            int shift = (anchor.getWidth() + ICON_GAP) / 2;
            for (AbstractWidget w : row) w.setX(w.getX() - shift);
            x = rowRight - shift + ICON_GAP;
        }
        icon.setPosition(x, anchor.getY());
        add.accept(icon);
    }

    // ------------------------------------------------------------------ resource packs screen

    private static boolean isResourcePackScreen(Screen screen) {
        return screen.getTitle().getContents() instanceof TranslatableContents t && "resourcePack.title".equals(t.getKey());
    }

    private static void addBrowseButton(Screen screen, int width, List<AbstractWidget> widgets, Consumer<AbstractWidget> add) {
        Button ours = null;
        for (AbstractWidget w : widgets) {
            if (MARKED.contains(w) && w instanceof Button b) ours = b;
        }
        // The footer row: the lowest line of plain buttons.
        int footerY = Integer.MIN_VALUE;
        for (AbstractWidget w : widgets) {
            if (w instanceof Button && w != ours && w.getHeight() == 20 && w.getY() > footerY) footerY = w.getY();
        }
        if (footerY == Integer.MIN_VALUE) return;
        List<AbstractWidget> row = new ArrayList<AbstractWidget>();
        for (AbstractWidget w : widgets) {
            if (w instanceof Button && w != ours && w.getY() == footerY) row.add(w);
        }
        row.sort((a, b) -> Integer.compare(a.getX(), b.getX()));
        if (ours == null) {
            ours = Button.builder(Component.translatable("packs.browse"), b -> PacksClient.openScreen(screen))
                    .width(VANILLA_BUTTON_W).build();
            ours.setTooltip(Tooltip.create(Component.translatable("packs.browse.tooltip")));
            MARKED.add(ours);
            add.accept(ours);
        }
        row.add(0, ours);
        // Same width for all, as wide as vanilla made them but never wider than the screen allows.
        int n = row.size();
        int natural = VANILLA_BUTTON_W;
        int fit = (width - 2 * FOOTER_SPACING - (n - 1) * FOOTER_SPACING) / n;
        int buttonW = Math.max(40, Math.min(natural, fit));
        int total = n * buttonW + (n - 1) * FOOTER_SPACING;
        int x = (width - total) / 2;
        for (AbstractWidget w : row) {
            w.setWidth(buttonW);
            w.setPosition(x, footerY);
            x += buttonW + FOOTER_SPACING;
        }
    }

    // ------------------------------------------------------------------ helpers

    private static AbstractWidget find(List<AbstractWidget> widgets, String key) {
        for (AbstractWidget w : widgets) {
            if (w.getMessage().getContents() instanceof TranslatableContents t && key.equals(t.getKey())) return w;
        }
        return null;
    }
}
