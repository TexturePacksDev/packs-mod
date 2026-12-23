package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.ui.PackScreens;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.Mc;
import gg.texturepacks.mod.gui.compat.PackSelectionScreens;
import gg.texturepacks.mod.gui.compat.PacksBaseScreen;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import gg.texturepacks.mod.gui.compat.ScreenWidgets;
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
import net.minecraft.client.gui.screens.ConfirmScreen;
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
 * Where players find Packs (SPEC section 4), through the loader's screen events (Fabric's
 * ScreenEvents, NeoForge's ScreenEvent):
 * <ul>
 *   <li>a "Browse Packs" button in the vanilla Resource Packs screen, joined to the footer row of
 *       buttons found by position (no label text, no fixed offsets);</li>
 *   <li>the same button on any screen a mod or custom client opens in place of the Resource Packs
 *       screen (Packed Packs, OneClient, ...). Such a screen is recognised by being opened instead
 *       of the vanilla one ({@link #beforeOpen}), or by its name. Nothing is expected of it: the
 *       button is put back when the screen rebuilds its widgets, and is drawn and clicked by Packs
 *       when the screen does neither ({@link #afterRender}, {@link #takeClick});</li>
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

    /** OneClient's own title and pause menus, which are not the game's classes. */
    private static final java.util.Set<String> CLIENT_MENUS = java.util.Set.of(
            "org.polyfrost.polyplus.client.gui.PolyPlusMainMenuScreen",
            "org.polyfrost.polyplus.client.gui.PolyPlusLobbyScreen",
            "org.polyfrost.polyplus.client.gui.pausescreen.OneClientPauseScreen");

    private static KeyMapping openKey;
    /** The button on each Resource Packs screen that is not the game's own. */
    private static final java.util.Map<Screen, EntryButton> placed = new java.util.WeakHashMap<Screen, EntryButton>();
    /** The game's own Resource Packs screen being opened now: another screen set up meanwhile replaces it. */
    private static Screen opening;
    /** Where one of our buttons was pressed; Packs opens at the end of the tick. */
    private static Screen pressed;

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
        if (opening != null && screen != opening && !(screen instanceof PacksBaseScreen) && !(screen instanceof ConfirmScreen)) {
            PackSelectionScreens.replaced(opening, screen);
        }
        if (isVanillaPacks(screen) && addBrowseButton(screen, width, widgets, add)) return;
        if (isPacks(screen)) placeButton(screen, add);
    }

    // ------------------------------------------------------------------ replaced Resource Packs screens

    /** The game was asked to open {@code screen} (before other mods' changes to that). */
    public static void beforeOpen(Screen screen) {
        if (screen == null || !isVanillaPacks(screen)) return;
        PackSelectionScreens.opening(screen, Screens.current(Minecraft.getInstance()));
        opening = screen;
    }

    public static void afterOpen() {
        opening = null;
    }

    private static boolean isVanillaPacks(Screen screen) {
        return screen instanceof PackSelectionScreen && isResourcePackScreen(screen);
    }

    /** The title screen, the game's or OneClient's. */
    public static boolean isTitle(Screen screen) {
        return screen instanceof TitleScreen || (screen != null && CLIENT_MENUS.contains(screen.getClass().getName()) && !screen.isPauseScreen()
                && Minecraft.getInstance().level == null);
    }

    /** The Resource Packs screen, the game's or whatever stands in for it. */
    public static boolean isPacks(Screen screen) {
        if (isVanillaPacks(screen) || PackSelectionScreens.isReplacement(screen)) return true;
        return !(screen instanceof PackSelectionScreen) && PackScreens.looksLikeOne(screen.getClass().getName())
                && !PackSelectionScreens.listsOtherPacks(screen);
    }

    /** True when the loader glue has to call {@link #afterRender} and {@link #takeClick} for this screen. */
    public static boolean hasButton(Screen screen) {
        return placed.containsKey(screen);
    }

    /** The button on {@code screen}, or null (for tests). */
    public static AbstractWidget buttonForTest(Screen screen) {
        return placed.get(screen);
    }

    private static void placeButton(Screen screen, Consumer<AbstractWidget> add) {
        EntryButton button = placed.get(screen);
        if (button == null) placed.put(screen, button = new EntryButton(screen));
        List<PackScreens.Box> taken = ScreenWidgets.boxes(screen, button);
        int full = EntryButton.fullWidth();
        PackScreens.Box box = taken.isEmpty() ? PackScreens.corner(screen.getClass().getName(), screen.width, full)
                : PackScreens.header(screen.width, screen.height, taken,
                        Minecraft.getInstance().font.width(screen.getTitle()), full, EntryButton.ICON_W);
        button.place(box);
        button.covers = false;
        for (PackScreens.Box b : taken) button.covers |= box.touches(b);
        if (!screen.children().contains(button)) add.accept(button);
    }

    /** The end of a client tick: opens Packs after a press, and keeps the button in its place. */
    public static void tick(Minecraft mc) {
        Screen screen = Screens.current(mc);
        Screen from = pressed;
        pressed = null;
        opening = null;
        if (screen == null) return;
        if (from == screen) {
            PacksClient.openScreen(screen);
            return;
        }
        // Some screens lay their widgets out after their init, or throw them away and make new ones.
        if (placed.containsKey(screen)) placeButton(screen, w -> ScreenWidgets.add(screen, w));
    }

    static void press(Screen screen) {
        pressed = screen;
    }

    /** After {@code screen} drew itself: draws the button when the screen did not. */
    public static void afterRender(Screen screen, Gfx g, int mouseX, int mouseY) {
        EntryButton button = placed.get(screen);
        if (button == null) return;
        button.overlay = !button.drawn;
        button.drawn = false;
        if (button.overlay) g.above(() -> button.paint(g, mouseX, mouseY));
    }

    /** A left click {@code screen} has not seen yet: true when it was on a button the screen would miss. */
    public static boolean takeClick(Screen screen, double x, double y, int button) {
        EntryButton ours = placed.get(screen);
        if (ours == null || !(ours.overlay || ours.covers) || PacksWidget.button(button) != 0 || !ours.contains(x, y)) return false;
        ours.press();
        return true;
    }

    // ------------------------------------------------------------------ key in menus

    /** Screens where the Packs key opens Packs (the loader glue listens to key presses there). */
    public static boolean acceptsKey(Screen screen) {
        return screen instanceof TitleScreen || screen instanceof PauseScreen || screen instanceof OptionsScreen
                || isVanillaPacks(screen);
    }

    /** A key press that a custom client's own menu had no use for (see {@code ScreenMixin}). */
    public static void onUnusedKey(Screen screen, Object rawEvent, int key, int scancode) {
        if (!CLIENT_MENUS.contains(screen.getClass().getName()) || acceptsKey(screen)) return;
        if (Keys.matches(openKey, rawEvent, key, scancode) && !Mc.controlDown()) press(screen);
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

    /** Joins the footer row; false when the screen has none. */
    private static boolean addBrowseButton(Screen screen, int width, List<AbstractWidget> widgets, Consumer<AbstractWidget> add) {
        Button ours = null;
        for (AbstractWidget w : widgets) {
            if (MARKED.contains(w) && w instanceof Button b) ours = b;
        }
        // The footer row: the lowest line of plain buttons.
        int footerY = Integer.MIN_VALUE;
        for (AbstractWidget w : widgets) {
            if (w instanceof Button && w != ours && w.getHeight() == 20 && w.getY() > footerY) footerY = w.getY();
        }
        if (footerY == Integer.MIN_VALUE) return false;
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
        return true;
    }

    // ------------------------------------------------------------------ helpers

    private static AbstractWidget find(List<AbstractWidget> widgets, String key) {
        for (AbstractWidget w : widgets) {
            if (w.getMessage().getContents() instanceof TranslatableContents t && key.equals(t.getKey())) return w;
        }
        return null;
    }
}
