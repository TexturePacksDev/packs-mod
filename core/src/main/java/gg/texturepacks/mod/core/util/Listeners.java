package gg.texturepacks.mod.core.util;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;

/**
 * Runs a game reload with one of its reload listeners left out. 1.8.9 and 1.7.10 keep them in a
 * private list of the resource manager; it is found by what it holds, so it works with any
 * mappings.
 */
public final class Listeners {
    private Listeners() {
    }

    /**
     * Runs {@code run} with {@code listener} taken out of the list field of {@code owner} that holds
     * it, and puts it back where it was, also when {@code run} throws. Runs it unchanged when no
     * list holds the listener.
     *
     * @return true when the listener was left out
     */
    public static boolean without(Object owner, Object listener, Runnable run) {
        List<Object> list = holding(owner, listener);
        int at = list == null ? -1 : indexOf(list, listener);
        if (at < 0) {
            run.run();
            return false;
        }
        list.remove(at);
        try {
            run.run();
        } finally {
            list.add(Math.min(at, list.size()), listener);
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> holding(Object owner, Object listener) {
        if (owner == null || listener == null) return null;
        for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
            for (Field f : type.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || !List.class.isAssignableFrom(f.getType())) continue;
                try {
                    f.setAccessible(true);
                    Object value = f.get(owner);
                    if (value != null && indexOf((List<Object>) value, listener) >= 0) return (List<Object>) value;
                } catch (IllegalAccessException e) {
                    Log.debug("listener list not readable: " + e);
                } catch (RuntimeException e) {
                    Log.debug("listener list not readable: " + e);
                }
            }
        }
        return null;
    }

    private static int indexOf(List<Object> list, Object item) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i) == item) return i;
        }
        return -1;
    }
}
