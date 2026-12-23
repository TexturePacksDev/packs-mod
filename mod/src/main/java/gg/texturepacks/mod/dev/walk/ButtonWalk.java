package gg.texturepacks.mod.dev.walk;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import gg.texturepacks.mod.gui.compat.Widgets;
import gg.texturepacks.mod.ClientHooks;
import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.apply.ServerProfiles;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.fixtures.FixtureHttp;
import gg.texturepacks.mod.core.fixtures.FixtureSession;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.install.PackStack;
import gg.texturepacks.mod.get.GetFlow;
import gg.texturepacks.mod.get.SignIn;
import gg.texturepacks.mod.gui.Links;
import gg.texturepacks.mod.gui.LinkScreen;
import gg.texturepacks.mod.gui.PacksScreen;
import gg.texturepacks.mod.gui.PacksSettingsScreen;
import gg.texturepacks.mod.gui.QuickSwitcher;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.SleekToggle;
import gg.texturepacks.mod.gui.compat.Keys;
import gg.texturepacks.mod.gui.compat.Mc;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import gg.texturepacks.mod.gui.discover.DiscoverState;
import gg.texturepacks.mod.gui.pack.HeartButton;
import gg.texturepacks.mod.gui.pack.PackScreen;
import gg.texturepacks.mod.gui.pack.ProgressButton;
import gg.texturepacks.mod.gui.pack.RecolorScreen;
import gg.texturepacks.mod.gui.pack.ScrollText;
import gg.texturepacks.mod.gui.tex.Textures;
import gg.texturepacks.mod.safety.SafeMode;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.TabButton;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * P3: every clickable of the mod through REAL input. The pointer moves to each control and the
 * game's own left button value is pressed and released through its mouse handler (26.3 numbers it
 * 1, SDL; earlier versions 0, GLFW), then the walk checks the effect that control must have (the
 * screen it opens, the setting it flips, the call that reaches the fixture server, the clipboard,
 * the focus, the screenshot shown ...), not merely that something changed. Then, per screen, Tab
 * from a fresh screen must reach every control, Enter or Space on each focused control must do the
 * same as its click, and a right click on every control must do nothing (the mod has no right-click
 * actions). Also the ways in: the title screen icon, Browse Packs in Resource Packs, the Packs key on
 * the title, options, resource packs and pause screens and in game, the two key bind entries in
 * Controls, and the quick switcher key.
 *
 * <p>Runs on the Fabric client gametest ({@code PacksAllButtonsGameTest}) and, for builds without
 * that API, from a dev run ({@code -Dpacks.walk}, {@link ThreadDriver}). Needs the fixture API.
 * Lines start with {@code [packs-walk]}: PASS, FAIL, SKIP and the summary.
 */
public final class ButtonWalk {
    private static final String TAG = "[packs-walk] ";
    private static final String DEWIER = "dewier-140k";
    private static final String BARE = "bare-bones";
    private static final String RECOLOR_PACK = "dewier-100k";
    private static final String PRIVATE = "wheezy-priv";
    private static final String LONG_TEXT = "flxme-50k";
    private static final UUID ENTHUSIAST = UUID.fromString("0a1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f11");
    private static final String LINK_CODE = "KQ7M2XRD";
    private static final int LEFT = InputConstants.MOUSE_BUTTON_LEFT;
    private static final int RIGHT = InputConstants.MOUSE_BUTTON_RIGHT;

    private final Driver d;
    /** "full": everything; "main": the NeoForge main path (open Packs, a pack, Get, Library, Account, Settings, Back and Done). */
    private final boolean full;
    private final String version;
    private final List<String> failures = new ArrayList<String>();
    private final List<String> untested = new ArrayList<String>();
    private final List<String> opened = new ArrayList<String>();
    private int clicks;
    private int keyChecks;
    private int rightClicks;
    private int tabScreens;
    private int passes;
    private int failShots;
    private ModCard dewier;
    private ModCard bare;
    private ModCard recolorPack;
    private ModCard privatePack;
    private ModCard longText;
    private int fmt;

    public ButtonWalk(Driver driver, boolean full, String version) {
        this.d = driver;
        this.full = full;
        this.version = version;
    }

    /** Runs the walk; throws an AssertionError listing the failures at the end. */
    public void run() {
        d.until(mc -> PacksClient.coreOrNull() != null && Screens.current(mc) instanceof TitleScreen && !Screens.hasOverlay(mc), "the title screen and the core");
        log("mouse left button value on this version: " + LEFT + ", right: " + RIGHT + " (" + version + ")");
        d.run(mc -> setGuiScale(mc, 2));
        d.ticks(5);
        PacksCore core = PacksClient.coreOrNull();
        fmt = core.game().packFormat();
        dewier = card(core, DEWIER);
        bare = card(core, BARE);
        recolorPack = card(core, RECOLOR_PACK);
        privatePack = card(core, PRIVATE);
        longText = card(core, LONG_TEXT);
        d.run(mc -> {
            KeyMapping open = ClientHooks.openKey();
            open.setKey(open.getDefaultKey());
            KeyMapping.resetMapping();
        });
        final String userClipboard = d.get(ButtonWalk::clipboard);
        Mc.openedForTest = what -> {
            synchronized (opened) {
                opened.add(what);
            }
        };
        try {
            cleanState();
            switchAccount("member");
            if (full) fullWalk();
            else mainPath();
        } finally {
            // Give the person at the PC their clipboard back.
            if (userClipboard != null) d.run(mc -> mc.keyboardHandler.setClipboard(userClipboard));
            Mc.openedForTest = null;
            System.clearProperty(FixtureSession.ACCOUNT_PROPERTY);
            System.clearProperty("packs.fixtures.offline");
            System.clearProperty("packs.fixtures.linkDenied");
            System.clearProperty("packs.fixtures.linkAfterMs");
        }
        log("WALK " + version + ": " + clicks + " real left clicks, " + keyChecks + " key checks, " + rightClicks
                + " right clicks, Tab walked on " + tabScreens + " screens, " + passes + " PASS, " + failures.size() + " FAIL");
        for (String u : untested) log("NOT TESTED " + u);
        if (!failures.isEmpty()) {
            for (String f : failures) log("FAIL " + f);
            throw new AssertionError(failures.size() + " controls failed the walk: " + failures);
        }
        log("All buttons walk passed on " + version);
    }

    // ------------------------------------------------------------------ the walks

    private void fullWalk() {
        entryPoints();
        walk("Discover home", this::openDiscover, back("gui.done", "TitleScreen"));
        walk("Discover results", () -> {
            openDiscover();
            int[] seeAll = d.get(mc -> ((PacksScreen) Screens.current(mc)).discover().panel().firstItemForTest(false));
            clickAt(seeAll[0] + seeAll[2] / 2.0, seeAll[1] + Math.min(seeAll[3], 30) / 2.0, LEFT);
            d.until(mc -> DiscoverState.resultsMode() && ((PacksScreen) Screens.current(mc)).isSettled(), "the results");
            d.ticks(3);
        }, back("gui.done", "TitleScreen"));
        downloadsWalks();
        walk("Filters", this::openFilters, back("gui.done", "PacksScreen"));
        walkOnly("Filters with 16x on", () -> {
            openFilters();
            clickSpot(spotByLabel("16x"));
            d.ticks(3);
        }, "packs.filters.reset");
        walk("Pack page", () -> openPack(dewier), back("gui.back", "PacksScreen", "gui.done", "TitleScreen"));
        // Pack descriptions are hidden for now, so the page has no More or Less to walk
        // (restore the "Pack page, long description" walks on longText with them).
        packPageStates();
        walk("Recolor", () -> {
            openPack(recolorPack);
            clickSpot(spotByKey("packs.pack.recolor"));
            d.until(mc -> Screens.current(mc) instanceof RecolorScreen, "the recolor popup");
            waitImages();
        }, back("gui.cancel", "PackScreen"));
        walkOnly("Recolor with a colour", () -> {
            openPack(recolorPack);
            clickSpot(spotByKey("packs.pack.recolor"));
            d.until(mc -> Screens.current(mc) instanceof RecolorScreen, "the recolor popup");
            waitImages();
            clickSpot(spotByLabel(Component.translatable("packs.color.red").getString()));
            d.ticks(5);
        }, Component.translatable("packs.recolor.get").getString());
        hexField();
        // An installed pack for the walks (a real Get on the pack page).
        getByClick(bare);
        walk("Account", () -> openPacks(1), back("gui.done", "TitleScreen"));
        switchAccount("free");
        walkOnly("Account, free account", () -> openPacks(1), "packs.enthusiasts.get");
        signOut();
        walkOnly("Account, signed out", () -> {
            signOut();
            System.setProperty(FixtureSession.ACCOUNT_PROPERTY, "member");
            openPacks(1);
        }, "packs.account.sign_in");
        switchAccount("member");
        walk("Settings", () -> {
            d.screen(() -> new PacksSettingsScreen(new PacksScreen(new TitleScreen())));
            d.ticks(10);
        }, back("gui.done", "PacksScreen"));
        walkOnly("Settings in safe mode", () -> {
            d.run(mc -> SafeMode.setForTest(true));
            d.screen(() -> new PacksSettingsScreen(new PacksScreen(new TitleScreen())));
            d.ticks(10);
        }, "packs.settings.safe_mode.leave");
        d.run(mc -> SafeMode.setForTest(false));
        linkScreens();
        switchAccount("member");
        walkOnly("Account sign-out", () -> {
            if (!d.get(mc -> PacksClient.coreOrNull().auth().state().phase == AuthService.Phase.SIGNED_IN)) switchAccount("member");
            openPacks(1);
        }, "packs.account.sign_out");
        switchAccount("member");
        keyBinds();
        worldWalks();
    }

    /** NeoForge smoke: the main path by real clicks. */
    private void mainPath() {
        entryPoints();
        walk("Discover home", this::openDiscover, back("gui.done", "TitleScreen"));
        walk("Pack page", () -> openPack(dewier), back("gui.back", "PacksScreen", "gui.done", "TitleScreen"));
        getByClick(bare);
        walk("Account", () -> openPacks(1), back("gui.done", "TitleScreen"));
        walk("Settings", () -> {
            d.screen(() -> new PacksSettingsScreen(new PacksScreen(new TitleScreen())));
            d.ticks(10);
        }, back("gui.done", "PacksScreen"));
        untested.add("main path mode: Filters, Recolor, What Packs sends, link screen, key binds, Players and the quick switcher are walked on Fabric only");
    }

    /** -Dpacks.walk.only=<part of a screen name>: only those walks (faster reruns while fixing). */
    private static boolean want(String screen) {
        String only = System.getProperty("packs.walk.only");
        return only == null || only.isEmpty() || screen.toLowerCase(java.util.Locale.ROOT).contains(only.toLowerCase(java.util.Locale.ROOT));
    }

    // ------------------------------------------------------------------ entry points

    private void entryPoints() {
        if (!want("entry")) return;
        // The title screen icon.
        d.screen(TitleScreen::new);
        d.ticks(5);
        Spot icon = spotByKeyOrNull("packs.title.button");
        if (icon == null) fail("Title screen / Packs icon", "not on the title screen");
        else {
            rightClickNoOp("Title screen", icon);
            clickExpect("Title screen", icon, "screen:PacksScreen", null);
        }
        // Browse Packs in vanilla's Resource Packs screen.
        d.screen(() -> resourcePacks(new TitleScreen()));
        d.ticks(10);
        Spot browse = spotByKeyOrNull("packs.browse");
        if (browse == null) fail("Resource Packs / Browse Packs", "not on the Resource Packs screen");
        else {
            rightClickNoOp("Resource Packs", browse);
            clickExpect("Resource Packs", browse, "screen:PacksScreen", null);
        }
        // The Packs key on the menus that take it.
        keyOpens("Title screen", TitleScreen::new);
        //? if >=26.1 && <26.3 {
        /*keyOpens("Options", () -> new OptionsScreen(new TitleScreen(), Minecraft.getInstance().options, false));*/
        //?} else {
        keyOpens("Options", () -> new OptionsScreen(new TitleScreen(), Minecraft.getInstance().options));
        //?}
        keyOpens("Resource Packs", () -> resourcePacks(new TitleScreen()));
        // B in the search box is a letter, not the Packs key.
        openDiscover();
        Spot search = spotByKey("packs.discover.search");
        clickSpot(search);
        d.key(InputConstants.KEY_B);
        d.type("b");
        d.ticks(3);
        String typed = d.get(mc -> Screens.current(mc) instanceof PacksScreen s ? s.discover().searchBox().getValue() : null);
        check("Discover / the Packs key while typing in search", "b".equals(typed), "the search box holds 'b' and Packs stays open (got " + typed + ")");
        d.run(mc -> {
            if (Screens.current(mc) instanceof PacksScreen s) s.discover().searchBox().setValue("");
        });
        DiscoverState.reset();
    }

    private Screen resourcePacks(Screen parent) {
        Minecraft mc = Minecraft.getInstance();
        return new PackSelectionScreen(mc.getResourcePackRepository(), repo -> {
        }, mc.getResourcePackDirectory(), Component.translatable("resourcePack.title"));
    }

    private void keyOpens(String where, java.util.function.Supplier<Screen> make) {
        d.screen(make);
        d.ticks(5);
        String before = d.get(mc -> className(Screens.current(mc)));
        if (d.get(mc -> focusedLeaf(mc) instanceof EditBox)) {
            // The screen starts with its search box focused (vanilla Resource Packs on 26.x): B is
            // a letter there and must not open Packs; once focus leaves the box (Tab) it does.
            d.key(InputConstants.KEY_B);
            d.ticks(5);
            keyChecks++;
            check(where + " / Packs key while its search box has focus", d.get(mc -> className(Screens.current(mc))).equals(before),
                    "stays (B is typed, not the Packs key)");
            d.key(Keys.TAB);
            d.ticks(2);
        }
        d.key(InputConstants.KEY_B);
        d.ticks(5);
        String after = d.get(mc -> className(Screens.current(mc)));
        keyChecks++;
        check(where + " / Packs key (B)", "PacksScreen".equals(after), "opens Packs (" + before + " -> " + after + ")");
        d.run(mc -> DiscoverState.reset());
    }

    // ------------------------------------------------------------------ pack page states

    private void packPageStates() {
        // Undo after a Get (the 8 s snackbar in the status row).
        walkOnly("Pack page after Get", () -> {
            removeInstall(BARE);
            openPack(bare);
            clickSpot(getSpot());
            waitIdle();
            d.until(mc -> spotsNow(mc).stream().anyMatch(s -> "packs.snackbar.undo".equals(s.langKey)), "the Undo action");
        }, "packs.snackbar.undo");
        removeInstall(BARE);
        // A free account at its daily cap: Get Pack Enthusiasts.
        switchAccount("capped");
        walkOnly("Pack page at the daily cap", () -> {
            openPack(bare);
            clickSpot(getSpot());
            waitIdle();
            d.until(mc -> spotsNow(mc).stream().anyMatch(s -> "packs.enthusiasts.get".equals(s.langKey)), "the cap's action");
        }, "packs.enthusiasts.get");
        // A member on a private pack: unlock it with the weekly pick (on the site).
        switchAccount("member");
        walkOnly("Pack page, private pack", () -> {
            openPack(privatePack);
            clickSpot(getSpot());
            waitIdle();
            d.until(mc -> spotsNow(mc).stream().anyMatch(s -> "packs.get.pick_unlock".equals(s.langKey)), "the weekly pick action");
        }, "packs.get.pick_unlock");
        // No connection: Retry tries the Get again.
        walkOnly("Pack page, offline", () -> {
            System.clearProperty("packs.fixtures.offline");
            openPack(bare);
            System.setProperty("packs.fixtures.offline", "true");
            clickSpot(getSpot());
            waitIdle();
            d.until(mc -> spotsNow(mc).stream().anyMatch(s -> "packs.action.retry".equals(s.langKey)), "Retry");
        }, "packs.action.retry");
        System.clearProperty("packs.fixtures.offline");
        d.run(mc -> {
            for (String slug : new String[]{BARE, PRIVATE}) {
                GetFlow f = GetFlow.peek(slug);
                if (f != null) f.reset();
            }
        });
    }

    private Spot getSpot() {
        return d.get(mc -> {
            for (Spot s : spotsNow(mc)) if (s.widget instanceof ProgressButton) return s;
            throw new AssertionError("no Get button on " + className(Screens.current(mc)));
        });
    }

    /** Gets a pack with a real click on the pack page's Get and waits until it is on. */
    private void getByClick(ModCard card) {
        removeInstall(card.slug);
        openPack(card);
        clickSpot(getSpot());
        waitIdle();
        d.until(mc -> PacksClient.coreOrNull().library().allOf(card.slug).size() > 0, card.slug + " installed");
        d.screen(() -> null);
    }

    /** Recolor: the hex box takes a colour typed key by key. */
    private void hexField() {
        openPack(recolorPack);
        clickSpot(spotByKey("packs.pack.recolor"));
        d.until(mc -> Screens.current(mc) instanceof RecolorScreen, "the recolor popup");
        clickSpot(spotByKey("packs.recolor.hex"));
        d.type("#ff8800");
        d.ticks(30);
        String color = d.get(mc -> Screens.current(mc) instanceof RecolorScreen r ? r.color() : null);
        String hex = d.get(mc -> Screens.current(mc) instanceof RecolorScreen r ? r.hexForTest() : null);
        keyChecks++;
        check("Recolor / Hex colour typed", "ff8800".equals(color), "typing #ff8800 picks that colour (box '" + hex + "', colour " + color + ")");
        d.screen(() -> null);
    }

    /** Library: Delete, then Yes on the question with a real click, removes the file. */
    private void libraryDelete() {
        openPacks(1);
        Spot del = d.get(mc -> {
            for (Spot s : spotsNow(mc)) if (s.expect != null && s.expect.equals("screen:ConfirmScreen")) return s;
            return null;
        });
        if (del == null) {
            fail("Library / Delete then Yes", "no Delete button");
            return;
        }
        int before = d.get(mc -> PacksClient.coreOrNull().library().entries().size());
        clickSpot(del);
        d.until(mc -> Screens.current(mc) instanceof ConfirmScreen, "the delete question");
        Spot yes = d.get(mc -> spotsNow(mc).get(0));
        clickSpot(yes);
        waitIdle();
        d.ticks(5);
        int after = d.get(mc -> PacksClient.coreOrNull().library().entries().size());
        check("Library / Delete then " + yes.label, after == before - 1, "the pack file is gone (" + before + " -> " + after + " installs)");
        d.screen(() -> null);
    }

    // ------------------------------------------------------------------ link screen

    private void linkScreens() {
        signOut();
        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, "link");
        System.setProperty("packs.fixtures.linkAfterMs", "3600000");
        d.run(mc -> PacksClient.coreOrNull().editSettings(st -> st.streamerMode = false));
        walk("Link", this::openLink, back("gui.cancel", "TitleScreen"));
        d.run(mc -> PacksClient.coreOrNull().editSettings(st -> st.streamerMode = true));
        walkOnly("Link in Streamer Mode", this::openLink, "packs.link.show");
        d.run(mc -> PacksClient.coreOrNull().editSettings(st -> st.streamerMode = false));
        walkOnly("Link declined", () -> {
            System.setProperty("packs.fixtures.linkDenied", "true");
            openLink();
            d.until(mc -> spotsNow(mc).stream().anyMatch(s -> "packs.link.try_again".equals(s.langKey)), "Try again");
            System.clearProperty("packs.fixtures.linkDenied");
        }, "packs.link.try_again");
        System.clearProperty("packs.fixtures.linkDenied");
        System.clearProperty("packs.fixtures.linkAfterMs");
        d.screen(TitleScreen::new);
    }

    private void openLink() {
        d.screen(TitleScreen::new);
        d.ticks(2);
        d.run(mc -> PacksClient.coreOrNull().auth().signIn());
        if (!Boolean.getBoolean("packs.fixtures.linkDenied")) {
            d.until(mc -> PacksClient.coreOrNull().auth().state().phase == AuthService.Phase.LINK_REQUIRED, "a link code");
        }
        d.screen(() -> new LinkScreen(new TitleScreen(), new SignIn.Result() {
            @Override
            public void signedIn() {
            }

            @Override
            public void failed(AuthService.State state) {
            }
        }));
        if (!Boolean.getBoolean("packs.fixtures.linkDenied")) {
            d.until(mc -> spotsNow(mc).stream().anyMatch(s -> "packs.link.open_browser".equals(s.langKey)), "Open browser active");
        }
        d.ticks(3);
    }

    // ------------------------------------------------------------------ key binds

    /** The two Packs entries in Controls, Key Binds: a real click picks the entry, a key press binds it. */
    private void keyBinds() {
        if (!want("key binds")) return;
        for (int which = 0; which < 2; which++) {
            final boolean openKey = which == 0;
            String name = openKey ? "Open Packs" : "Quick switcher";
            d.screen(() -> new KeyBindsScreen(new TitleScreen(), Minecraft.getInstance().options));
            d.ticks(5);
            // Scroll the row into view first; its button takes the new position at the next frame.
            d.get(mc -> keyEntryButton(mc, openKey ? ClientHooks.openKey() : ClientHooks.switcherKey()));
            d.ticks(3);
            Spot change = d.get(mc -> keyEntryButton(mc, openKey ? ClientHooks.openKey() : ClientHooks.switcherKey()));
            if (change == null) {
                fail("Key Binds / " + name, "no entry for the Packs key");
                continue;
            }
            clickSpot(change);
            boolean selected = d.get(mc -> Screens.current(mc) instanceof KeyBindsScreen k
                    && k.selectedKey == (openKey ? ClientHooks.openKey() : ClientHooks.switcherKey()));
            check("Key Binds / " + name + " entry", selected, "a click starts binding that key");
            d.key(InputConstants.KEY_K);
            d.ticks(3);
            String bound = d.get(mc -> (openKey ? ClientHooks.openKey() : ClientHooks.switcherKey()).saveString());
            String k = d.get(mc -> ClientHooks.keyboard().getOrCreate(InputConstants.KEY_K).getName());
            keyChecks++;
            check("Key Binds / " + name + " bound by a key press", k.equals(bound), "pressing K binds it (" + bound + ")");
            d.run(mc -> {
                KeyMapping m = openKey ? ClientHooks.openKey() : ClientHooks.switcherKey();
                m.setKey(m.getDefaultKey());
                KeyMapping.resetMapping();
                mc.options.save();
            });
        }
        d.screen(TitleScreen::new);
    }

    /** The change button of the Key Binds row of {@code key}, scrolled into view. */
    private static Spot keyEntryButton(Minecraft mc, KeyMapping key) {
        Screen screen = Screens.current(mc);
        if (!(screen instanceof KeyBindsScreen)) return null;
        for (GuiEventListener child : screen.children()) {
            if (!(child instanceof AbstractSelectionList<?> list)) continue;
            for (Object entry : list.children()) {
                try {
                    java.lang.reflect.Field f = entry.getClass().getDeclaredField("key");
                    f.setAccessible(true);
                    if (f.get(entry) != key) continue;
                    for (java.lang.reflect.Method m : AbstractSelectionList.class.getDeclaredMethods()) {
                        if (m.getName().equals("centerScrollOn") && m.getParameterCount() == 1) {
                            m.setAccessible(true);
                            m.invoke(list, entry);
                        }
                    }
                    AbstractWidget button = (AbstractWidget) ((ContainerEventHandler) entry).children().get(0);
                    // The row's position follows the scroll at the next layout; read it from the entry.
                    return new Spot("keybind", button.getMessage().getString(), null, "button", null,
                            button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0, button);
                } catch (ReflectiveOperationException ignored) {
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ in a world

    private void worldWalks() {
        if (!want("world") && !want("players") && !want("quick switcher") && !want("library in a world")) return;
        d.openWorld();
        d.run(WorldFakes::addPlayers);
        d.until(mc -> PacksClient.coreOrNull().presence().get(ENTHUSIAST) != null, "the fake players' presence");
        // The Packs key in game: looking at a Packs player it opens their pack (the look-at card's
        // "Press B to view"); looking away it opens Packs. Then on the pause menu.
        d.screen(() -> null);
        d.run(mc -> {
            mc.player.setYRot(0f);
            mc.player.setXRot(0f);
            mc.player.setYHeadRot(0f);
            gg.texturepacks.mod.social.LookAtCard.clearCombat();
        });
        try {
            d.until(mc -> DEWIER.equals(gg.texturepacks.mod.social.LookAtCard.shownSlug()), "the look-at card");
            d.key(InputConstants.KEY_B);
            d.ticks(5);
            keyChecks++;
            check("In game / Packs key on the look-at card", d.get(mc -> Screens.current(mc) instanceof PackScreen p && DEWIER.equals(p.card().slug)),
                    "opens the looked-at player's pack (" + d.get(mc -> className(Screens.current(mc))) + ")");
        } catch (AssertionError e) {
            fail("In game / look-at card", "did not show: " + e.getMessage());
        }
        d.screen(() -> null);
        d.run(mc -> {
            mc.player.setYRot(180f);
            mc.player.setYHeadRot(180f);
        });
        d.until(mc -> !gg.texturepacks.mod.social.LookAtCard.showing(), "the look-at card gone");
        d.key(InputConstants.KEY_B);
        d.ticks(5);
        keyChecks++;
        check("In game / Packs key (B)", d.get(mc -> Screens.current(mc) instanceof PacksScreen), "opens Packs");
        d.run(mc -> {
            mc.player.setYRot(0f);
            mc.player.setYHeadRot(0f);
        });
        keyOpens("Pause menu", () -> new PauseScreen(true));
        getByClick(bare);
        // Likes for the quick switcher: the installed packs.
        d.run(mc -> {
            PacksCore cc = PacksClient.coreOrNull();
            for (Library.Entry e : cc.library().entries()) {
                if (e.slug != null && !cc.likes().contains(e.slug)) cc.likes().toggle(e.slug);
            }
        });
        getByClick(bare);
        walk("Quick switcher", () -> {
            d.screen(() -> new QuickSwitcher(null));
            d.ticks(5);
        }, back("gui.cancel", "none"));
        // The quick switcher key (unbound by default): bound to N here, pressed in game.
        d.run(mc -> {
            ClientHooks.switcherKey().setKey(ClientHooks.keyboard().getOrCreate(InputConstants.KEY_N));
            KeyMapping.resetMapping();
        });
        d.screen(() -> null);
        d.ticks(3);
        d.key(InputConstants.KEY_N);
        d.ticks(5);
        keyChecks++;
        check("In game / quick switcher key", d.get(mc -> Screens.current(mc) instanceof QuickSwitcher), "opens the quick switcher");
        d.run(mc -> {
            ClientHooks.switcherKey().setKey(InputConstants.UNKNOWN);
            KeyMapping.resetMapping();
            Screens.set(mc, null);
        });
        d.closeWorld();
    }

    // ------------------------------------------------------------------ one screen

    private interface Opener {
        void open();
    }

    private static Map<String, String> back(String... pairs) {
        Map<String, String> m = new HashMap<String, String>();
        for (int i = 0; i + 1 < pairs.length; i += 2) m.put(pairs[i], pairs[i + 1]);
        return m;
    }

    private void walk(String screen, Opener opener, Map<String, String> back) {
        walkScreen(screen, opener, back, null);
    }

    private void walkOnly(String screen, Opener opener, String only) {
        walkScreen(screen, opener, back(), only);
    }

    /**
     * One screen: right clicks (nothing may happen), then a real left click on each control from
     * a fresh screen (its own effect), then Tab from a fresh screen (reaches every control), then
     * Enter or Space on each focused control (its own effect again).
     */
    private void walkScreen(String screen, Opener opener, Map<String, String> back, String only) {
        if (!want(screen)) return;
        try {
            opener.open();
        } catch (RuntimeException | AssertionError e) {
            String state = d.get(mc -> className(Screens.current(mc)) + ", results " + DiscoverState.resultsMode()
                    + (Screens.current(mc) instanceof PacksScreen p ? ", settled " + p.isSettled() : ""));
            fail(screen, "could not open: " + e + " (" + state + ")");
            failShot(screen + "-open");
            d.screen(() -> null);
            return;
        }
        List<Spot> spots = d.get(ButtonWalk::spotsNow);
        List<Spot> chosen = new ArrayList<Spot>();
        for (Spot s : spots) {
            // Sign out is walked last (it changes every other screen); Reset with no filter on
            // rightly does nothing (walked with 16x on).
            boolean match = only == null ? !"packs.account.sign_out".equals(s.langKey) && !"packs.filters.reset".equals(s.langKey)
                    : (only.equals(s.langKey) || only.equals(s.label));
            if (match) chosen.add(s);
        }
        if (chosen.isEmpty()) {
            fail(screen, only == null ? "no controls found" : "no control " + only + " (found " + labels(spots) + ")");
            d.screen(() -> null);
            return;
        }
        // Click mutating Get/Apply/Remove last so it does not shrink RelatedList before later rows are clicked.
        chosen.sort((a, b) -> Boolean.compare(a.widget instanceof ProgressButton, b.widget instanceof ProgressButton));
        // Right clicks: on the opened screen, one after another (none may change anything).
        for (Spot s : chosen) rightClickNoOp(screen, s);
        // Left clicks.
        boolean first = true;
        for (Spot listed : chosen) {
            if (!first) opener.open();
            first = false;
            Spot spot = d.get(mc -> find(spotsNow(mc), listed.key));
            if (spot == null) {
                fail(screen + " / " + listed.label, "gone after reopening the screen");
                continue;
            }
            String expect = expectFor(spot, back);
            clickExpect(screen, spot, expect, back);
        }
        if (!full && only == null) {
            d.screen(() -> null);
            return;
        }
        // Keyboard: Tab reaches every control, Enter or Space does the same as a click.
        keyboard(screen, opener, chosen, back);
        d.screen(() -> null);
        d.ticks(2);
    }

    private void rightClickNoOp(String screen, Spot s) {
        String before = d.get(this::fingerprint);
        long seq = requestSeq();
        clearOpened();
        clickAt(s.x, s.y, RIGHT);
        d.ticks(3);
        String after = d.get(this::fingerprint);
        // The system clipboard sometimes reads back empty for a moment: read again before judging.
        for (int i = 0; i < 3 && !before.equals(after); i++) {
            d.ticks(2);
            after = d.get(this::fingerprint);
        }
        List<String> calls = actionCalls(seq);
        rightClicks++;
        boolean same = before.equals(after) && openedNow().isEmpty() && calls.isEmpty();
        if (same) {
            pass(screen + " / " + s.label + " right click", "nothing happens");
        } else {
            fail(screen + " / " + s.label + " right click", "changed something: " + diff(before, after) + " " + openedNow() + " " + calls);
            failShot(screen + "-" + s.label + "-right");
        }
    }

    /** A real left click and the check of its own effect. */
    private void clickExpect(String screen, Spot spot, String expect, Map<String, String> back) {
        String what = screen + " / " + spot.label;
        if (expect == null) {
            fail(what, "no expected effect is defined for this control (" + spot.kind + " " + spot.langKey + ")");
            return;
        }
        prepareClipboard();
        clearOpened();
        Snap b = d.get(mc -> snap(mc, spot));
        clickAt(spot.x, spot.y, LEFT);
        clicks++;
        verifyAfter(what, spot, expect, b, back, "click");
    }

    private void verifyAfter(String what, Spot spot, String expect, Snap b, Map<String, String> back, String how) {
        d.ticks(4);
        waitIdle();
        String error = null;
        for (int round = 0; round < 40; round++) {
            Snap a = d.get(mc -> snap(mc, spot));
            error = verify(expect, spot, b, a, back);
            if (error == null) {
                pass(what + " (" + how + ")", describe(expect, a));
                if (expect.startsWith("link:")) followConfirmLink(what, a);
                return;
            }
            d.ticks(3);
        }
        fail(what + " (" + how + ")", "expected " + expect + ": " + error);
        failShot(what.replace(" / ", "-") + "-" + how);
    }

    /** On vanilla's "open this link?" screen, Copy to Clipboard (real click) must copy that link. */
    private void followConfirmLink(String what, Snap a) {
        if (!"ConfirmLinkScreen".equals(a.screenClass)) return;
        Spot copy = spotByKeyOrNull("chat.copy");
        if (copy == null) return;
        prepareClipboard();
        clickAt(copy.x, copy.y, LEFT);
        clicks++;
        d.ticks(3);
        String clip = d.get(ButtonWalk::clipboard);
        check(what + " / then Copy to Clipboard", a.confirmUrl != null && a.confirmUrl.equals(clip), "copies " + a.confirmUrl);
    }

    private void keyboard(String screen, Opener opener, List<Spot> chosen, Map<String, String> back) {
        // The controls (one per widget; a panel of cards is one control with many spots).
        Map<String, Spot> owners = new LinkedHashMap<String, Spot>();
        for (Spot s : chosen) owners.putIfAbsent(s.ownerKey, s);
        // Tab from a fresh screen reaches each of them.
        opener.open();
        int presses = Math.max(30, owners.size() * 3 + 10);
        Set<String> reached = new LinkedHashSet<String>();
        String firstLeaf = null;
        for (int i = 0; i < presses; i++) {
            d.key(Keys.TAB);
            d.ticks(1);
            String leaf = d.get(ButtonWalk::focusedOwnerKey);
            if (leaf == null) continue;
            if (leaf.equals(firstLeaf) && i > owners.size() + 2) break;
            if (firstLeaf == null) firstLeaf = leaf;
            reached.add(leaf);
        }
        tabScreens++;
        for (Spot s : owners.values()) {
            if (reached.contains(s.ownerKey)) {
                pass(screen + " / " + s.ownerLabel + " (Tab)", "reached by Tab");
            } else if ("tab".equals(s.kind)) {
                // Like vanilla's tab screens: Tab reaches the tab bar (the selected tab), the arrow
                // keys then move between the tabs.
                String trail = tabByArrows(opener, s);
                if (trail == null) {
                    pass(screen + " / " + s.ownerLabel + " (Tab, then arrows)", "selected from the keyboard");
                    keyChecks++;
                } else {
                    fail(screen + " / " + s.ownerLabel + " (Tab, then arrows)", "never selected from the keyboard: " + trail);
                    failShot(screen + "-" + s.ownerLabel + "-arrows");
                }
            } else {
                fail(screen + " / " + s.ownerLabel + " (Tab)", "Tab never reaches it (reached: " + reached + ")");
            }
        }
        // Enter or Space on each focused control.
        int n = 0;
        for (Spot owner : owners.values()) {
            if (!reached.contains(owner.ownerKey)) continue;
            if (owner.widget instanceof EditBox) continue; // the focus itself is a text box's effect (Tab above)
            opener.open();
            boolean focused = false;
            for (int i = 0; i < presses && !focused; i++) {
                d.key(Keys.TAB);
                d.ticks(1);
                focused = owner.ownerKey.equals(d.get(ButtonWalk::focusedOwnerKey));
            }
            if (!focused) {
                fail(screen + " / " + owner.ownerLabel + " (keyboard)", "lost the focus on a fresh screen");
                continue;
            }
            // What Enter acts on: the widget itself, or the item inside it that has the focus.
            Spot target = d.get(mc -> focusedSpot(mc, owner.ownerKey));
            if (target == null) {
                fail(screen + " / " + owner.ownerLabel + " (keyboard)", "no focused item to activate");
                continue;
            }
            String expect = target.expect != null ? target.expect : expectFor(target, back);
            if (expect == null) {
                fail(screen + " / " + target.label + " (keyboard)", "no expected effect defined");
                continue;
            }
            int key = n++ % 2 == 0 ? Keys.ENTER : Keys.SPACE;
            String keyName = key == Keys.ENTER ? "Enter" : "Space";
            if (expect.startsWith("keyRight:")) {
                key = Keys.RIGHT;
                keyName = "Right";
                expect = expect.substring("keyRight:".length());
            } else if (expect.startsWith("keyDown:")) {
                key = Keys.DOWN;
                keyName = "Down";
                expect = expect.substring("keyDown:".length());
            }
            if (expect.startsWith("tab:") && d.get(mc -> focusedLeaf(mc) instanceof TabButton tb && tb.isSelected())) {
                // Vanilla's tab bar selects a tab as soon as Tab focuses it.
                pass(screen + " / " + target.label + " (Tab)", "the tab is selected by focusing it");
                keyChecks++;
                continue;
            }
            prepareClipboard();
            clearOpened();
            final Spot t = target;
            Snap b = d.get(mc -> snap(mc, t));
            d.key(key);
            keyChecks++;
            verifyAfter(screen + " / " + target.label, target, expect, b, back, keyName);
        }
    }

    /**
     * Tab until a tab button has focus, then Right until {@code tab} is the selected one (Left
     * back, as vanilla does not wrap). Null when it got there, else the focus trail.
     */
    private String tabByArrows(Opener opener, Spot tab) {
        opener.open();
        List<String> trail = new ArrayList<String>();
        for (int i = 0; i < 40; i++) {
            if (d.get(mc -> focusedLeaf(mc) instanceof TabButton)) break;
            d.key(Keys.TAB);
            d.ticks(1);
            trail.add(d.get(ButtonWalk::focusName));
        }
        if (!d.get(mc -> focusedLeaf(mc) instanceof TabButton)) {
            String bar = d.get(mc -> {
                for (GuiEventListener c : Screens.current(mc).children()) {
                    if (c instanceof net.minecraft.client.gui.components.tabs.TabNavigationBar t) {
                        return "bar focused " + t.isFocused() + " child " + (t.getFocused() == null ? "none" : ((AbstractWidget) t.getFocused()).getMessage().getString())
                                + " order " + t.getTabOrderGroup() + ", children " + t.children().size();
                    }
                }
                return "no tab bar";
            });
            return "Tab never focused a tab (" + bar + "): " + trail.subList(0, Math.min(8, trail.size()));
        }
        trail.clear();
        for (int key : new int[]{Keys.RIGHT, Keys.LEFT}) {
            for (int i = 0; i < 6; i++) {
                if (d.get(mc -> focusedLeaf(mc) instanceof TabButton tb && tb.isSelected() && tb.getMessage().getString().equals(tab.label))) return null;
                d.key(key);
                d.ticks(2);
                trail.add((key == Keys.RIGHT ? "R:" : "L:") + d.get(ButtonWalk::focusName));
            }
        }
        return "arrows: " + trail;
    }

    private static String focusName(Minecraft mc) {
        Object leaf = focusedLeaf(mc);
        if (leaf instanceof AbstractWidget w) return w.getClass().getSimpleName() + " '" + w.getMessage().getString() + "'";
        return leaf == null ? "none" : leaf.getClass().getSimpleName();
    }

    // ------------------------------------------------------------------ spots

    /** One clickable spot on screen. {@code ownerKey} names the widget it belongs to (Tab focuses widgets). */
    static final class Spot {
        final String key;
        final String label;
        final String langKey;
        final String kind;
        final String expect;
        final double x;
        final double y;
        final Object widget;
        String ownerKey;
        String ownerLabel;

        Spot(String key, String label, String langKey, String kind, String expect, double x, double y, Object widget) {
            this.key = key;
            this.label = label;
            this.langKey = langKey;
            this.kind = kind;
            this.expect = expect;
            this.x = x;
            this.y = y;
            this.widget = widget;
            this.ownerKey = key;
            this.ownerLabel = label;
        }
    }

    static List<Spot> spotsNow(Minecraft mc) {
        Screen screen = Screens.current(mc);
        List<Spot> out = new ArrayList<Spot>();
        if (screen == null) return out;
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();
        collect(screen.children(), out, new HashMap<String, Integer>(), new HashMap<String, Integer>(), w, 0, h);
        return out;
    }

    private static void collect(List<? extends GuiEventListener> children, List<Spot> out, Map<String, Integer> seen,
                                Map<String, Integer> owners, int sw, int top, int bottom) {
        for (GuiEventListener c : children) {
            if (c instanceof PacksWidget p) {
                if (!Widgets.isShown(p)) continue;
                List<PacksWidget.TestTarget> targets = p.clickTargetsForTest();
                if (targets.isEmpty()) continue;
                // Keys without the label where the label follows state (Get, Remove; Like, Remove like).
                String owner = ownerKey(owners, p.getClass().getSimpleName());
                String key = targets.size() == 1 ? langKey(p.getMessage()) : null;
                String kind = p instanceof SleekToggle ? "toggle" : "packs";
                for (PacksWidget.TestTarget t : targets) {
                    String base = p.getClass().getSimpleName() + (targets.size() == 1 && t.expect() == null ? "" : ":" + t.label());
                    Spot s = add(out, seen, base, t.label(), key, kind, t.expect(),
                            t.x() + t.w() / 2.0, t.y() + Math.min(t.h(), 30) / 2.0, sw, top, bottom, p);
                    if (s != null) {
                        s.ownerKey = owner;
                        s.ownerLabel = targets.size() == 1 ? t.label() : p.getMessage().getString();
                    }
                }
                continue;
            }
            if (c instanceof AbstractWidget wd && clickable(wd)) {
                if (Widgets.isShown(wd) && wd.active && !(wd instanceof TabButton tb && tb.isSelected()) && !(wd instanceof EditBox e && e.isFocused())) {
                    String label = wd.getMessage().getString();
                    String key = langKey(wd.getMessage());
                    String kind = wd instanceof TabButton ? "tab" : wd instanceof EditBox ? "edit" : wd instanceof Checkbox ? "checkbox"
                            : wd instanceof CycleButton<?> ? "cycle" : wd instanceof AbstractSliderButton ? "slider" : "button";
                    Spot s = add(out, seen, wd.getClass().getSimpleName() + ":" + (key != null ? key : label), label.isEmpty() ? wd.getClass().getSimpleName() : label,
                            key, kind, null, wd.getX() + wd.getWidth() / 2.0, wd.getY() + wd.getHeight() / 2.0, sw, top, bottom, wd);
                    if (s != null) s.ownerKey = ownerKey(owners, "w:" + s.key);
                }
            }
            if (c instanceof AbstractSelectionList<?> list) {
                collect(list.children(), out, seen, owners, sw, Math.max(top, list.getY()), Math.min(bottom, list.getY() + list.getHeight()));
            } else if (c instanceof ContainerEventHandler ce) {
                collect(ce.children(), out, seen, owners, sw, top, bottom);
            }
        }
    }

    private static String ownerKey(Map<String, Integer> owners, String base) {
        int n = owners.merge(base, 1, Integer::sum);
        return base + "#" + n;
    }

    private static boolean clickable(AbstractWidget w) {
        return w instanceof AbstractButton || w instanceof EditBox || w instanceof AbstractSliderButton || w instanceof TabButton;
    }

    private static Spot add(List<Spot> out, Map<String, Integer> seen, String base, String label, String langKey, String kind, String expect,
                            double x, double y, int sw, int top, int bottom, Object widget) {
        if (x < 0 || y < top || x >= sw || y >= bottom) return null;
        int n = seen.merge(base, 1, Integer::sum);
        Spot s = new Spot(base + "#" + n, label, langKey, kind, expect, x, y, widget);
        out.add(s);
        return s;
    }

    private static String langKey(Component c) {
        return c.getContents() instanceof TranslatableContents tc ? tc.getKey() : null;
    }

    private static Spot find(List<Spot> spots, String key) {
        for (Spot s : spots) if (s.key.equals(key)) return s;
        return null;
    }

    /** The owner key of the widget holding keyboard focus (same numbering as {@link #spotsNow}). */
    private static String focusedOwnerKey(Minecraft mc) {
        Object leaf = focusedLeaf(mc);
        if (leaf == null) return null;
        for (Spot s : spotsNow(mc)) if (s.widget == leaf) return s.ownerKey;
        // A focused widget that has no spot right now (a selected tab, a focused text box): the
        // key it has while it is a spot (unique widgets, so the first of their kind).
        if (leaf instanceof AbstractWidget w) {
            String key = langKey(w.getMessage());
            return "w:" + w.getClass().getSimpleName() + ":" + (key != null ? key : w.getMessage().getString()) + "#1#1";
        }
        return null;
    }

    private static Object focusedLeaf(Minecraft mc) {
        Screen screen = Screens.current(mc);
        if (screen == null) return null;
        GuiEventListener f = screen.getFocused();
        while (f instanceof ContainerEventHandler ce && !(f instanceof PacksWidget) && ce.getFocused() != null) f = ce.getFocused();
        return f;
    }

    /** The spot Enter acts on while the widget {@code ownerKey} has focus. */
    private static Spot focusedSpot(Minecraft mc, String ownerKey) {
        List<Spot> spots = spotsNow(mc);
        Spot first = null;
        for (Spot s : spots) {
            if (!s.ownerKey.equals(ownerKey)) continue;
            if (first == null) first = s;
            if (s.widget instanceof PacksWidget p) {
                PacksWidget.TestTarget t = p.focusedTargetForTest();
                if (t == null) return first.expect == null ? first : null;
                Spot f = new Spot(s.key, t.label(), null, "packs", t.expect(), t.x() + t.w() / 2.0, t.y() + Math.min(t.h(), 30) / 2.0, p);
                f.ownerKey = ownerKey;
                f.ownerLabel = s.ownerLabel;
                return f;
            }
        }
        // A spot-less focused widget (a TabButton already selected) has nothing to activate.
        return first;
    }

    private Spot spotByKey(String key) {
        Spot s = spotByKeyOrNull(key);
        if (s == null) throw new AssertionError("no control " + key + " on " + d.get(mc -> className(Screens.current(mc))));
        return s;
    }

    private Spot spotByKeyOrNull(String key) {
        return d.get(mc -> {
            for (Spot s : spotsNow(mc)) if (key.equals(s.langKey)) return s;
            return null;
        });
    }

    private Spot spotByLabel(String label) {
        return d.get(mc -> {
            for (Spot s : spotsNow(mc)) if (label.equals(s.label)) return s;
            throw new AssertionError("no control '" + label + "' on " + className(Screens.current(mc)) + ": " + labels(spotsNow(mc)));
        });
    }

    private static String labels(List<Spot> spots) {
        List<String> out = new ArrayList<String>();
        for (Spot s : spots) out.add(s.label);
        return out.toString();
    }

    // ------------------------------------------------------------------ expectations

    private static final Map<String, String> SETTING_FIELDS = new HashMap<String, String>();
    private static final Map<String, String> BUTTONS = new HashMap<String, String>();

    static {
        SETTING_FIELDS.put("packs.settings.show_icons", "showIconsOnOthers");
        SETTING_FIELDS.put("packs.settings.look_card", "lookAtCard");
        SETTING_FIELDS.put("packs.settings.show_my_icon", "showMyIcon");
        SETTING_FIELDS.put("packs.settings.share_pack", "sharePack");
        SETTING_FIELDS.put("packs.settings.reduce_motion", "reduceMotion");
        SETTING_FIELDS.put("packs.settings.streamer_mode", "streamerMode");
        SETTING_FIELDS.put("packs.settings.profiles", "autoSwitchProfiles");
        SETTING_FIELDS.put("packs.settings.seamless", "seamlessApply");
        SETTING_FIELDS.put("packs.settings.old_versions", "keepOldVersions");
        SETTING_FIELDS.put("packs.settings.key_hint", "keybindHint");
        SETTING_FIELDS.put("packs.settings.cache_size", "cacheSizeMb");
        BUTTONS.put("packs.discover.filters", "screen:FiltersScreen");
        BUTTONS.put("packs.library.undo", "undo");
        BUTTONS.put("packs.library.folder_button", "opened:folder");
        BUTTONS.put("packs.footer.resource_packs", "screen:PackSelectionScreen");
        BUTTONS.put("packs.library.order", "screen:PackSelectionScreen");
        BUTTONS.put("packs.library.profile", "profile");
        BUTTONS.put("packs.account.sign_in", "signin");
        BUTTONS.put("packs.settings.title", "screen:PacksSettingsScreen");
        BUTTONS.put("packs.account.sign_out", "signout");
        BUTTONS.put("packs.settings.clear_cache", "label");
        BUTTONS.put("packs.settings.switcher", "screen:KeyBindsScreen");
        BUTTONS.put("packs.settings.keys", "screen:KeyBindsScreen");
        BUTTONS.put("packs.settings.diagnostics", "clipboard:Packs");
        BUTTONS.put("packs.settings.safe_mode.leave", "safemode-off");
        BUTTONS.put("packs.settings.open", "screen:PacksScreen");
        BUTTONS.put("packs.pack.recolor", "screen:RecolorScreen");
        BUTTONS.put("packs.snackbar.undo", "undo");
        BUTTONS.put("packs.get.remove", "removed");
        BUTTONS.put("packs.action.retry", "request:/install");
        BUTTONS.put("packs.link.open_browser", "opened:link https://texturepacks.gg/link/" + LINK_CODE);
        BUTTONS.put("packs.link.copy", "clipboard:" + LINK_CODE);
        BUTTONS.put("packs.link.show", "reveal");
        BUTTONS.put("packs.link.try_again", "request:auth/");
        BUTTONS.put("packs.filters.reset", "filters-cleared");
        BUTTONS.put("packs.title.button", "screen:PacksScreen");
        BUTTONS.put("packs.browse", "screen:PacksScreen");
    }

    /** What a control must do, from its kind, its label's translation key and the screen it is on. */
    private String expectFor(Spot s, Map<String, String> back) {
        if (s.expect != null) return s.expect;
        Object w = s.widget;
        if (w instanceof HeartButton) return "like";
        if (w instanceof ProgressButton pb) {
            if (d.get(mc -> Screens.current(mc) instanceof RecolorScreen)) return "recolor-get";
            // The pack page's main button follows the pack: Get and Update ask the server,
            // Apply and Remove switch the packs that are on.
            String k = langKey(pb.getMessage());
            if ("packs.get.apply".equals(k)) return "switch";
            if ("packs.get.remove".equals(k)) return "removed";
            return "get";
        }
        if ("tab".equals(s.kind)) return "tab:" + s.label;
        if ("edit".equals(s.kind)) return "focus";
        if ("checkbox".equals(s.kind)) return "checkbox";
        String key = s.langKey;
        if ("toggle".equals(s.kind)) {
            if (key != null && SETTING_FIELDS.containsKey(key)) return "setting:" + SETTING_FIELDS.get(key);
            return "toggle";
        }
        if ("\u2715".equals(s.label) || "\u2039 Back".equals(s.label)) return "leave:";
        if (key != null && back.containsKey(key)) return "leave:" + back.get(key);
        if ("gui.done".equals(key) || "gui.back".equals(key) || "gui.cancel".equals(key)) return "leave:";
        if (key != null && key.startsWith("packs.sort.")) return "sort";
        if ("packs.tab.discover".equals(key) || "packs.tab.account".equals(key)) return "tab:" + s.label;
        if ("cycle".equals(s.kind)) {
            if (key != null && SETTING_FIELDS.containsKey(key)) return "setting:" + SETTING_FIELDS.get(key);
            if ("packs.discover.sort".equals(key)) return "sort";
            if ("packs.filters.enthusiasts".equals(key)) return "filter-enthusiasts";
            return "label";
        }
        if (key != null) {
            String slug = d.get(mc -> Screens.current(mc) instanceof PackScreen p ? p.card().slug : null);
            if ("packs.pack.site".equals(key) || "packs.pack.site.short".equals(key) || "packs.get.pick_unlock".equals(key) || "packs.action.open_browser".equals(key)) {
                return "link:/packs/" + slug;
            }
            if ("packs.enthusiasts.get".equals(key)) return "link:" + Links.enthusiasts();
            if ("packs.sends.privacy".equals(key)) return "link:" + Links.privacy();
            for (Map.Entry<String, String> e : BUTTONS.entrySet()) {
                if (key.equals(e.getKey()) || key.startsWith(e.getKey() + ".")) return e.getValue();
            }
        }
        if (d.get(mc -> Screens.current(mc) instanceof QuickSwitcher)) return "switch";
        return null;
    }

    /** Null when {@code expect} holds after the click, else what is wrong. */
    private String verify(String expect, Spot spot, Snap b, Snap a, Map<String, String> back) {
        String kind = expect.contains(":") ? expect.substring(0, expect.indexOf(':')) : expect;
        String arg = expect.contains(":") ? expect.substring(expect.indexOf(':') + 1) : "";
        switch (kind) {
            case "leave":
                if (a.screen == b.screen) return "still on " + b.screenClass;
                if (!arg.isEmpty() && !arg.equals(a.screenClass)) return "went to " + a.screenClass + ", not " + arg;
                return null;
            case "screen":
                return arg.equals(a.screenClass) && a.screen != b.screen ? null : "screen is " + a.screenClass;
            case "pack":
                return "PackScreen".equals(a.screenClass) && arg.equals(a.packSlug) && a.screen != b.screen ? null
                        : "screen is " + a.screenClass + " " + a.packSlug;
            case "results":
                return a.results && !b.results ? null : "results shown " + a.results;
            case "clear":
                return !a.discover.equals(b.discover) && a.filters == 0 && a.query.isEmpty() ? null : "discover state " + a.discover;
            case "request": {
                List<String> calls = requestsAfter(b.requestSeq);
                for (String c : calls) if (arg.isEmpty() || c.contains(arg)) return null;
                return "no call " + arg + " reached the server (" + calls + ")";
            }
            case "link":
                if ("ConfirmLinkScreen".equals(a.screenClass) && a.confirmUrl != null && a.confirmUrl.contains(arg)) return null;
                for (String o : openedNow()) if (o.startsWith("link ") && o.contains(arg)) return null;
                return "no link to " + arg + " (screen " + a.screenClass + " " + a.confirmUrl + ", opened " + openedNow() + ")";
            case "opened":
                for (String o : openedNow()) if (o.startsWith(arg)) return null;
                return "nothing opened like " + arg + " (" + openedNow() + ")";
            case "tab":
                return arg.equals(a.tab) ? null : "selected tab " + a.tab;
            case "focus":
                return a.focused == spot.widget ? null : "focus on " + a.focusedName;
            case "checkbox":
            case "toggle":
            case "label":
            case "cycle": {
                String was = b.widgets.get(spot.widget);
                String now = a.widgets.get(spot.widget);
                if (now == null) return "the control is gone";
                return !now.equals(was) ? null : "unchanged " + now;
            }
            case "setting": {
                String was = field(b.settings, arg);
                String now = field(a.settings, arg);
                return !now.equals(was) ? null : "setting " + arg + " still " + now;
            }
            case "sort":
                return !a.sort.equals(b.sort) ? null : "sort still " + a.sort;
            case "filter-chip":
                return !a.discover.equals(b.discover) ? null : "discover state " + a.discover;
            case "filter-enthusiasts":
                return arg.isEmpty()
                        ? (!a.enthusiasts.equals(b.enthusiasts) ? null : "filter still " + a.enthusiasts)
                        : (arg.equals(a.enthusiasts) ? null : "filter is " + a.enthusiasts + ", expected " + arg);
            case "filters-cleared":
                return a.filters == 0 && b.filters > 0 ? null : "filters " + b.filters + " -> " + a.filters;
            case "undo":
            case "removed":
            case "switch":
                return !a.selected.equals(b.selected) ? null : "packs on unchanged " + a.selected;
            case "apply":
                return a.selected.contains(arg) && !b.selected.contains(arg) ? null : "not applied: " + a.selected;
            case "remove":
                return !a.selected.contains(arg) && b.selected.contains(arg) ? null : "still on: " + a.selected;
            case "update":
            case "get": {
                String slug = arg.isEmpty() ? b.packSlug : arg;
                for (String c : requestsAfter(b.requestSeq)) if (c.startsWith("POST packs/" + slug + "/install")) return null;
                return "no install call for " + slug + " (" + requestsAfter(b.requestSeq) + ")";
            }
            case "recolor-get": {
                for (String c : requestsAfter(b.requestSeq)) if (c.startsWith("POST packs/" + b.recolorSlug + "/install")) return null;
                return "no recolor install call (" + requestsAfter(b.requestSeq) + ")";
            }
            case "like": {
                boolean was = b.likes.contains(b.packSlug);
                boolean now = a.likes.contains(b.packSlug);
                String call = (was ? "DELETE" : "PUT") + " me/likes/" + b.packSlug;
                boolean called = false;
                for (String c : requestsAfter(b.requestSeq)) if (c.startsWith(call)) called = true;
                return was != now && called ? null : "liked " + was + " -> " + now + ", call " + call + " " + called;
            }
            case "profile":
                return a.profile && !b.profile ? null : "no server profile saved";
            case "signin":
                return "SIGNED_IN".equals(a.auth) && !"SIGNED_IN".equals(b.auth) || "LinkScreen".equals(a.screenClass) ? null : "auth " + a.auth;
            case "signout":
                return "SIGNED_OUT".equals(a.auth) && !"SIGNED_OUT".equals(b.auth) ? null : "auth " + a.auth;
            case "clipboard":
                return a.clipboard != null && a.clipboard.contains(arg) && !a.clipboard.equals(b.clipboard) ? null : "clipboard " + a.clipboard;
            case "safemode-off":
                return !a.safeMode && b.safeMode ? null : "safe mode still " + a.safeMode;
            case "reveal":
                return a.copyVisible && !b.copyVisible ? null : "the code is still hidden";
            case "gallery":
                return String.valueOf(a.gallery).equals(arg) ? null : "showing " + a.gallery;
            case "expand":
                return Boolean.TRUE.equals(a.expanded) ? null : "description expanded " + a.expanded;
            case "collapse":
                return Boolean.FALSE.equals(a.expanded) ? null : "description expanded " + a.expanded;
            case "scroll": {
                String was = scrollOf(b.widgets.get(spot.widget));
                String now = scrollOf(a.widgets.get(spot.widget));
                return now != null && !now.equals(was) ? null : "scroll " + was + " -> " + now;
            }
            case "swatch":
                return arg.equals(a.recolorColor) ? null : "colour " + a.recolorColor;
            case "action":
                return a.screen != b.screen || !requestsAfter(b.requestSeq).isEmpty() || !openedNow().isEmpty() ? null : "nothing happened";
            default:
                return "unknown expectation " + expect;
        }
    }

    private static String describe(String expect, Snap a) {
        if (expect.startsWith("leave") || expect.startsWith("screen") || expect.startsWith("pack:")) {
            return "-> " + a.screenClass + (a.packSlug != null && expect.startsWith("pack:") ? " " + a.packSlug : "");
        }
        if (expect.startsWith("link:")) return "-> " + (a.confirmUrl != null ? "confirm " + a.confirmUrl : "opened");
        return expect;
    }

    private static String scrollOf(String state) {
        if (state == null) return null;
        int i = state.indexOf("scroll ");
        if (i < 0) return null;
        int end = i + 7;
        while (end < state.length() && (Character.isDigit(state.charAt(end)) || state.charAt(end) == '-')) end++;
        return state.substring(i + 7, end);
    }

    private static String field(JsonObject o, String name) {
        return o != null && o.has(name) ? o.get(name).toString() : "null";
    }

    // ------------------------------------------------------------------ state

    /** What a control can change. */
    static final class Snap {
        Object screen;
        String screenClass;
        String tab;
        boolean results;
        String discover;
        String query;
        String sort;
        String enthusiasts;
        int filters;
        Object focused;
        String focusedName;
        final Map<Object, String> widgets = new IdentityHashMap<Object, String>();
        Set<String> selected;
        String auth;
        List<String> likes;
        JsonObject settings;
        String clipboard;
        long requestSeq;
        boolean profile;
        String packSlug;
        String recolorSlug;
        String recolorColor;
        String confirmUrl;
        int gallery = -1;
        Boolean expanded;
        boolean safeMode;
        boolean copyVisible;
    }

    private Snap snap(Minecraft mc, Spot spot) {
        Snap s = new Snap();
        Screen screen = Screens.current(mc);
        s.screen = screen;
        s.screenClass = className(screen);
        s.results = DiscoverState.resultsMode();
        s.query = DiscoverState.query == null ? "" : DiscoverState.query;
        s.sort = String.valueOf(DiscoverState.sort);
        s.enthusiasts = String.valueOf(DiscoverState.enthusiasts);
        s.filters = DiscoverState.activeFilters();
        s.discover = s.results + "|" + s.query + "|" + s.sort + "|" + DiscoverState.resolutions + "|" + DiscoverState.tags + "|" + DiscoverState.myVersion + "|" + s.enthusiasts;
        Object leaf = focusedLeaf(mc);
        s.focused = leaf;
        s.focusedName = leaf == null ? "none" : leaf.getClass().getSimpleName();
        if (screen != null) widgetStates(screen.children(), s);
        PacksCore core = PacksClient.coreOrNull();
        s.selected = new LinkedHashSet<String>(PackApplier.get().selectedFiles());
        s.auth = String.valueOf(core.auth().state().phase);
        s.likes = new ArrayList<String>(core.likes().list());
        s.settings = new Gson().toJsonTree(core.settings()).getAsJsonObject();
        s.clipboard = clipboard(mc);
        s.requestSeq = requestSeq();
        s.profile = mc.level != null && ServerProfiles.hasProfile(mc);
        s.safeMode = SafeMode.on();
        if (screen instanceof PackScreen p) {
            s.packSlug = p.card().slug;
            s.gallery = p.galleryForTest().index();
        }
        if (screen instanceof RecolorScreen r) {
            s.recolorSlug = r.cardForTest().slug;
            s.recolorColor = r.color();
        }
        if (screen instanceof ConfirmLinkScreen) s.confirmUrl = confirmUrl(screen);
        if (screen != null) {
            for (GuiEventListener c : screen.children()) {
                if (c instanceof ScrollText t) s.expanded = t.expanded();
                if (c instanceof AbstractWidget w && Widgets.isShown(w) && "packs.link.copy".equals(langKey(w.getMessage()))) s.copyVisible = true;
            }
        }
        if (screen instanceof PacksScreen ps) {
            s.tab = ps.selectedTab() == 0 ? Component.translatable("packs.tab.discover").getString()
                    : Component.translatable("packs.tab.account").getString();
            for (GuiEventListener c : screen.children()) collectTab(c, s);
        }
        return s;
    }

    private static void collectTab(GuiEventListener c, Snap s) {
        if (c instanceof TabButton tb && tb.isSelected()) s.tab = tb.getMessage().getString();
        if (c instanceof ContainerEventHandler ce && !(c instanceof PacksWidget)) for (GuiEventListener k : ce.children()) collectTab(k, s);
    }

    private static void widgetStates(List<? extends GuiEventListener> children, Snap s) {
        for (GuiEventListener c : children) {
            if (c instanceof AbstractWidget w) {
                StringBuilder b = new StringBuilder();
                b.append(w.getMessage().getString()).append('|').append(w.active).append(Widgets.isShown(w));
                if (w instanceof EditBox e) b.append(" focused ").append(e.isFocused()).append(" value ").append(e.getValue());
                if (w instanceof Checkbox cb) b.append(" selected ").append(cb.selected());
                if (w instanceof SleekToggle st) b.append(" value ").append(st.value());
                if (w instanceof TabButton tb) b.append(" selected ").append(tb.isSelected());
                if (w instanceof PacksWidget p) b.append(" state ").append(p.stateForTest());
                s.widgets.put(w, b.toString());
            }
            if (c instanceof ContainerEventHandler ce && !(c instanceof PacksWidget)) widgetStates(ce.children(), s);
        }
    }

    /** Everything a right click could change, as text. */
    private String fingerprint(Minecraft mc) {
        Snap s = snap(mc, null);
        StringBuilder b = new StringBuilder();
        b.append(s.screenClass).append('@').append(System.identityHashCode(s.screen)).append('\n');
        List<String> states = new ArrayList<String>(s.widgets.values());
        java.util.Collections.sort(states);
        for (String w : states) b.append(w).append('\n');
        // Focus is left out: a press on a container may move the keyboard focus to it (vanilla does
        // so too), which runs nothing.
        b.append("packs ").append(s.selected).append('\n');
        b.append("auth ").append(s.auth).append(" likes ").append(s.likes).append('\n');
        b.append("settings ").append(s.settings).append('\n');
        b.append("discover ").append(s.discover).append('\n');
        // The clipboard is the real system one (a person at the PC may copy something meanwhile):
        // only what Packs itself copies counts (the link code, a texturepacks.gg link, diagnostics).
        String clip = s.clipboard == null ? "" : s.clipboard;
        boolean ours = clip.equals(LINK_CODE) || clip.startsWith("https://texturepacks.gg") || clip.startsWith("Packs");
        b.append("clipboard ").append(ours ? clip : "(other)").append('\n');
        b.append("profile ").append(s.profile).append(" gallery ").append(s.gallery).append(" colour ").append(s.recolorColor).append('\n');
        return b.toString();
    }

    private static String diff(String before, String after) {
        List<String> was = new ArrayList<String>(Arrays.asList(before.split("\n")));
        for (String line : after.split("\n")) {
            if (!was.remove(line)) return "now: " + (line.length() > 160 ? line.substring(0, 160) : line);
        }
        return was.isEmpty() ? "?" : "lost: " + was.get(0);
    }

    private static String confirmUrl(Screen screen) {
        for (Class<?> c = screen.getClass(); c != null; c = c.getSuperclass()) {
            try {
                java.lang.reflect.Field f = c.getDeclaredField("url");
                f.setAccessible(true);
                Object v = f.get(screen);
                return v == null ? null : v.toString();
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return null;
    }

    private static String clipboard(Minecraft mc) {
        try {
            return mc.keyboardHandler.getClipboard();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void prepareClipboard() {
        d.run(mc -> mc.keyboardHandler.setClipboard("packs-walk"));
    }

    private static String className(Object o) {
        return o == null ? "none" : o.getClass().getSimpleName();
    }

    private FixtureHttp fixtures() {
        PacksCore core = PacksClient.coreOrNull();
        return core != null && core.http().transport() instanceof FixtureHttp f ? f : null;
    }

    private long requestSeq() {
        FixtureHttp f = fixtures();
        return f == null ? 0 : f.requestSeq();
    }

    private List<String> requestsAfter(long seq) {
        FixtureHttp f = fixtures();
        return f == null ? new ArrayList<String>() : f.requestsAfter(seq);
    }

    /** Calls a right click must never make: installs, likes, sign-in. */
    private List<String> actionCalls(long seq) {
        List<String> out = new ArrayList<String>();
        for (String c : requestsAfter(seq)) {
            if (c.contains("/install") || c.contains("me/likes/") || c.startsWith("POST auth/")) out.add(c);
        }
        return out;
    }

    private void clearOpened() {
        synchronized (opened) {
            opened.clear();
        }
    }

    private List<String> openedNow() {
        synchronized (opened) {
            return new ArrayList<String>(opened);
        }
    }

    // ------------------------------------------------------------------ input

    private void clickAt(double guiX, double guiY, int button) {
        double scale = d.get(mc -> mc.getWindow().getGuiScale());
        d.cursor(guiX * scale, guiY * scale);
        d.ticks(2);
        d.mouse(button);
    }

    private void clickSpot(Spot s) {
        clickAt(s.x, s.y, LEFT);
        d.ticks(4);
    }

    // ------------------------------------------------------------------ setup helpers

    /** The Downloads row: a card opens its page, See all lists every download. */
    private void downloadsWalks() {
        if (!want("Downloads")) return;
        walkOnly("Downloads row, card", this::openDownloads, "card " + dewier.title);
        walkOnly("Downloads row, see all", this::openDownloads, "See all");
        walkOnly("Downloads results", () -> {
            openDownloads();
            int[] seeAll = d.get(mc -> ((PacksScreen) Screens.current(mc)).discover().panel().firstItemForTest(false));
            clickAt(seeAll[0] + seeAll[2] / 2.0, seeAll[1] + Math.min(seeAll[3], 30) / 2.0, LEFT);
            d.until(mc -> DiscoverState.showsDownloads() && ((PacksScreen) Screens.current(mc)).isSettled(), "the downloads");
            d.ticks(8);
            waitImages();
            d.shot("downloads-all");
        }, "card " + bare.title);
        // The later walks start without installs again.
        cleanState();
        switchAccount("member");
    }

    /** Discover home with four downloads, the newest one applied. */
    private void openDownloads() {
        if (d.get(mc -> PacksClient.coreOrNull().library().entries().isEmpty())) {
            d.run(mc -> seedDownloads(PacksClient.coreOrNull()));
            d.until(mc -> !PackApplier.get().busy() && !Screens.hasOverlay(mc), "the seeded download applied");
        }
        openDiscover();
        d.shot("downloads-row");
    }

    private void seedDownloads(PacksCore core) {
        File zip = new File(System.getProperty("packs.api").substring("fixtures:".length()), "files/bare-bones.zip");
        ModCard[] oldestFirst = {longText, recolorPack, bare, dewier};
        String newest = null;
        try {
            for (int i = 0; i < oldestFirst.length; i++) {
                Library.Entry e = new Library.Entry();
                e.slug = oldestFirst[i].slug;
                e.title = oldestFirst[i].title;
                e.file = newest = "Walk " + e.slug + ".zip";
                e.installedAt = i + 1;
                java.nio.file.Files.copy(zip.toPath(), new File(core.game().resourcePacksDir(), e.file).toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                core.library().add(e);
            }
        } catch (java.io.IOException ex) {
            throw new AssertionError(ex);
        }
        PackApplier.get().apply(newest, dewier.title, null, false, System.nanoTime(), null);
    }

    private void openDiscover() {
        openPacks(0);
    }

    private void openPacks(int tab) {
        // Recently viewed would grow a row at the top after each card click and move the others.
        // The home list keeps its scroll between visits (a feature): start at the top each time.
        d.run(mc -> {
            DiscoverState.reset();
            DiscoverState.homeScroll = 0;
            PacksClient.coreOrNull().recents().clear();
        });
        d.screen(() -> new PacksScreen(new TitleScreen()));
        d.until(mc -> Screens.current(mc) instanceof PacksScreen, "Packs open");
        d.run(mc -> ((PacksScreen) Screens.current(mc)).selectTab(tab));
        d.until(mc -> Screens.current(mc) instanceof PacksScreen s && s.isSettled(), "Discover settled");
        d.ticks(8);
        waitImages();
    }

    private void openFilters() {
        openDiscover();
        d.run(mc -> ((PacksScreen) Screens.current(mc)).openFilters());
        d.ticks(10);
    }

    private void openPack(ModCard card) {
        d.run(mc -> DiscoverState.reset());
        d.screen(() -> new PacksScreen(new TitleScreen()));
        d.until(mc -> Screens.current(mc) instanceof PacksScreen, "Packs open");
        d.run(mc -> ((PacksScreen) Screens.current(mc)).openPack(card));
        d.until(mc -> Screens.current(mc) instanceof PackScreen, "the pack page");
        d.ticks(6);
        waitImages();
    }

    private void waitImages() {
        for (int round = 0; round < 2; round++) {
            d.ticks(3);
            d.until(mc -> {
                PacksCore core = PacksClient.coreOrNull();
                return core != null && core.images().pendingJobs() == 0 && Textures.get().queuedUploads() == 0;
            }, "images loaded");
        }
        d.ticks(4);
    }

    private void waitIdle() {
        d.ticks(2);
        d.until(mc -> !PackApplier.get().busy() && !Screens.hasOverlay(mc) && !GetFlow.anyRunning(), "Packs idle");
        d.ticks(2);
    }

    private ModCard card(PacksCore core, String slug) {
        try {
            return core.api().pack(slug, fmt).card;
        } catch (Exception e) {
            throw new AssertionError("fixture pack missing: " + slug, e);
        }
    }

    private void switchAccount(String account) {
        d.run(mc -> PacksClient.coreOrNull().auth().signOut());
        d.ticks(3);
        System.setProperty(FixtureSession.ACCOUNT_PROPERTY, account);
        d.run(mc -> PacksClient.coreOrNull().auth().signIn());
        d.until(mc -> PacksClient.coreOrNull().auth().state().phase == AuthService.Phase.SIGNED_IN
                && PacksClient.coreOrNull().auth().state().me != null, "signed in as " + account);
    }

    private void signOut() {
        d.run(mc -> PacksClient.coreOrNull().auth().signOut());
        d.ticks(3);
    }

    private void removeInstall(String slug) {
        d.run(mc -> {
            PacksCore core = PacksClient.coreOrNull();
            for (Library.Entry e : core.library().allOf(slug)) {
                if (PackApplier.get().isSelected(e.file)) PackApplier.get().remove(e.file, e.title, null);
            }
        });
        waitIdle();
        d.run(mc -> {
            PacksCore core = PacksClient.coreOrNull();
            for (Library.Entry e : core.library().allOf(slug)) {
                try {
                    core.library().deleteManaged(core.game().resourcePacksDir(), e.file);
                } catch (java.io.IOException ex) {
                    throw new AssertionError(ex);
                }
            }
            GetFlow f = GetFlow.peek(slug);
            if (f != null) f.reset();
        });
        d.ticks(3);
    }

    /** No installs, nothing selected from an earlier run (the run folder only); signed out. */
    private void cleanState() {
        d.run(mc -> {
            PacksCore core = PacksClient.coreOrNull();
            core.auth().signOut();
            List<String> kept = new ArrayList<String>();
            for (String id : PackApplier.get().stack()) if (PackStack.fileName(id) == null) kept.add(id);
            mc.getResourcePackRepository().setSelected(kept);
            mc.options.resourcePacks.clear();
            mc.options.save();
            for (Library.Entry e : core.library().entries()) {
                try {
                    core.library().deleteManaged(core.game().resourcePacksDir(), e.file);
                } catch (java.io.IOException ex) {
                    throw new AssertionError(ex);
                }
            }
            core.editSettings(s -> {
                s.showIconsOnOthers = true;
                s.showMyIcon = true;
                s.sharePack = true;
                s.lookAtCard = true;
                s.streamerMode = false;
                s.autoSwitchProfiles = true;
                s.seamlessApply = true;
            });
            core.profiles().remove("singleplayer");
            SafeMode.setForTest(false);
        });
        d.ticks(5);
    }

    static void setGuiScale(Minecraft mc, int scale) {
        mc.options.guiScale().set(scale);
        //? if >=26.1 {
        mc.resizeGui();
        //?} else {
        /*mc.resizeDisplay();
        *///?}
    }

    // ------------------------------------------------------------------ results

    private void check(String what, boolean ok, String detail) {
        if (ok) pass(what, detail);
        else {
            fail(what, detail);
            failShot(what);
        }
    }

    private void pass(String what, String detail) {
        passes++;
        log("PASS " + what + ": " + detail);
    }

    private void fail(String what, String detail) {
        failures.add(what + ": " + detail);
        log("FAIL " + what + ": " + detail);
    }

    private void failShot(String what) {
        if (failShots >= 40) return;
        failShots++;
        String name = "fail-" + failShots + "-" + what.replaceAll("[^A-Za-z0-9.-]+", "_");
        try {
            d.shot(name.length() > 90 ? name.substring(0, 90) : name);
        } catch (RuntimeException e) {
            log("could not save " + name + ": " + e);
        }
    }

    private static void log(String line) {
        System.out.println(TAG + line);
    }

    /** The files of the walk's fixture folder this version can install (Get applies only those). */
    static boolean hasFixtureFile(File fixtures, String slug, int fmt) {
        File files = new File(fixtures, "files");
        return new File(files, slug + "-" + fmt + ".zip").isFile() || new File(files, slug + ".zip").isFile();
    }
}
