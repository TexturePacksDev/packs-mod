package gg.texturepacks.mod.core.util;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ListenersTest {
    /** Shaped like the game's resource manager: other lists beside the listeners, a subclass on top. */
    private static class Manager {
        private final List<String> names = new ArrayList<String>(Arrays.asList("minecraft"));
        private final List<Object> listeners = new ArrayList<Object>();
    }

    private static final class Wrapped extends Manager {
    }

    private final Object language = "language";
    private final Object sound = new Object();
    private final Object models = "models";

    private static List<Object> reload(final Manager m) {
        return new ArrayList<Object>(m.listeners);
    }

    @Test
    void leavesOneOutAndPutsItBackInPlace() {
        final Manager m = new Wrapped();
        m.listeners.addAll(Arrays.asList(language, sound, models));
        final List<Object> seen = new ArrayList<Object>();
        assertTrue(Listeners.without(m, sound, new Runnable() {
            @Override
            public void run() {
                seen.addAll(reload(m));
            }
        }));
        assertEquals(Arrays.asList(language, models), seen);
        assertEquals(Arrays.asList(language, sound, models), m.listeners);
        assertEquals(Arrays.asList("minecraft"), m.names);
    }

    @Test
    void putsItBackWhenTheReloadThrows() {
        final Manager m = new Manager();
        m.listeners.addAll(Arrays.asList(language, sound, models));
        assertThrows(IllegalStateException.class, () -> Listeners.without(m, sound, () -> {
            throw new IllegalStateException("broken pack");
        }));
        assertEquals(Arrays.asList(language, sound, models), m.listeners);
    }

    @Test
    void runsUnchangedWhenNothingHoldsTheListener() {
        Manager m = new Manager();
        m.listeners.add(language);
        final int[] ran = {0};
        assertFalse(Listeners.without(m, sound, () -> ran[0]++));
        assertFalse(Listeners.without(null, sound, () -> ran[0]++));
        assertEquals(2, ran[0]);
        assertEquals(Arrays.asList(language), m.listeners);
    }
}
