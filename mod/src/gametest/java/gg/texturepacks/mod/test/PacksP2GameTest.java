package gg.texturepacks.mod.test;

import com.mojang.blaze3d.platform.InputConstants;
import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.gui.PacksScreen;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import gg.texturepacks.mod.gui.discover.DiscoverState;
import gg.texturepacks.mod.gui.pack.Gallery;
import gg.texturepacks.mod.gui.pack.PackScreen;
import gg.texturepacks.mod.gui.pack.ScrollText;
import gg.texturepacks.mod.gui.tex.Textures;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * P2, the rebuilt pack page, in the running game.
 * <p>
 * Fixture mode (default): for a pack with four screenshots, one with two and one with none, at
 * 1920x1080, 1280x720 and 854x480 and GUI scale 2, 3 and Auto: a screenshot, every widget inside
 * the window and none overlapping, no cut button label, the strip's thumbnails equal and evenly
 * spaced from the picture's left edge to its right edge, the related row lined up under both
 * columns, no arrow buttons, every thumbnail drawn (no empty tile) with nothing left out. Then
 * real mouse clicks on a thumbnail and on More, Left and Right keys on the focused gallery, and a
 * seven-picture strip that scrolls with the wheel and a drag.
 * <p>
 * Live mode ({@code -Ppacks.gametest.live -Ppacks.gametest.only=p2}): the real API, anonymous, an
 * emptied image cache: four packs with four screenshots each; every thumbnail must be drawn within
 * 3 s of opening the page, with the time of each logged.
 */
@SuppressWarnings("UnstableApiUsage")
public class PacksP2GameTest implements FabricClientGameTest {
    private static final int TIMEOUT = 20 * 60;
    private static final String MANY = "dewier-140k";
    private static final String FEW = "ryan-s-green-default-7ps7";
    private static final String NONE = "bare-bones";
    /** A fixture pack with three screenshots and no description (More like this fills its column). */
    private static final String RELATED = "wheezy-priv";
    private static final String[] LIVE = {"dewier-60k", "dewier-140k", "dewier-190k", "dewier-s-50-000-subscriber-pack-release-pugs-queue"};
    private static final long LIVE_BUDGET_MS = 3000;

    private String mc;
    private Path out;

    @Override
    public void runTest(ClientGameTestContext context) {
        String only = System.getProperty("packs.gametest.only");
        if (only != null && !only.isEmpty() && !only.contains("p2")) return;
        context.waitForScreen(TitleScreen.class);
        mc = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
        String dir = System.getProperty("packs.shots");
        out = dir == null || dir.isEmpty() ? null : Paths.get(dir);
        context.waitFor(client -> PacksClient.coreOrNull() != null, TIMEOUT);
        PacksCore core = PacksClient.coreOrNull();
        int fmt = core.game().packFormat();
        if (Boolean.getBoolean("packs.gametest.live")) {
            live(context, core, fmt);
            System.out.println("[packs-gametest] P2 live checks passed");
            return;
        }
        PacksP1GameTest.cleanState(context);

        // ---- Layout at every size, for many, few and no screenshots.
        int[][] sizes = {{1920, 1080}, {1280, 720}, {854, 480}};
        int[] scales = {2, 3, 0};
        String[] packs = {MANY, FEW, NONE, RELATED};
        for (int[] size : sizes) {
            context.getInput().resizeWindow(size[0], size[1]);
            context.waitTicks(3);
            for (int scale : scales) {
                if (size[0] == 854 && scale == 3) continue; // vanilla caps 854x480 at GUI 2 (the same picture as gui2)
                context.runOnClient(client -> setGuiScale(client, scale));
                context.waitTicks(2);
                for (String slug : packs) {
                    if (slug.equals(RELATED) && !(size[0] == 1920 && scale == 2)) continue;
                    ModCard card = PacksP1GameTest.card(core, slug, fmt);
                    openPack(context, card);
                    String name = size[0] + "x" + size[1] + "-gui" + (scale == 0 ? "auto" : String.valueOf(scale)) + "-pack-" + slug;
                    shot(context, name);
                    String problems = context.computeOnClient(client -> problems((PackScreen) Screens.current(client)));
                    check(problems.isEmpty(), "pack page layout " + name + (problems.isEmpty() ? "" : ": " + problems));
                    String images = context.computeOnClient(client -> thumbsDrawn(((PackScreen) Screens.current(client)).galleryForTest()));
                    check(images.isEmpty(), "every thumbnail drawn, none left out on " + name + (images.isEmpty() ? "" : ": " + images));
                    if (size[0] == 1920 && scale == 2 && !slug.equals(NONE)) {
                        // The critic's first must-fix: the right column ends with the strip, no dead space.
                        String filled = context.computeOnClient(client -> {
                            PackScreen p = (PackScreen) Screens.current(client);
                            gg.texturepacks.mod.gui.pack.RelatedList r = p.relatedForTest();
                            Gallery g = p.galleryForTest();
                            return r.visible && r.rows() >= 2 && r.bottomForTest() == g.getY() + g.getHeight() ? "" : "rows " + r.rows() + " visible " + r.visible
                                    + " list bottom " + r.bottomForTest() + " gallery bottom " + (g.getY() + g.getHeight());
                        });
                        check(filled.isEmpty(), "More like this fills the right column down to the strip on " + name + (filled.isEmpty() ? "" : ": " + filled));
                    }
                }
            }
        }
        context.getInput().resizeWindow(1920, 1080);
        context.runOnClient(client -> setGuiScale(client, 2));
        context.waitTicks(3);

        // ---- The strip and the gallery's controls, with real input.
        ModCard many = PacksP1GameTest.card(core, MANY, fmt);
        openPack(context, many);
        check(context.computeOnClient(client -> noArrows(Screens.current(client))), "no arrow buttons on the pack page");
        check(context.computeOnClient(client -> ((PackScreen) Screens.current(client)).galleryForTest().count()) == 4, "dewier-140k shows its four screenshots");
        int[] third = context.computeOnClient(client -> ((PackScreen) Screens.current(client)).galleryForTest().thumbRectsForTest().get(2));
        click(context, third);
        check(context.computeOnClient(client -> ((PackScreen) Screens.current(client)).galleryForTest().index()) == 2,
                "a real click on the third thumbnail shows the third screenshot");
        shot(context, "gui2-pack-thumb-3-selected");
        int[] picture = context.computeOnClient(client -> {
            Gallery g = ((PackScreen) Screens.current(client)).galleryForTest();
            return new int[]{g.getX(), g.getY(), g.getWidth(), g.imageHeight()};
        });
        click(context, picture);
        check(context.computeOnClient(client -> ((PackScreen) Screens.current(client)).galleryForTest().index()) == 3,
                "a click on the picture shows the next one");
        // Keyboard: the gallery has focus after the clicks; Left and Right step.
        context.getInput().pressKey(InputConstants.KEY_LEFT);
        context.waitTicks(2);
        check(context.computeOnClient(client -> ((PackScreen) Screens.current(client)).galleryForTest().index()) == 2, "Left steps back");
        context.getInput().pressKey(InputConstants.KEY_RIGHT);
        context.getInput().pressKey(InputConstants.KEY_RIGHT);
        context.waitTicks(2);
        check(context.computeOnClient(client -> ((PackScreen) Screens.current(client)).galleryForTest().index()) == 0, "Right wraps to the first");

        // The description cleaner on a recorded description: the release video URL line goes.
        openPack(context, PacksP1GameTest.card(core, "dewier-190k", fmt));
        String d190 = context.computeOnClient(client -> ((PackScreen) Screens.current(client)).descriptionForTest().textForTest());
        check(d190.equals("Dewier's 190k subscriber pack, made by Cassepeia."), "dewier-190k shows its sentence without the bare URL line (" + d190 + ")");

        flaky(context, many, fmt);

        // More opens the description in place (a long text: Flxme's).
        ModCard flxme = PacksP1GameTest.card(core, "flxme-50k", fmt);
        context.getInput().resizeWindow(1280, 720);
        context.runOnClient(client -> setGuiScale(client, 2));
        openPack(context, flxme);
        String desc = context.computeOnClient(client -> {
            ScrollText d = ((PackScreen) Screens.current(client)).descriptionForTest();
            return d.overflows() + " " + d.stateForTest();
        });
        System.out.println("[packs-gametest] flxme description at 640x360: " + desc);
        if (desc.startsWith("true")) {
            shot(context, "1280x720-gui2-pack-description-collapsed");
            int[] more = context.computeOnClient(client -> target(((PackScreen) Screens.current(client)).descriptionForTest(), "description more"));
            click(context, more);
            check(context.computeOnClient(client -> ((PackScreen) Screens.current(client)).descriptionForTest().expanded()), "a real click on More opens the description");
            shot(context, "1280x720-gui2-pack-description-expanded");
            String problems = context.computeOnClient(client -> problems((PackScreen) Screens.current(client)));
            check(problems.isEmpty(), "nothing overlaps when the description opens" + (problems.isEmpty() ? "" : ": " + problems));
            // Less is in view right away (no scrolling to the end first) and closes it again.
            int[] less = context.computeOnClient(client -> target(((PackScreen) Screens.current(client)).descriptionForTest(), "description less"));
            check(less != null, "the opened description shows Less without scrolling");
            click(context, less);
            check(!context.computeOnClient(client -> ((PackScreen) Screens.current(client)).descriptionForTest().expanded()), "a real click on Less closes the description");
            check(context.computeOnClient(client -> ((PackScreen) Screens.current(client)).relatedForTest().visible), "More like this is back after Less");
        }
        context.getInput().resizeWindow(1920, 1080);
        context.runOnClient(client -> setGuiScale(client, 2));
        context.waitTicks(3);

        // A long strip: seven pictures scroll sideways, with a cut thumbnail at the edge.
        openPack(context, many);
        context.runOnClient(client -> {
            Gallery g = ((PackScreen) Screens.current(client)).galleryForTest();
            List<Catalog.Screenshot> seven = new ArrayList<>();
            Catalog.Detail d = PacksClient.coreOrNull().json().peek(gg.texturepacks.mod.core.api.ApiClient.packPath(MANY, fmt), Catalog.Detail.class);
            for (int i = 0; i < 7; i++) seven.add(d.screenshots.get(i % d.screenshots.size()));
            g.setShotsForTest(seven);
        });
        waitImages(context);
        check(context.computeOnClient(client -> ((PackScreen) Screens.current(client)).galleryForTest().stripScrolls()), "seven screenshots make the strip scroll");
        String edge = context.computeOnClient(client -> {
            Gallery g = ((PackScreen) Screens.current(client)).galleryForTest();
            List<int[]> r = g.thumbRectsForTest();
            int right = g.getX() + g.getWidth();
            int cut = 0;
            for (int[] t : r) if (t[0] < right && t[0] + t[2] > right) cut++;
            return cut == 1 ? "" : "cut thumbnails at the right edge: " + cut;
        });
        check(edge.isEmpty(), "one thumbnail is cut at the strip's edge (it goes on)" + edge);
        shot(context, "gui2-pack-long-strip");
        int[] strip = context.computeOnClient(client -> ((PackScreen) Screens.current(client)).galleryForTest().thumbRectsForTest().get(1));
        double scale = context.computeOnClient(client -> client.getWindow().getGuiScale());
        context.getInput().setCursorPos((strip[0] + strip[2] / 2.0) * scale, (strip[1] + strip[3] / 2.0) * scale);
        context.waitTicks(2);
        context.getInput().scroll(-2);
        context.waitTicks(2);
        double scrolled = context.computeOnClient(client -> ((PackScreen) Screens.current(client)).galleryForTest().stripScroll());
        check(scrolled > 0, "the mouse wheel scrolls the strip (" + scrolled + ")");
        shot(context, "gui2-pack-long-strip-scrolled");
        // Drag it back to the start.
        int[] now = context.computeOnClient(client -> ((PackScreen) Screens.current(client)).galleryForTest().thumbRectsForTest().get(3));
        context.getInput().setCursorPos((now[0] + 4) * scale, (now[1] + now[3] / 2.0) * scale);
        context.waitTicks(1);
        context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(1);
        context.getInput().setCursorPos((now[0] + 4 + 300) * scale, (now[1] + now[3] / 2.0) * scale);
        context.waitTicks(2);
        context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(2);
        double dragged = context.computeOnClient(client -> ((PackScreen) Screens.current(client)).galleryForTest().stripScroll());
        check(dragged < scrolled, "dragging the strip scrolls it (" + scrolled + " to " + dragged + ")");
        // Right to the last picture brings its thumbnail into view.
        context.runOnClient(client -> {
            PackScreen p = (PackScreen) Screens.current(client);
            p.galleryForTest().select(0); // the drag's press selected the thumbnail it started on
            p.galleryForTest().setStripScroll(0);
            p.setFocused(p.galleryForTest());
        });
        for (int i = 0; i < 6; i++) context.getInput().pressKey(InputConstants.KEY_RIGHT);
        context.waitTicks(2);
        String last = context.computeOnClient(client -> {
            Gallery g = ((PackScreen) Screens.current(client)).galleryForTest();
            int[] t = g.thumbRectsForTest().get(6);
            return g.index() + " " + (t[0] >= g.getX() && t[0] + t[2] <= g.getX() + g.getWidth());
        });
        check(last.equals("6 true"), "the selected thumbnail scrolls into view (" + last + ")");
        shot(context, "gui2-pack-long-strip-end");
        context.setScreen(TitleScreen::new);
        System.out.println("[packs-gametest] P2 checks passed");
    }

    // ------------------------------------------------------------------ slow or flaky link

    /**
     * Critic, P2 round 1: two timeouts used to remove a screenshot for good, so a network blip
     * could empty the gallery. Every image of four fresh screenshot URLs times out for a while
     * (each one fails at least twice); no screenshot may leave, and once the link is back every
     * thumbnail is drawn without reopening the page.
     */
    private void flaky(ClientGameTestContext context, ModCard many, int fmt) {
        gg.texturepacks.mod.core.fixtures.FixtureHttp fixtures =
                (gg.texturepacks.mod.core.fixtures.FixtureHttp) PacksClient.coreOrNull().http().transport();
        openPack(context, many);
        long stamp = System.nanoTime();
        context.runOnClient(client -> {
            Catalog.Detail d = PacksClient.coreOrNull().json().peek(gg.texturepacks.mod.core.api.ApiClient.packPath(MANY, fmt), Catalog.Detail.class);
            List<Catalog.Screenshot> fresh = new ArrayList<>();
            for (Catalog.Screenshot s : d.screenshots) {
                Catalog.Screenshot c = new Catalog.Screenshot();
                c.w480 = s.w480 == null ? null : s.w480 + "?flaky=" + stamp;
                c.w960 = s.w960 == null ? null : s.w960 + "?flaky=" + stamp;
                c.w1280 = s.w1280 == null ? null : s.w1280 + "?flaky=" + stamp;
                fresh.add(c);
            }
            fixtures.flakyImages = true;
            fixtures.flakyImageCalls.set(0);
            ((PackScreen) Screens.current(client)).galleryForTest().setShotsForTest(fresh);
        });
        // Wait until every thumbnail has failed at least twice (the old rule dropped it then).
        context.waitFor(client -> {
            Gallery g = ((PackScreen) Screens.current(client)).galleryForTest();
            int[] f = g.thumbFailuresForTest();
            if (f.length < 4) return true;
            for (int n : f) if (n < 2) return false;
            return true;
        }, TIMEOUT);
        String during = context.computeOnClient(client -> {
            Gallery g = ((PackScreen) Screens.current(client)).galleryForTest();
            return g.count() + " shots, " + g.dropped() + " left out, failures " + Arrays.toString(g.thumbFailuresForTest());
        });
        System.out.println("[packs-gametest] flaky link: " + during + ", " + fixtures.flakyImageCalls.get() + " timed out requests");
        check(context.computeOnClient(client -> ((PackScreen) Screens.current(client)).galleryForTest().count()) == 4
                && context.computeOnClient(client -> ((PackScreen) Screens.current(client)).galleryForTest().dropped()) == 0,
                "timeouts (each thumbnail failed twice or more) leave every screenshot in the gallery (" + during + ")");
        shot(context, "gui2-pack-flaky-link-waiting");
        fixtures.flakyImages = false;
        final long back = System.currentTimeMillis();
        context.waitFor(client -> {
            long[] ms = ((PackScreen) Screens.current(client)).galleryForTest().thumbLoadMillisForTest();
            for (long m : ms) if (m < 0) return false;
            return true;
        }, TIMEOUT);
        long took = System.currentTimeMillis() - back;
        System.out.println("[packs-gametest] flaky link back: every thumbnail drawn " + took + " ms later");
        check(took <= 16_000, "once the link is back every thumbnail is drawn by the next retry (" + took + " ms)");
        waitImages(context);
        shot(context, "gui2-pack-flaky-link-recovered");
    }

    // ------------------------------------------------------------------ live

    private void live(ClientGameTestContext context, PacksCore core, int fmt) {
        context.runOnClient(client -> setGuiScale(client, 2));
        // Cold: no image on disk or in memory.
        final boolean[] cleared = {false};
        context.runOnClient(client -> core.clearCache(bytes -> cleared[0] = true));
        context.waitFor(client -> cleared[0], TIMEOUT);
        for (String slug : LIVE) {
            ModCard card;
            try {
                card = core.api().pack(slug, fmt).card;
            } catch (Exception e) {
                throw new AssertionError("live pack " + slug, e);
            }
            context.runOnClient(client -> DiscoverState.reset());
            context.setScreen(() -> new PacksScreen(new TitleScreen()));
            context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
            final long[] opened = new long[1];
            context.runOnClient(client -> {
                opened[0] = System.currentTimeMillis();
                ((PacksScreen) Screens.current(client)).openPack(card);
            });
            final long[] detailAt = {-1};
            final long[] allAt = {-1};
            final long[][] times = {new long[0]};
            context.waitFor(client -> {
                if (!(Screens.current(client) instanceof PackScreen p)) return false;
                Gallery g = p.galleryForTest();
                long t = System.currentTimeMillis() - opened[0];
                if (g.count() > 0 && detailAt[0] < 0) detailAt[0] = t;
                if (g.count() == 0) return t > 10_000;
                long[] ms = g.thumbLoadMillisForTest();
                times[0] = ms;
                for (long m : ms) if (m < 0) return t > 10_000;
                allAt[0] = t;
                return true;
            }, TIMEOUT);
            System.out.println("[packs-gametest] LIVE " + slug + ": details after " + detailAt[0] + " ms, thumbnails (request to upload, ms) "
                    + Arrays.toString(times[0]) + ", all drawn " + allAt[0] + " ms after opening");
            check(allAt[0] >= 0 && allAt[0] <= LIVE_BUDGET_MS, "live " + slug + ": all " + times[0].length + " thumbnails drawn within 3 s ("
                    + allAt[0] + " ms)");
            check(context.computeOnClient(client -> ((PackScreen) Screens.current(client)).galleryForTest().dropped()) == 0, "live " + slug + ": no screenshot left out");
            waitImages(context);
            shot(context, "live-gui2-pack-" + slug);
            String problems = context.computeOnClient(client -> problems((PackScreen) Screens.current(client)));
            check(problems.isEmpty(), "live " + slug + " layout" + (problems.isEmpty() ? "" : ": " + problems));
        }
        context.setScreen(TitleScreen::new);
    }

    // ------------------------------------------------------------------ checks

    /** Layout faults of the pack page as text (empty when fine). */
    private static String problems(PackScreen screen) {
        StringBuilder sb = new StringBuilder();
        List<AbstractWidget> widgets = new ArrayList<>();
        collect(screen.children(), widgets);
        net.minecraft.client.gui.Font font = Minecraft.getInstance().font;
        for (AbstractWidget w : widgets) {
            if (w.getX() < 0 || w.getY() < 0 || w.getX() + w.getWidth() > screen.width || w.getY() + w.getHeight() > screen.height) {
                sb.append(describe(w)).append(" outside ").append(screen.width).append('x').append(screen.height).append("; ");
            }
            if (w instanceof AbstractButton && w.getWidth() > 20 && font.width(w.getMessage()) > w.getWidth() - 4) {
                sb.append(describe(w)).append(" text cut; ");
            }
        }
        for (int i = 0; i < widgets.size(); i++) {
            for (int j = i + 1; j < widgets.size(); j++) {
                AbstractWidget a = widgets.get(i);
                AbstractWidget b = widgets.get(j);
                boolean hit = a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth()
                        && a.getY() < b.getY() + b.getHeight() && b.getY() < a.getY() + a.getHeight();
                if (hit) sb.append(describe(a)).append(" overlaps ").append(describe(b)).append("; ");
            }
        }
        // The strip: equal thumbnails, even gaps. Four (or more, scrolling) start on the picture's
        // left edge, and four end exactly on its right edge (no tolerance); two or three sit centred.
        Gallery g = screen.galleryForTest();
        List<int[]> rects = g.thumbRectsForTest();
        int gRight = g.getX() + g.getWidth();
        if (!rects.isEmpty()) {
            int[] first = rects.get(0);
            int[] lastR = rects.get(rects.size() - 1);
            for (int i = 1; i < rects.size(); i++) {
                int[] a = rects.get(i - 1);
                int[] b = rects.get(i);
                if (a[2] != b[2] || a[3] != b[3]) sb.append("thumbnails differ in size; ");
                if (b[0] - (a[0] + a[2]) != Gallery.GAP) sb.append("uneven gap after thumbnail ").append(i).append("; ");
            }
            if (rects.size() >= Gallery.PER_ROW && !g.stripScrolls() && first[0] != g.getX()) {
                sb.append("strip starts at ").append(first[0]).append(" not ").append(g.getX()).append("; ");
            }
            if (rects.size() == Gallery.PER_ROW && lastR[0] + lastR[2] != gRight) {
                sb.append("strip ends at ").append(lastR[0] + lastR[2]).append(" not ").append(gRight).append("; ");
            }
            if (rects.size() < Gallery.PER_ROW && Math.abs((first[0] - g.getX()) - (gRight - (lastR[0] + lastR[2]))) > 1) {
                sb.append("short strip not centred (").append(first[0] - g.getX()).append(" / ").append(gRight - (lastR[0] + lastR[2])).append("); ");
            }
            if (first[1] + first[3] > g.getY() + g.getHeight()) sb.append("strip below the gallery box; ");
        }
        // The right column: the item row and More like this end where Get ends; the column's last
        // widget ends on the gallery's bottom edge when related packs fill it.
        AbstractWidget get = screen.getButtonForTest();
        int getRight = get.getX() + get.getWidth();
        gg.texturepacks.mod.gui.pack.ItemSlots slots = screen.slotsForTest();
        if (slots.visible) {
            int[] sl = slots.slotsForTest();
            if (sl[0] != get.getX() || sl[gg.texturepacks.mod.gui.pack.ItemSlots.SLOTS - 1] + sl[gg.texturepacks.mod.gui.pack.ItemSlots.SLOTS] != getRight) {
                sb.append("item row spans ").append(sl[0]).append("..").append(sl[gg.texturepacks.mod.gui.pack.ItemSlots.SLOTS - 1] + sl[gg.texturepacks.mod.gui.pack.ItemSlots.SLOTS])
                        .append(" not ").append(get.getX()).append("..").append(getRight).append("; ");
            }
        }
        gg.texturepacks.mod.gui.pack.RelatedList related = screen.relatedForTest();
        boolean twoColumns = get.getX() > g.getX() + g.getWidth();
        ScrollText d = screen.descriptionForTest();
        if (related.visible) {
            if (related.getX() != get.getX() || related.getX() + related.getWidth() != getRight) {
                sb.append("related list spans ").append(related.getX()).append("..").append(related.getX() + related.getWidth())
                        .append(" not ").append(get.getX()).append("..").append(getRight).append("; ");
            }
            // The last row ends on the strip's bottom edge, unless every related pack already shows
            // at full height (then the rows stay under the description).
            boolean allShown = related.rows() == related.count() && related.rowHeight() == gg.texturepacks.mod.gui.pack.RelatedList.ROW_H_MAX;
            if (twoColumns && !allShown && related.bottomForTest() != g.getY() + g.getHeight()) {
                sb.append("related list ends at ").append(related.bottomForTest()).append(" not the gallery's ").append(g.getY() + g.getHeight()).append("; ");
            }
            // Round 3: no band between the description and the heading (at most one small leftover).
            int textEnd = d.visible ? d.getY() + d.getHeight() : d.getY() - 6;
            int heading = related.getY() - 12;
            if (!allShown && heading - textEnd > 6 + 12) {
                sb.append("band of ").append(heading - textEnd).append(" px above More like this; ");
            }
            // No line that only repeats the title's resolution, none without a creator.
            List<String> lines = related.linesForTest();
            List<ModCard> cards = related.cardsForTest();
            for (int i = 0; i < lines.size(); i++) {
                ModCard c = cards.get(i);
                String l = lines.get(i);
                if (c.authorName().isEmpty() && !l.isEmpty()) sb.append("related '").append(c.title).append("' shows '").append(l).append("' without a creator; ");
                if (gg.texturepacks.mod.gui.pack.RelatedList.titleNamesRes(c.title, c.res) && l.contains(c.res + "x")) {
                    sb.append("related '").append(c.title).append("' repeats its resolution ('").append(l).append("'); ");
                }
            }
        } else if (twoColumns && !d.expanded() && related.count() > 0
                && g.getY() + g.getHeight() - d.getY() - 12 >= gg.texturepacks.mod.gui.pack.RelatedList.ROW_H_MIN) {
            sb.append("More like this left out although ").append(related.count()).append(" related packs are known; ");
        }
        // Round 3: a collapsed description is at most four lines, its last cut with "...".
        if (d.visible && !d.expanded()) {
            if (d.getHeight() > 40) sb.append("collapsed description ").append(d.getHeight() / 10).append(" lines; ");
            String lastLine = d.lastLineForTest();
            if (d.overflows() && !lastLine.endsWith("...")) sb.append("cut description without '...' ('").append(lastLine).append("'); ");
        }
        // Round 3: a status line never leaves one word on a row of its own (the offline notice).
        if (screen.statusWrapsForTest()) sb.append("status '").append(screen.statusText()).append("' wraps; ");
        // An inline action is exactly as big as the button above it.
        Button inline = screen.inlineActionForTest();
        if (inline != null) {
            AbstractWidget siteButton = null;
            for (AbstractWidget w : widgets) {
                if (w.getY() == get.getY() + 24 && w.getX() + w.getWidth() == getRight) siteButton = w;
            }
            if (siteButton != null && (inline.getWidth() != siteButton.getWidth() || inline.getHeight() != siteButton.getHeight())) {
                sb.append("inline ").append(describe(inline)).append(" differs from ").append(describe(siteButton)).append("; ");
            }
        }
        // No status: nothing reserved between the buttons and the description.
        if (screen.statusText().isEmpty() && d.getY() != get.getY() + 2 * 24) {
            sb.append("gap under the buttons without a status (description at ").append(d.getY()).append(", buttons end ").append(get.getY() + 44).append("); ");
        }
        return sb.toString();
    }

    /** Thumbnails not drawn, or screenshots left out, as text (empty when every one is drawn). */
    private static String thumbsDrawn(Gallery g) {
        StringBuilder sb = new StringBuilder();
        long[] ms = g.thumbLoadMillisForTest();
        for (int i = 0; i < ms.length; i++) if (ms[i] < 0) sb.append("thumbnail ").append(i + 1).append(ms[i] == -2 ? " gone" : " empty").append("; ");
        if (g.dropped() > 0) sb.append(g.dropped()).append(" left out; ");
        return sb.toString();
    }

    private static boolean noArrows(Screen screen) {
        List<AbstractWidget> widgets = new ArrayList<>();
        collect(screen.children(), widgets);
        for (AbstractWidget w : widgets) {
            String label = w.getMessage().getString();
            if (w instanceof Button && (label.equals("<") || label.equals(">"))) return false;
        }
        return true;
    }

    private static int[] target(PacksWidget widget, String label) {
        for (PacksWidget.TestTarget t : widget.clickTargetsForTest()) {
            if (t.label().equals(label)) return new int[]{t.x(), t.y(), t.w(), t.h()};
        }
        return null;
    }

    private static void collect(List<? extends GuiEventListener> children, List<AbstractWidget> out) {
        for (GuiEventListener c : children) {
            if (c instanceof AbstractWidget w && w.visible && w.getWidth() > 0 && w.getHeight() > 0) out.add(w);
            else if (c instanceof net.minecraft.client.gui.components.events.ContainerEventHandler h
                    && !(c instanceof net.minecraft.client.gui.components.AbstractSelectionList<?>)) collect(h.children(), out);
        }
    }

    private static String describe(AbstractWidget w) {
        String label = w.getMessage().getString();
        if (label.length() > 24) label = label.substring(0, 24);
        return w.getClass().getSimpleName() + "('" + label + "' " + w.getX() + "," + w.getY() + " " + w.getWidth() + "x" + w.getHeight() + ")";
    }

    // ------------------------------------------------------------------ helpers

    private void openPack(ClientGameTestContext context, ModCard card) {
        context.runOnClient(client -> DiscoverState.reset());
        context.setScreen(() -> new PacksScreen(new TitleScreen()));
        context.waitFor(client -> Screens.current(client) instanceof PacksScreen, TIMEOUT);
        context.runOnClient(client -> ((PacksScreen) Screens.current(client)).openPack(card));
        context.waitFor(client -> Screens.current(client) instanceof PackScreen p && p.card() == card, TIMEOUT);
        context.waitTicks(4);
        waitImages(context);
    }

    private static void click(ClientGameTestContext context, int[] r) {
        check(r != null, "the spot to click is laid out");
        double scale = context.computeOnClient(c -> c.getWindow().getGuiScale());
        context.getInput().setCursorPos((r[0] + r[2] / 2.0) * scale, (r[1] + r[3] / 2.0) * scale);
        context.waitTicks(2);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(4);
    }

    private static void waitImages(ClientGameTestContext context) {
        for (int round = 0; round < 2; round++) {
            context.waitTicks(3);
            context.waitFor(client -> {
                PacksCore core = PacksClient.coreOrNull();
                return core != null && core.images().pendingJobs() == 0 && Textures.get().queuedUploads() == 0;
            }, TIMEOUT);
        }
        context.waitTicks(6);
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        System.out.println("[packs-gametest] PASS " + what);
    }

    private void shot(ClientGameTestContext context, String name) {
        // The pointer leaves the page first: a hover ring in a review shot reads as a second selection.
        context.getInput().setCursorPos(1, 1);
        context.waitTicks(2);
        TestScreenshotOptions options = TestScreenshotOptions.of(mc + "-" + name).disableCounterPrefix();
        if (out != null) options = options.withDestinationDir(out);
        context.takeScreenshot(options);
    }

    private static void setGuiScale(Minecraft client, int scale) {
        client.options.guiScale().set(scale);
        //? if >=26.1 {
        client.resizeGui();
        //?} else {
        /*client.resizeDisplay();
        *///?}
    }
}
