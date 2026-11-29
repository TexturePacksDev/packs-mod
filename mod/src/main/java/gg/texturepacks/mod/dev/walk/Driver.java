package gg.texturepacks.mod.dev.walk;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * What the button walk needs from the thing that runs it: work on the client thread, waiting for
 * ticks, and real input through the game's own mouse and keyboard handlers. The Fabric client
 * gametest drives it through its test context ({@code PacksAllButtonsGameTest}); builds without
 * that API (Fabric 1.21.1, NeoForge) through {@link ThreadDriver} from a plain dev run.
 * Development only (the dev package is left out of release jars).
 */
public interface Driver {
    /** Runs on the client thread and waits for it. */
    void run(Consumer<Minecraft> task);

    /** Computes on the client thread and waits for the answer. */
    <T> T get(Function<Minecraft, T> task);

    /** Lets the game run {@code n} client ticks. */
    void ticks(int n);

    /** Waits until {@code condition} holds on the client thread; fails with {@code what} after about 20 s. */
    void until(Predicate<Minecraft> condition, String what);

    /** Puts a screen up (client thread) and lets one tick pass. */
    default void screen(Supplier<Screen> make) {
        run(mc -> gg.texturepacks.mod.gui.Screens.set(mc, make.get()));
        ticks(1);
    }

    /** Moves the pointer to window pixels {@code (x, y)} through the game's mouse handler. */
    void cursor(double x, double y);

    /** Presses and releases a mouse button (the game's own number for it) through the mouse handler. */
    void mouse(int button);

    /** Presses and releases a key (the game's own key code) through the keyboard handler. */
    void key(int key);

    /** Types text through the keyboard handler's character path. */
    void type(String text);

    /** Creates a flat singleplayer world, joins it and waits for the chunks. */
    void openWorld();

    /** Leaves the world (back to the title screen). */
    void closeWorld();

    /** Saves a screenshot named {@code name} (no extension) into the walk's folder. */
    void shot(String name);
}
