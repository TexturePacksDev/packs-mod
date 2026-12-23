package gg.texturepacks.mod.ornithe.dev;

import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.ornithe.DevHooks;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.apply.OrnitheApplier;
import gg.texturepacks.mod.ornithe.get.GetFlow;
import gg.texturepacks.mod.ornithe.gui.EntryPoints;
import gg.texturepacks.mod.ornithe.gui.PackScreen;
import gg.texturepacks.mod.ornithe.gui.PacksScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.TitleScreen;
import net.minecraft.client.gui.screen.menu.resourcepacks.ResourcePacksScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.gen.WorldGeneratorType;
import org.lwjgl.input.Keyboard;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The ways into Packs, by real clicks and keys, on whatever title and Resource Packs screens this
 * client has ({@code -Dpacks.smoke.entry=true}; dev only). Run it inside a copy of a custom
 * client's profile to test against its real screens.
 */
public final class EntrySmoke implements DevHooks {
    private interface Step {
        /** True when done; called every tick until then. */
        boolean run(Minecraft mc, int ticks) throws Exception;
    }

    private final File outDir = new File(System.getProperty("packs.smoke"));
    private final List<String> lines = new ArrayList<String>();
    private final List<Step> steps = new ArrayList<Step>();
    private final List<String> names = new ArrayList<String>();
    private int failures;
    private int step;
    private int ticks;
    private boolean finished;
    private String shot;
    private Screen title;
    private Screen packs;
    private int reloads;
    private String installed;

    public EntrySmoke() {
        outDir.mkdirs();
        script();
    }

    private void step(String name, Step s) {
        names.add(name);
        steps.add(s);
    }

    private void script() {
        step("title and core ready", new Step() {
            public boolean run(Minecraft mc, int t) {
                if (!EntryPoints.isTitle(mc.screen) || OrnitheClient.coreOrNull() == null) return false;
                mc.options.pauseOnUnfocus = false; // the test window is in the background
                title = mc.screen;
                note("title is " + title.getClass().getName());
                return true;
            }
        });
        settle(40);
        key("B on the title", Keyboard.KEY_B, 'b');
        expectPacks("B on the title");
        escapeTo("title");
        step("click the title icon", new Step() {
            public boolean run(Minecraft mc, int t) throws Exception {
                if (!(mc.screen instanceof TitleScreen)) {
                    note("no vanilla title screen here, no icon to click");
                    return true;
                }
                // OneClient's first-start notification covers the icon and takes clicks until it goes.
                return t >= 240 && click(mc, EntryPoints.TITLE_ID);
            }
        });
        step("title icon opened Packs", new Step() {
            public boolean run(Minecraft mc, int t) {
                if (!(title instanceof TitleScreen)) return true;
                return mc.screen instanceof PacksScreen;
            }
        });
        escapeTo("title");
        shoot("01-title");

        openPacks();
        // Time to look at the real window: a client may draw over the game's own picture.
        settle(20 + Integer.getInteger("packs.smoke.hold", 0));
        shoot("02-resource-packs");
        clickId("click Browse Packs", EntryPoints.BROWSE_ID);
        expectPacks("click on Browse Packs");
        settle(20);
        shoot("03-packs");
        step("Escape goes back to the same screen", escape(new Step() {
            public boolean run(Minecraft mc, int t) {
                return mc.screen == packs;
            }
        }));
        for (final int scale : new int[]{1, 2, 3}) {
            step("GUI scale " + scale, new Step() {
                public boolean run(Minecraft mc, int t) {
                    mc.options.guiScale = scale;
                    net.minecraft.client.render.Window w = new net.minecraft.client.render.Window(mc);
                    mc.screen.init(mc, w.getWidth(), w.getHeight());
                    return true;
                }
            });
            settle(10);
            shoot("04-scale-" + scale);
            clickId("click at GUI scale " + scale, EntryPoints.BROWSE_ID);
            expectPacks("click at GUI scale " + scale);
            step("Escape back", escape(new Step() {
                public boolean run(Minecraft mc, int t) {
                    return mc.screen == packs;
                }
            }));
        }
        step("rebuild the buttons (Packed Packs: open its sidebar)", new Step() {
            public boolean run(Minecraft mc, int t) throws Exception {
                if (packs.getClass().getName().endsWith("PackedPacksScreen")) return click(mc, 9);
                return true;
            }
        });
        settle(5);
        shoot("05-sidebar");
        clickId("click after the rebuild", EntryPoints.BROWSE_ID);
        expectPacks("click after the rebuild");
        step("open a pack and get it", new Step() {
            public boolean run(Minecraft mc, int t) {
                ModCard card = new ModCard();
                card.slug = "dewier-140k";
                card.title = "Dewier 140k";
                card.normalize();
                mc.openScreen(new PackScreen(mc.screen, card));
                return true;
            }
        });
        step("page loaded", new Step() {
            public boolean run(Minecraft mc, int t) {
                if (!(mc.screen instanceof PackScreen) || !((PackScreen) mc.screen).loaded() || t < 20) return false;
                reloads = OrnitheApplier.get().reloads();
                ((PackScreen) mc.screen).triggerGet();
                return true;
            }
        });
        step("pack is on", new Step() {
            public boolean run(Minecraft mc, int t) {
                GetFlow flow = GetFlow.peek("dewier-140k");
                if (flow != null && flow.stage() == GetFlow.Stage.ERROR) throw new IllegalStateException("get failed: " + flow.errorCode());
                if (flow == null || flow.stage() != GetFlow.Stage.DONE || OrnitheApplier.get().reloads() <= reloads
                        || OrnitheApplier.get().busy()) return false;
                installed = mc.getResourcePacks().getSelectedPacks().get(0).getName();
                note("installed " + installed + ", on: " + OrnitheApplier.liveStack());
                return true;
            }
        });
        step("Escape to Packs", escape(new Step() {
            public boolean run(Minecraft mc, int t) {
                return mc.screen instanceof PacksScreen;
            }
        }));
        step("Escape to a new Resource Packs screen", escape(new Step() {
            public boolean run(Minecraft mc, int t) {
                if (mc.screen == packs || mc.screen == null || mc.screen.getClass() != packs.getClass()) return false;
                note("new " + mc.screen.getClass().getSimpleName());
                packs = mc.screen;
                return true;
            }
        }));
        settle(20);
        shoot("06-after-install");
        clickId("Browse Packs works on the new one", EntryPoints.BROWSE_ID);
        expectPacks("click on the new screen");
        step("Escape back", escape(new Step() {
            public boolean run(Minecraft mc, int t) {
                return mc.screen == packs;
            }
        }));
        step("leave with Done", new Step() {
            public boolean run(Minecraft mc, int t) throws Exception {
                if (packs.getClass().getName().endsWith("PackedPacksScreen")) return click(mc, 5);
                if (packs instanceof ResourcePacksScreen) return click(mc, 1);
                RealInput.key(Keyboard.KEY_ESCAPE, (char) 27);
                return true;
            }
        });
        settle(20);
        step("back on the title, pack still on", new Step() {
            public boolean run(Minecraft mc, int t) {
                if (mc.screen == null || !EntryPoints.isTitle(mc.screen)) return false;
                boolean on = false;
                for (net.minecraft.client.resource.pack.ResourcePacks.UnopenedPack p : mc.getResourcePacks().getSelectedPacks()) {
                    on |= p.getName().equals(installed);
                }
                if (!on) throw new IllegalStateException("the pack went off: " + OrnitheApplier.liveStack());
                return true;
            }
        });
        step("load a world", new Step() {
            public boolean run(Minecraft mc, int t) {
                if (t == 1) {
                    mc.startGame("packs-smoke", "Packs Smoke", new WorldSettings(0L, WorldSettings.GameMode.CREATIVE, false, false, WorldGeneratorType.FLAT));
                }
                return mc.player != null && mc.world != null && mc.screen == null && t > 40;
            }
        });
        key("B in the world", Keyboard.KEY_B, 'b');
        expectPacks("B in the world");
        step("Escape to the world", escape(new Step() {
            public boolean run(Minecraft mc, int t) {
                return mc.screen == null;
            }
        }));
        step("pause", escape(new Step() {
            public boolean run(Minecraft mc, int t) {
                if (mc.screen == null || t < 20) return false;
                note("pause is " + mc.screen.getClass().getName());
                title = mc.screen;
                return true;
            }
        }));
        shoot("07-pause");
        openPacks();
        settle(20);
        shoot("08-resource-packs-in-world");
        clickId("click Browse Packs in the world", EntryPoints.BROWSE_ID);
        step("OneConfig's welcome out of the way", new Step() {
            private int again;

            public boolean run(Minecraft mc, int t) throws Exception {
                // It greets the first world with a notification over that corner, until clicked.
                if (again > 0) return t >= again && click(mc, EntryPoints.BROWSE_ID);
                if (mc.screen instanceof PacksScreen) return true;
                if (t < 20 || mc.screen == null || !mc.screen.getClass().getName().contains("oneconfig")) return false;
                note("the click went to a notification, closing what it opened");
                mc.openScreen(packs);
                again = t + 40;
                return false;
            }
        });
        expectPacks("click in the world");
        step("Escape back", escape(new Step() {
            public boolean run(Minecraft mc, int t) {
                return mc.screen == packs;
            }
        }));
        step("back to the pause menu", new Step() {
            public boolean run(Minecraft mc, int t) {
                mc.openScreen(title);
                return true;
            }
        });
        settle(20);
        key("B on the pause menu", Keyboard.KEY_B, 'b');
        expectPacks("B on the pause menu");
    }

    // ------------------------------------------------------------------ steps

    private void settle(final int n) {
        step("wait", new Step() {
            public boolean run(Minecraft mc, int t) {
                return t >= n;
            }
        });
    }

    private void shoot(final String name) {
        step("shot " + name, new Step() {
            public boolean run(Minecraft mc, int t) {
                if (t == 1) shot = name + ".png";
                return shot == null;
            }
        });
    }

    private void openPacks() {
        step("open Resource Packs", new Step() {
            public boolean run(Minecraft mc, int t) {
                mc.openScreen(new ResourcePacksScreen(title));
                packs = mc.screen;
                note("Resource Packs is " + packs.getClass().getName());
                return true;
            }
        });
    }

    private void key(String name, final int code, final char c) {
        step(name, new Step() {
            public boolean run(Minecraft mc, int t) throws Exception {
                RealInput.key(code, c);
                return true;
            }
        });
    }

    private void clickId(String name, final int id) {
        step(name, new Step() {
            public boolean run(Minecraft mc, int t) throws Exception {
                return click(mc, id);
            }
        });
    }

    private void expectPacks(final String after) {
        step(after + " opened Packs", new Step() {
            public boolean run(Minecraft mc, int t) {
                return mc.screen instanceof PacksScreen;
            }
        });
        settle(5);
    }

    private void escapeTo(String what) {
        step("Escape to the " + what, new Step() {
            public boolean run(Minecraft mc, int t) throws Exception {
                if (mc.screen == title) return true;
                if (t == 1) RealInput.key(Keyboard.KEY_ESCAPE, (char) 27);
                return false;
            }
        });
        settle(5);
    }

    private static Step escape(final Step then) {
        return new Step() {
            public boolean run(Minecraft mc, int t) throws Exception {
                if (t == 1) {
                    RealInput.key(Keyboard.KEY_ESCAPE, (char) 27);
                    return false;
                }
                return then.run(mc, t);
            }
        };
    }

    private boolean click(Minecraft mc, int id) throws Exception {
        ButtonWidget b = id == EntryPoints.BROWSE_ID || id == EntryPoints.TITLE_ID ? EntryPoints.button() : find(mc.screen, id);
        if (b == null || b.id != id) throw new IllegalStateException("no button " + id + " on " + mc.screen);
        int h = ((gg.texturepacks.mod.ornithe.mixin.ButtonWidgetAccessor) b).packs$getHeight();
        note("click " + (b.message.isEmpty() ? "#" + id : b.message) + " at " + b.x + "," + b.y + " " + b.getWidth() + "x" + h
                + " in " + mc.screen.width + "x" + mc.screen.height);
        RealInput.click(b.x + b.getWidth() / 2, b.y + h / 2, mc.screen.width, mc.screen.height);
        return true;
    }

    private static ButtonWidget find(Screen screen, int id) throws Exception {
        for (Class<?> c = screen.getClass(); c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (!List.class.isAssignableFrom(f.getType())) continue;
                f.setAccessible(true);
                Object v = f.get(screen);
                if (!(v instanceof List)) continue;
                for (Object o : (List<?>) v) {
                    if (o instanceof ButtonWidget && ((ButtonWidget) o).id == id) return (ButtonWidget) o;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ running

    @Override
    public void init(KeyBinding openKey) {
    }

    @Override
    public void tick(Minecraft mc) {
        if (finished) return;
        if (step >= steps.size()) {
            finish(mc);
            return;
        }
        ticks++;
        try {
            if (steps.get(step).run(mc, ticks)) {
                if (!"wait".equals(names.get(step))) note("ok: " + names.get(step));
                step++;
                ticks = 0;
            } else if (ticks > (step == 0 ? 20 * 90 : 20 * 15)) {
                fail(names.get(step) + " (screen: " + mc.screen + ")");
                shot = "fail.png";
                step = steps.size();
            }
        } catch (Throwable e) {
            Log.error("EntrySmoke", e);
            fail(names.get(step) + ": " + e);
            step = steps.size();
        }
    }

    @Override
    public void afterFrame() {
        String name = shot;
        if (name == null) return;
        shot = null;
        Minecraft mc = Minecraft.getInstance();
        Screenshot.take(outDir, name, mc.width, mc.height, mc.getRenderTarget());
    }

    private void note(String s) {
        lines.add(s);
        Log.info("[EntrySmoke] " + s);
    }

    private void fail(String s) {
        failures++;
        note("FAIL: " + s);
    }

    private void finish(Minecraft mc) {
        if (shot != null) return; // the picture of a failure first
        finished = true;
        note("SUMMARY: failures=" + failures);
        try {
            Writer w = new OutputStreamWriter(new FileOutputStream(new File(outDir, "entry-report.txt")), StandardCharsets.UTF_8);
            try {
                for (String l : lines) w.write(l + "\n");
            } finally {
                w.close();
            }
        } catch (Exception e) {
            Log.error("report", e);
        }
        mc.stop();
    }
}
