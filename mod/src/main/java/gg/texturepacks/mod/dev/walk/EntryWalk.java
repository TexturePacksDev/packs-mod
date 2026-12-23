package gg.texturepacks.mod.dev.walk;

import com.mojang.blaze3d.platform.InputConstants;
import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.get.GetFlow;
import gg.texturepacks.mod.gui.EntryPoints;
import gg.texturepacks.mod.gui.PacksScreen;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import gg.texturepacks.mod.gui.compat.ScreenWidgets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.ArrayList;
import java.util.List;

/**
 * The ways into Packs by real clicks and keys, on whatever title and Resource Packs screens this
 * game has: run it with a custom client's mods in the dev game ({@code -Ppacks.devmods}). Then the
 * same on stand-ins for clients whose screens throw their widgets away or draw and click nothing
 * vanilla. {@code -Dpacks.walk=entry}. Development only.
 */
final class EntryWalk {
    private static final String SLUG = "dewier-140k";

    private final Driver d;
    private final List<String> failures = new ArrayList<String>();
    private Screen title;
    private Screen packs;

    EntryWalk(Driver d) {
        this.d = d;
    }

    void run() {
        title = d.get(Screens::current);
        log("title is " + name(title));
        d.ticks(20);
        d.shot("01-title");
        d.key(InputConstants.KEY_B);
        expectPacks("B on the title");
        back(title);

        openPacks();
        d.ticks(20 + Integer.getInteger("packs.smoke.hold", 0));
        d.shot("02-resource-packs");
        click("Browse Packs");
        back(packs);
        for (int scale : new int[]{1, 2, 3}) {
            d.run(mc -> ButtonWalk.setGuiScale(mc, scale));
            d.ticks(10);
            d.shot("03-scale-" + scale);
            click("GUI scale " + scale);
            back(packs);
        }
        // Whatever the screen does to its widgets, the button comes back.
        if (!(packs instanceof PackSelectionScreen)) {
            d.run(mc -> clearWidgets(packs));
            d.ticks(3);
            click("after the widgets were thrown away");
            back(packs);
        }

        installFrom();
        fakes();

        d.openWorld();
        d.key(InputConstants.KEY_B);
        expectPacks("B in the world");
        d.key(InputConstants.KEY_ESCAPE);
        d.until(mc -> Screens.current(mc) == null, "the world");
        d.screen(() -> new PauseScreen(true));
        d.ticks(20);
        title = d.get(Screens::current);
        log("pause is " + name(title));
        d.shot("07-pause");
        openPacks();
        d.ticks(20);
        d.shot("08-resource-packs-in-world");
        click("in the world");
        back(packs);
        d.screen(() -> title);
        d.ticks(10);
        d.key(InputConstants.KEY_B);
        expectPacks("B on the pause menu");
        log("SUMMARY: failures=" + failures.size() + " " + failures);
        if (!failures.isEmpty()) throw new AssertionError(failures.toString());
    }

    /** Get a pack from there: a new Resource Packs screen of the same kind, and Done keeps the pack. */
    private void installFrom() {
        if (selected().stream().anyMatch(id -> id.contains("Dewier"))) {
            // Still on from the run before.
            d.run(mc -> {
                List<String> without = new ArrayList<String>(mc.getResourcePackRepository().getSelectedIds());
                without.removeIf(id -> id.contains("Dewier"));
                mc.getResourcePackRepository().setSelected(without);
                mc.options.updateResourcePacks(mc.getResourcePackRepository());
            });
            d.ticks(10);
            d.until(mc -> !Screens.hasOverlay(mc), "the game to settle");
            openPacks();
        }
        click("before the install");
        int reloads = d.get(mc -> PackApplier.get().reloads());
        ModCard card = new ModCard();
        card.slug = SLUG;
        card.title = "Dewier 140k";
        card.normalize();
        d.run(mc -> GetFlow.of(card).start());
        d.until(mc -> PackApplier.get().reloads() > reloads && !PackApplier.get().busy() && !Screens.hasOverlay(mc) && !GetFlow.anyRunning(), "the pack to be on");
        List<String> on = selected();
        Screen old = packs;
        d.key(InputConstants.KEY_ESCAPE);
        d.until(mc -> !(Screens.current(mc) instanceof PacksScreen), "Packs to close");
        packs = d.get(Screens::current);
        check(packs != null && packs != old && packs.getClass() == old.getClass(), "a new " + name(old) + " after the install (got " + name(packs) + ")");
        d.ticks(20);
        d.shot("04-after-install");
        click("on the new screen");
        back(packs);
        d.key(InputConstants.KEY_ESCAPE);
        d.ticks(10);
        d.until(mc -> !PackApplier.get().busy() && !Screens.hasOverlay(mc), "the game to settle");
        Screen now = d.get(Screens::current);
        check(name(now).equals(name(title)), "leaving it goes back to " + name(title) + " (got " + name(now) + ")");
        check(selected().equals(on), "the pack stays on: " + on + " then " + selected());
    }

    private List<String> selected() {
        return d.get(mc -> new ArrayList<String>(mc.getResourcePackRepository().getSelectedIds()));
    }

    // ------------------------------------------------------------------ stand-ins for other clients

    private void fakes() {
        for (boolean draws : new boolean[]{true, false}) {
            Screen fake = d.get(mc -> new FakePackScreen(draws));
            d.run(mc -> {
                EntryPoints.beforeOpen(vanilla(title)); // the client swaps the screen inside setScreen
                Screens.set(mc, fake);
            });
            packs = fake;
            d.ticks(10);
            String what = draws ? "a client's screen" : "a client's screen that draws nothing vanilla";
            d.shot(draws ? "05-fake" : "06-fake-drawn-by-packs");
            click(what);
            back(packs);
        }
        // The same screen opened by itself is not a Resource Packs screen.
        d.screen(() -> new FakePackScreen(true));
        d.ticks(3);
        check(d.get(mc -> EntryPoints.buttonForTest(Screens.current(mc))) == null, "no button on another screen");
        d.screen(() -> title);
    }

    // ------------------------------------------------------------------ steps

    private Screen vanilla(Screen parent) {
        Minecraft mc = Minecraft.getInstance();
        return new PackSelectionScreen(mc.getResourcePackRepository(), repo -> {
            mc.options.updateResourcePacks(repo);
            Screens.set(mc, parent);
        }, mc.getResourcePackDirectory(), Component.translatable("resourcePack.title"));
    }

    private void openPacks() {
        d.screen(() -> title);
        d.ticks(5);
        d.screen(() -> vanilla(title));
        packs = d.get(Screens::current);
        log("Resource Packs is " + name(packs));
        d.ticks(5);
        d.run(mc -> {
            StringBuilder at = new StringBuilder();
            for (gg.texturepacks.mod.core.ui.PackScreens.Box b : ScreenWidgets.boxes(packs, EntryPoints.buttonForTest(packs))) {
                at.append(' ').append(b.x).append(',').append(b.y).append(' ').append(b.w).append('x').append(b.h).append(';');
            }
            log("its widgets:" + at);
        });
    }

    private void click(String what) {
        double[] at = d.get(mc -> {
            AbstractWidget b = EntryPoints.buttonForTest(Screens.current(mc));
            if (b == null) {
                for (AbstractWidget w : ScreenWidgets.of(Screens.current(mc))) {
                    if (w.getMessage().getContents() instanceof TranslatableContents t && "packs.browse".equals(t.getKey())) b = w;
                }
            }
            if (b == null) return null;
            log("button at " + b.getX() + "," + b.getY() + " " + b.getWidth() + "x" + b.getHeight() + " in "
                    + Screens.current(mc).width + "x" + Screens.current(mc).height);
            double scale = mc.getWindow().getGuiScale();
            return new double[]{(b.getX() + b.getWidth() / 2.0) * scale, (b.getY() + b.getHeight() / 2.0) * scale};
        });
        if (at == null) throw new AssertionError("no Browse Packs button: " + what);
        d.cursor(at[0], at[1]);
        d.ticks(2);
        d.mouse(InputConstants.MOUSE_BUTTON_LEFT);
        expectPacks("click: " + what);
    }

    private void expectPacks(String after) {
        d.until(mc -> Screens.current(mc) instanceof PacksScreen, "Packs after " + after);
        log("ok: " + after);
        d.ticks(5);
    }

    private void back(Screen to) {
        d.key(InputConstants.KEY_ESCAPE);
        d.until(mc -> Screens.current(mc) == to, "Escape back to " + name(to));
        d.ticks(5);
    }

    private static void clearWidgets(Screen screen) {
        try {
            java.lang.reflect.Method m = Screen.class.getDeclaredMethod("clearWidgets");
            m.setAccessible(true);
            m.invoke(screen);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private void check(boolean ok, String what) {
        log((ok ? "ok: " : "FAIL: ") + what);
        if (!ok) failures.add(what);
    }

    private static String name(Screen s) {
        return s == null ? "none" : s.getClass().getName();
    }

    private static void log(String s) {
        System.out.println("[packs-walk] entry: " + s);
    }

    /** A screen like the custom clients': it takes every click and may draw no vanilla widgets. */
    static final class FakePackScreen extends FakeScreen {
        FakePackScreen(boolean draws) {
            super(draws);
        }

        @Override
        protected void init() {
            addRenderableWidget(new Bar(width / 2 - 100, 40, 200, 20));
        }
    }

    private static final class Bar extends PacksWidget {
        Bar(int x, int y, int w, int h) {
            super(x, y, w, h, Component.literal("list"));
        }

        @Override
        protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
            g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), 0xFF335533);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
        }
    }
}
