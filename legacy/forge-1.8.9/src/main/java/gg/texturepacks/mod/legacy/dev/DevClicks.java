package gg.texturepacks.mod.legacy.dev;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.apply.LegacyApplier;
import gg.texturepacks.mod.legacy.get.GetFlow;
import gg.texturepacks.mod.legacy.gui.FiltersScreen;
import gg.texturepacks.mod.legacy.gui.LinkScreen;
import gg.texturepacks.mod.legacy.gui.PackScreen;
import gg.texturepacks.mod.legacy.gui.PacksGui;
import gg.texturepacks.mod.legacy.gui.PacksScreen;
import gg.texturepacks.mod.legacy.gui.RecolorScreen;
import gg.texturepacks.mod.legacy.gui.SendsScreen;
import gg.texturepacks.mod.legacy.gui.SettingsScreen;
import gg.texturepacks.mod.legacy.gui.SideButton;
import gg.texturepacks.mod.legacy.gui.Ui;
import gg.texturepacks.mod.legacy.gui.discover.DiscoverPanel;
import gg.texturepacks.mod.legacy.gui.discover.DiscoverState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiConfirmOpenLink;
import net.minecraft.client.gui.GuiControls;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiScreenResourcePacks;
import net.minecraft.client.gui.GuiYesNo;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Dev-only: every button of every 1.8.9 Packs screen pressed with a real mouse click (the
 * screen's own {@code mouseClicked} then {@code mouseReleased} at the button's centre, the way
 * {@code GuiScreen.handleMouseInput} calls them), each followed by a check of what the press must
 * do. A button that is hidden, disabled, under the header or footer band, or off the window when
 * it should be pressable is a FAIL. List buttons below the fold are scrolled to with the wheel
 * first, as a player would. Links and folders are not opened in the smoke walk (Ui notes them).
 */
final class DevClicks {
    /** Where to click: {x, y}; an empty array means "scrolled, try again next tick"; null means not there. */
    interface Target {
        int[] at(Minecraft mc);
    }

    interface Effect {
        boolean ok(Minecraft mc, Object before);
    }

    interface Snap {
        Object take(Minecraft mc);
    }

    interface Flag {
        boolean get(Settings s);
    }

    private static final class Act {
        String name;
        Runnable setup;
        int settle;
        Target target;
        Snap snap;
        Effect effect;
        int timeout = 60;
    }

    private static final int[] RETRY = new int[0];
    private final List<Act> acts = new ArrayList<Act>();
    private int index;
    private int phase;
    private int wait;
    private int tries;
    private Object before;
    private String why;
    private int clicked;
    private int failed;

    boolean done() {
        return index >= acts.size();
    }

    int clicked() {
        return clicked;
    }

    int failed() {
        return failed;
    }

    // ------------------------------------------------------------------ running

    void tick(Minecraft mc) {
        if (done()) return;
        if (wait > 0) {
            wait--;
            return;
        }
        Act a = acts.get(index);
        try {
            if (phase == 0) {
                if (a.setup != null) a.setup.run();
                phase = 1;
                tries = 0;
                wait = a.setup != null ? Math.max(a.settle, 20) : a.settle;
                return;
            }
            if (phase == 1) {
                why = null;
                int[] at = a.target.at(mc);
                if (at == RETRY && ++tries < 60) {
                    wait = 2;
                    return;
                }
                if (at == null || at.length < 2) {
                    report(false, a.name + ": nothing to click (" + (why == null ? "not found" : why) + ")");
                    next();
                    return;
                }
                before = a.snap == null ? null : a.snap.take(mc);
                GuiScreen screen = mc.currentScreen;
                press(screen, at[0], at[1]);
                DevSmoke.line("click " + a.name + " at " + at[0] + "," + at[1] + " on " + (screen == null ? "no screen" : screen.getClass().getSimpleName()));
                phase = 2;
                tries = 0;
                wait = 2;
                return;
            }
            boolean ok = a.effect.ok(mc, before);
            if (!ok && ++tries < a.timeout) {
                wait = 1;
                return;
            }
            report(ok, a.name + (ok ? "" : " (now on " + (mc.currentScreen == null ? "no screen" : mc.currentScreen.getClass().getSimpleName()) + ")"));
            next();
        } catch (Throwable t) {
            report(false, a.name + " threw " + t);
            next();
        }
    }

    private void report(boolean ok, String what) {
        DevSmoke.check(ok, "click " + what);
        if (ok) clicked++;
        else failed++;
    }

    private void next() {
        index++;
        phase = 0;
        wait = 1;
    }

    /** A real press and release at x, y through the screen's own handlers. */
    static void press(GuiScreen screen, int x, int y) throws Exception {
        Method down = ReflectionHelper.findMethod(GuiScreen.class, screen, new String[]{"mouseClicked", "func_73864_a"}, int.class, int.class, int.class);
        Method up = ReflectionHelper.findMethod(GuiScreen.class, screen, new String[]{"mouseReleased", "func_146286_b"}, int.class, int.class, int.class);
        down.invoke(screen, x, y, 0);
        // The press may have opened another screen: the release goes where the mouse is now.
        GuiScreen now = Minecraft.getMinecraft().currentScreen;
        if (now != null) up.invoke(now, x, y, 0);
    }

    // ------------------------------------------------------------------ finding buttons

    @SuppressWarnings("unchecked")
    static List<GuiButton> buttonList(GuiScreen s) {
        return (List<GuiButton>) ReflectionHelper.getPrivateValue(GuiScreen.class, s, "buttonList", "field_146292_n");
    }

    @SuppressWarnings("unchecked")
    private static List<GuiButton> listButtons(GuiScreen s) {
        if (!(s instanceof PacksGui)) return new ArrayList<GuiButton>();
        try {
            Field f = PacksGui.class.getDeclaredField("listButtons");
            f.setAccessible(true);
            return (List<GuiButton>) f.get(s);
        } catch (Exception e) {
            return new ArrayList<GuiButton>();
        }
    }

    private static int listEdge(GuiScreen s, String name) {
        try {
            Method m = PacksGui.class.getDeclaredMethod(name);
            m.setAccessible(true);
            return (Integer) m.invoke(s);
        } catch (Exception e) {
            return name.equals("listTop") ? 0 : s.height;
        }
    }

    private static void wheel(GuiScreen s, int direction) {
        try {
            Method m = PacksGui.class.getDeclaredMethod("mouseWheel", int.class, int.class, int.class);
            m.setAccessible(true);
            m.invoke(s, direction, s.width / 2, s.height / 2);
        } catch (Exception e) {
            DevSmoke.line("wheel failed " + e);
        }
    }

    interface Pick {
        boolean is(GuiButton b);
    }

    /** The centre of the button {@code pick} names on the current screen, scrolled into the list first. */
    private Target button(final Class<?> screenType, final Pick pick) {
        return new Target() {
            @Override
            public int[] at(Minecraft mc) {
                GuiScreen s = mc.currentScreen;
                if (s == null || !screenType.isInstance(s)) {
                    why = "screen is " + (s == null ? "none" : s.getClass().getSimpleName());
                    return null;
                }
                GuiButton found = null;
                boolean inList = false;
                for (GuiButton b : buttonList(s)) {
                    if (pick.is(b)) found = b;
                }
                if (found == null) {
                    for (GuiButton b : listButtons(s)) {
                        if (pick.is(b) && (found == null || b.visible)) {
                            found = b;
                            inList = true;
                        }
                    }
                }
                if (found == null) {
                    why = "no such button";
                    return null;
                }
                if (!found.visible) {
                    why = "'" + found.displayString + "' hidden";
                    return null;
                }
                if (!found.enabled) {
                    why = "'" + found.displayString + "' disabled";
                    return null;
                }
                int cx = found.xPosition + found.width / 2;
                int cy = found.yPosition + found.height / 2;
                if (inList) {
                    int top = listEdge(s, "listTop");
                    int bottom = listEdge(s, "listBottom");
                    if (found.yPosition < top) {
                        wheel(s, 1);
                        why = "above the list";
                        return RETRY;
                    }
                    if (found.yPosition + found.height > bottom) {
                        wheel(s, -1);
                        why = "below the list";
                        return RETRY;
                    }
                }
                if (cx < 0 || cy < 0 || found.xPosition + found.width > s.width || found.yPosition + found.height > s.height) {
                    why = "'" + found.displayString + "' off the window at " + found.xPosition + "," + found.yPosition;
                    return null;
                }
                return new int[]{cx, cy};
            }
        };
    }

    private Target id(Class<?> screenType, final int id) {
        return button(screenType, new Pick() {
            @Override
            public boolean is(GuiButton b) {
                return b.id == id;
            }
        });
    }

    private Target label(Class<?> screenType, final String text) {
        return button(screenType, new Pick() {
            @Override
            public boolean is(GuiButton b) {
                return text.equals(b.displayString);
            }
        });
    }

    /** A box's centre (x, y, w, h) on a screen of that type, scrolled into a PackScreen's list. */
    private Target box(final Class<?> screenType, final BoxSource src) {
        return box(screenType, src, true);
    }

    /** {@code inList} false: a box in the header (no scrolling). */
    private Target box(final Class<?> screenType, final BoxSource src, final boolean inList) {
        return new Target() {
            @Override
            public int[] at(Minecraft mc) {
                GuiScreen s = mc.currentScreen;
                if (s == null || !screenType.isInstance(s)) {
                    why = "screen is " + (s == null ? "none" : s.getClass().getSimpleName());
                    return null;
                }
                int[] b = src.box(s);
                if (b == null) {
                    why = "no box";
                    return null;
                }
                if (inList && s instanceof PacksGui) {
                    int top = listEdge(s, "listTop");
                    int bottom = listEdge(s, "listBottom");
                    if (b[1] + b[3] / 2 < top + 2) {
                        wheel(s, 1);
                        return RETRY;
                    }
                    if (b[1] + b[3] / 2 > bottom - 2) {
                        wheel(s, -1);
                        return RETRY;
                    }
                }
                return new int[]{b[0] + b[2] / 2, b[1] + b[3] / 2};
            }
        };
    }

    interface BoxSource {
        int[] box(GuiScreen s);
    }

    private Act add(String name, Runnable setup, Target target, Effect effect) {
        Act a = new Act();
        a.name = name;
        a.setup = setup;
        a.target = target;
        a.effect = effect;
        a.settle = 2;
        acts.add(a);
        return a;
    }

    // ------------------------------------------------------------------ the walk

    private static PacksCore core() {
        return LegacyClient.coreOrNull();
    }

    private static Runnable show(final int tab) {
        return new Runnable() {
            @Override
            public void run() {
                Minecraft.getMinecraft().displayGuiScreen(new PacksScreen(new GuiMainMenu(), tab));
            }
        };
    }

    private static Runnable page(final String slug, final String title) {
        return new Runnable() {
            @Override
            public void run() {
                ModCard c = new ModCard();
                c.slug = slug;
                c.title = title;
                c.normalize();
                Minecraft.getMinecraft().displayGuiScreen(new PackScreen(new PacksScreen(new GuiMainMenu(), PacksScreen.TAB_DISCOVER), c));
            }
        };
    }

    private static boolean on(Minecraft mc, Class<?> type) {
        return type.isInstance(mc.currentScreen);
    }

    private static PacksScreen packs(Minecraft mc) {
        return mc.currentScreen instanceof PacksScreen ? (PacksScreen) mc.currentScreen : null;
    }

    private static PackScreen pack(Minecraft mc) {
        return mc.currentScreen instanceof PackScreen ? (PackScreen) mc.currentScreen : null;
    }

    private static DiscoverPanel discover(Minecraft mc) {
        PacksScreen p = packs(mc);
        return p != null && p.currentPanel() instanceof DiscoverPanel ? (DiscoverPanel) p.currentPanel() : null;
    }

    private static boolean tabIs(Minecraft mc, int tab) {
        PacksScreen p = packs(mc);
        return p != null && p.tab() == tab;
    }

    private static String label(Minecraft mc, int id) {
        if (mc.currentScreen == null) return null;
        for (GuiButton b : buttonList(mc.currentScreen)) {
            if (b.id == id) return b.displayString;
        }
        return null;
    }

    /** Builds the whole walk (the order keeps the account signed in for the world after it). */
    DevClicks build() {
        tabs();
        discoverButtons();
        filters();
        packPage();
        recolor();
        getButtons();
        account();
        settings();
        signIn();
        return this;
    }

    private void tabs() {
        final String[] names = {"Discover", "Account"};
        int[] order = {PacksScreen.TAB_ACCOUNT, PacksScreen.TAB_DISCOVER};
        for (int i = 0; i < order.length; i++) {
            final int tab = order[i];
            add("tab " + names[tab] + " shows that tab", i == 0 ? show(PacksScreen.TAB_DISCOVER) : null, id(PacksScreen.class, 9000 + tab), new Effect() {
                @Override
                public boolean ok(Minecraft mc, Object b) {
                    return tabIs(mc, tab);
                }
            });
        }
        add("Packs Done closes Packs", null, id(PacksScreen.class, 9010), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return mc.currentScreen instanceof GuiMainMenu;
            }
        });
    }

    private void discoverButtons() {
        Runnable home = new Runnable() {
            @Override
            public void run() {
                DiscoverState.reset();
                show(PacksScreen.TAB_DISCOVER).run();
            }
        };
        Act sort = add("Discover sort changes the order and lists all packs", home, id(PacksScreen.class, 100), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return !DiscoverState.sort.equals(b) && DiscoverState.browsing;
            }
        });
        sort.snap = new Snap() {
            @Override
            public Object take(Minecraft mc) {
                return DiscoverState.sort;
            }
        };
        sort.settle = 40;
        Act all = add("Discover See all opens that row's list", home, id(PacksScreen.class, 200), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return DiscoverState.resultsMode() && DiscoverState.fromSection != null;
            }
        });
        all.settle = 40;
        add("Discover Clear goes back to the home", null, id(PacksScreen.class, 102), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return !DiscoverState.resultsMode() && DiscoverState.query.isEmpty();
            }
        }).settle = 20;
        add("Discover search field takes focus", null, box(PacksScreen.class, new BoxSource() {
            @Override
            public int[] box(GuiScreen s) {
                DiscoverPanel d = discover(Minecraft.getMinecraft());
                return d == null ? null : d.searchBox();
            }
        }, false), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                DiscoverPanel d = discover(mc);
                return d != null && d.searchFocused();
            }
        });
        Act retry = add("Discover Retry loads the home again", new Runnable() {
            @Override
            public void run() {
                DiscoverPanel d = discover(Minecraft.getMinecraft());
                if (d != null) d.failHomeForSmoke();
            }
        }, id(PacksScreen.class, 103), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                DiscoverPanel d = discover(mc);
                return d != null && d.homeLoaded();
            }
        });
        retry.settle = 5;
        retry.timeout = 200;
        add("Discover card opens its pack page", null, box(PacksScreen.class, new BoxSource() {
            @Override
            public int[] box(GuiScreen s) {
                DiscoverPanel d = discover(Minecraft.getMinecraft());
                return d == null ? null : d.firstCardBox();
            }
        }), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return pack(mc) != null;
            }
        }).settle = 20;
        add("Discover Filters opens the filters", home, id(PacksScreen.class, 101), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return on(mc, FiltersScreen.class);
            }
        }).settle = 30;
    }

    private void filters() {
        add("Filters resolution toggles it", null, id(FiltersScreen.class, 100), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return !DiscoverState.resolutions.isEmpty();
            }
        }).settle = 20;
        add("Filters tag toggles it", null, id(FiltersScreen.class, 200), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return !DiscoverState.tags.isEmpty();
            }
        });
        Act v = add("Filters Made for my version toggles", null, id(FiltersScreen.class, 3), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return DiscoverState.myVersion != (Boolean) b;
            }
        });
        v.snap = new Snap() {
            @Override
            public Object take(Minecraft mc) {
                return DiscoverState.myVersion;
            }
        };
        Act e = add("Filters Pack Enthusiasts cycles", null, id(FiltersScreen.class, 4), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return !DiscoverState.enthusiasts.equals(b);
            }
        });
        e.snap = new Snap() {
            @Override
            public Object take(Minecraft mc) {
                return DiscoverState.enthusiasts;
            }
        };
        add("Filters Reset clears them", null, id(FiltersScreen.class, 2), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return DiscoverState.activeFilters() == 0 && DiscoverState.resolutions.isEmpty() && DiscoverState.tags.isEmpty();
            }
        });
        add("Filters Done goes back to Discover", null, id(FiltersScreen.class, 1), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return discover(mc) != null;
            }
        });
    }

    private void packPage() {
        final String slug = "flxme-50k";
        Act thumb = add("pack page thumbnail shows that screenshot", page(slug, "Flxme 50k"), box(PackScreen.class, new BoxSource() {
            @Override
            public int[] box(GuiScreen s) {
                List<int[]> t = ((PackScreen) s).thumbBoxes();
                return t.size() > 1 ? t.get(1) : null;
            }
        }), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return pack(mc) != null && pack(mc).galleryIndex() == 1;
            }
        });
        thumb.settle = 60;
        add("pack page large screenshot shows the next one", null, box(PackScreen.class, new BoxSource() {
            @Override
            public int[] box(GuiScreen s) {
                return ((PackScreen) s).mainImageBox();
            }
        }), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return pack(mc) != null && pack(mc).galleryIndex() == 2;
            }
        });
        add("pack page More shows the whole description", null, pageButton("more"), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                PackScreen p = pack(mc);
                return p != null && p.expanded() && p.descriptionShown() > 4;
            }
        });
        add("pack page Less shortens it again", null, pageButton("more"), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                PackScreen p = pack(mc);
                return p != null && !p.expanded() && p.descriptionShown() == 4;
            }
        });
        add("pack page Like likes it", null, pageButton("like"), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                PackScreen p = pack(mc);
                return p != null && p.liked() && Ui.tr("packs.pack.liked").equals(p.buttonForSmoke("like").displayString);
            }
        }).timeout = 100;
        add("pack page Like again takes the like back", null, pageButton("like"), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                PackScreen p = pack(mc);
                return p != null && !p.liked();
            }
        }).timeout = 100;
        add("pack page Website asks before opening the link", null, pageButton("site"), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return on(mc, GuiConfirmOpenLink.class);
            }
        });
        add("open-link Yes opens the pack's page and goes back", null, id(GuiConfirmOpenLink.class, 0), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return pack(mc) != null && Ui.lastOpened() != null && Ui.lastOpened().contains(slug);
            }
        });
        add("pack page Website again", null, pageButton("site"), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return on(mc, GuiConfirmOpenLink.class);
            }
        });
        add("open-link Copy copies the link and goes back", null, id(GuiConfirmOpenLink.class, 2), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return pack(mc) != null && GuiScreen.getClipboardString().contains(slug);
            }
        });
        add("pack page related card opens that pack", null, box(PackScreen.class, new BoxSource() {
            @Override
            public int[] box(GuiScreen s) {
                return ((PackScreen) s).relatedBox(0);
            }
        }), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                PackScreen p = pack(mc);
                return p != null && !slug.equals(p.card().slug);
            }
        });
        add("pack page Back goes to the page before", null, id(PackScreen.class, 1), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                PackScreen p = pack(mc);
                return p != null && slug.equals(p.card().slug);
            }
        }).settle = 20;
        add("pack page Done closes Packs", null, id(PackScreen.class, 2), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return mc.currentScreen instanceof GuiMainMenu;
            }
        });
    }

    private Target pageButton(final String which) {
        return new Target() {
            @Override
            public int[] at(Minecraft mc) {
                PackScreen p = pack(mc);
                if (p == null) {
                    why = "no pack page";
                    return null;
                }
                final GuiButton want = p.buttonForSmoke(which);
                return button(PackScreen.class, new Pick() {
                    @Override
                    public boolean is(GuiButton b) {
                        return b == want;
                    }
                }).at(mc);
            }
        };
    }

    private void recolor() {
        Act open = add("pack page Recolor opens the recolor screen", page("dewier-140k", "Dewier 140k"), pageButton("recolor"), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return on(mc, RecolorScreen.class);
            }
        });
        open.settle = 60;
        add("recolor swatch picks that colour", null, button(RecolorScreen.class, new Pick() {
            @Override
            public boolean is(GuiButton b) {
                // The second swatch (the first may already be chosen).
                return b.id == 101;
            }
        }), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return mc.currentScreen instanceof RecolorScreen && ((RecolorScreen) mc.currentScreen).color() != null;
            }
        }).settle = 10;
        add("recolor hex field takes focus", null, box(RecolorScreen.class, new BoxSource() {
            @Override
            public int[] box(GuiScreen s) {
                return ((RecolorScreen) s).hexBox();
            }
        }), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return mc.currentScreen instanceof RecolorScreen && ((RecolorScreen) mc.currentScreen).hexFocused();
            }
        });
        add("recolor Cancel goes back to the pack page", null, id(RecolorScreen.class, 0), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return pack(mc) != null;
            }
        });
    }

    /** Get applies the installed pack, Get (Remove) takes it off, the status Undo puts it back. */
    private void getButtons() {
        final String slug = "dewier-140k";
        Snap reloads = new Snap() {
            @Override
            public Object take(Minecraft mc) {
                return LegacyApplier.get().reloads();
            }
        };
        Act apply = add("pack page Get applies the pack", page(slug, "Dewier 140k"), pageButton("get"), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return !LegacyApplier.get().busy() && LegacyApplier.get().reloads() > (Integer) b && applied(slug);
            }
        });
        apply.settle = 60;
        apply.snap = reloads;
        apply.timeout = 400;
        Act remove = add("pack page Get (Remove) takes it off", null, pageButton("get"), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return !LegacyApplier.get().busy() && LegacyApplier.get().reloads() > (Integer) b && !applied(slug);
            }
        });
        remove.snap = reloads;
        remove.timeout = 400;
        remove.settle = 10;
        Act undo = add("pack page status Undo puts it back", null, pageButton("status"), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return !LegacyApplier.get().busy() && LegacyApplier.get().reloads() > (Integer) b && applied(slug);
            }
        });
        undo.snap = reloads;
        undo.timeout = 400;
        undo.settle = 10;
    }

    private static boolean applied(String slug) {
        PacksCore core = core();
        if (core == null) return false;
        for (gg.texturepacks.mod.core.install.Library.Entry e : core.library().allOf(slug)) {
            if (e.color == null && LegacyApplier.get().isSelected(e.file)) return true;
        }
        return false;
    }

    private Act toggle(String name, Runnable setup, Target t, final Flag flag) {
        Act a = add(name, setup, t, new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return core() != null && flag.get(core().settings()) != (Boolean) b;
            }
        });
        a.snap = new Snap() {
            @Override
            public Object take(Minecraft mc) {
                return core() != null && flag.get(core().settings());
            }
        };
        return a;
    }

    private void account() {
        Flag share = new Flag() {
            @Override
            public boolean get(Settings s) {
                return s.sharePack;
            }
        };
        Flag others = new Flag() {
            @Override
            public boolean get(Settings s) {
                return s.showIconsOnOthers;
            }
        };
        toggle("Account Share my pack toggles", show(PacksScreen.TAB_ACCOUNT), id(PacksScreen.class, 403), share).settle = 40;
        toggle("Account Share my pack back", null, id(PacksScreen.class, 403), share);
        toggle("Account Icons on players toggles", null, id(PacksScreen.class, 404), others);
        toggle("Account Icons on players back", null, id(PacksScreen.class, 404), others);
        add("Account Get Pack Enthusiasts asks before opening the link", null, id(PacksScreen.class, 401), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return on(mc, GuiConfirmOpenLink.class);
            }
        });
        add("open-link No goes back without opening", new Runnable() {
            @Override
            public void run() {
                Ui.openLink("about:none");
            }
        }, id(GuiConfirmOpenLink.class, 1), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return tabIs(mc, PacksScreen.TAB_ACCOUNT) && !Ui.lastOpened().contains("enthusiasts");
            }
        }).settle = 2;
        add("Account Settings opens Settings", null, id(PacksScreen.class, 406), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return on(mc, SettingsScreen.class);
            }
        });
    }

    private void settings() {
        String[] names = {"Icons on players", "Look-at card", "Share my pack"};
        int[] ids = {1, 2, 4};
        Flag[] flags = {
                new Flag() {
                    @Override
                    public boolean get(Settings s) {
                        return s.showIconsOnOthers;
                    }
                },
                new Flag() {
                    @Override
                    public boolean get(Settings s) {
                        return s.lookAtCard;
                    }
                },
                new Flag() {
                    @Override
                    public boolean get(Settings s) {
                        return s.sharePack;
                    }
                },
        };
        for (int i = 0; i < flags.length; i++) {
            toggle("Settings " + names[i] + " toggles", null, id(SettingsScreen.class, ids[i]), flags[i]).settle = 5;
            toggle("Settings " + names[i] + " back", null, id(SettingsScreen.class, ids[i]), flags[i]).settle = 5;
        }
        add("Settings Done goes back to Account", null, id(SettingsScreen.class, 0), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return tabIs(mc, PacksScreen.TAB_ACCOUNT);
            }
        });
    }

    /** Sign out, sign in to the link screen and press its buttons, cancel, then sign in for real. */
    private void signIn() {
        add("Account Sign out signs out", null, id(PacksScreen.class, 400), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return core() != null && core().auth().state().phase != AuthService.Phase.SIGNED_IN;
            }
        }).timeout = 200;
        Act signedOutLike = add("signed out, Like signs in first (link screen) and then likes", new Runnable() {
            @Override
            public void run() {
                System.setProperty("packs.fixtures.account", "link");
                System.setProperty("packs.fixtures.linkAfterMs", "3000");
                page("dewier-140k", "Dewier 140k").run();
            }
        }, pageButton("like"), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                PackScreen p = pack(mc);
                return p != null && p.liked() && core() != null && core().auth().state().phase == AuthService.Phase.SIGNED_IN;
            }
        });
        signedOutLike.settle = 60;
        signedOutLike.timeout = 600;
        Act link = add("Account Sign in opens the link screen", new Runnable() {
            @Override
            public void run() {
                if (core() != null) core().auth().signOut();
                show(PacksScreen.TAB_ACCOUNT).run();
                // The fixture account that must link first (approved after a few seconds).
                System.setProperty("packs.fixtures.account", "link");
                // Time to press the link screen's buttons before the fixture approves the link.
                System.setProperty("packs.fixtures.linkAfterMs", "20000");
                streamer(true);
            }
        }, id(PacksScreen.class, 400), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return mc.currentScreen instanceof LinkScreen && ((LinkScreen) mc.currentScreen).codeForSmoke() != null;
            }
        });
        link.settle = 10;
        link.timeout = 200;
        add("link Show code reveals it", null, id(LinkScreen.class, 3), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return mc.currentScreen instanceof LinkScreen && ((LinkScreen) mc.currentScreen).revealedForSmoke();
            }
        });
        add("link Copy code puts it on the clipboard", null, id(LinkScreen.class, 2), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return mc.currentScreen instanceof LinkScreen && GuiScreen.getClipboardString().equals(((LinkScreen) mc.currentScreen).codeForSmoke());
            }
        });
        add("link Open browser opens the link page", null, id(LinkScreen.class, 1), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return mc.currentScreen instanceof LinkScreen && Ui.lastOpened() != null
                        && Ui.lastOpened().equals(Ui.safe(((LinkScreen) mc.currentScreen).urlForSmoke()).toString());
            }
        });
        add("link Try again after an expired code asks for a new code", new Runnable() {
            @Override
            public void run() {
                Minecraft mc = Minecraft.getMinecraft();
                if (!(mc.currentScreen instanceof LinkScreen) || core() == null) return;
                // The code ran out: the service gives up the link, the screen shows the error.
                core().auth().cancelLink();
                try {
                    Method error = AuthService.State.class.getDeclaredMethod("error", String.class, String.class, int.class);
                    error.setAccessible(true);
                    ((LinkScreen) mc.currentScreen).onAuthState((AuthService.State) error.invoke(null, "link-expired", "expired", 0));
                } catch (Exception e) {
                    DevSmoke.line("expired state failed " + e);
                }
            }
        }, id(LinkScreen.class, 4), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return mc.currentScreen instanceof LinkScreen && ((LinkScreen) mc.currentScreen).codeForSmoke() != null;
            }
        }).timeout = 200;
        add("link Cancel goes back, not signed in", null, id(LinkScreen.class, 0), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return tabIs(mc, PacksScreen.TAB_ACCOUNT) && core() != null && core().auth().state().phase != AuthService.Phase.SIGNED_IN;
            }
        });
        Act again = add("Account Sign in again links and signs in", new Runnable() {
            @Override
            public void run() {
                streamer(false);
            }
        }, id(PacksScreen.class, 400), new Effect() {
            @Override
            public boolean ok(Minecraft mc, Object b) {
                return core() != null && core().auth().state().phase == AuthService.Phase.SIGNED_IN && !(mc.currentScreen instanceof LinkScreen);
            }
        });
        again.settle = 10;
        again.timeout = 600;
    }

    private static void streamer(final boolean on) {
        if (core() == null) return;
        core().editSettings(new PacksCore.SettingsEditor() {
            @Override
            public void edit(Settings s) {
                s.streamerMode = on;
            }
        });
    }

    /** In a world: players' packs now live at the top of Discover. */
    static DevClicks players() {
        return new DevClicks();
    }
}
