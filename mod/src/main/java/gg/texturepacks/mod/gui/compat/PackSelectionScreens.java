package gg.texturepacks.mod.gui.compat;

import gg.texturepacks.mod.core.util.Log;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.packs.PackSelectionModel;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
import net.minecraft.server.packs.repository.PackRepository;

import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.function.Consumer;

/**
 * Vanilla's Resource Packs screen reads the selected packs once, when it is made, and writes its
 * own list back when it closes (Done). Packs opened from that screen and changing the packs would
 * be undone by its Done: back there, Packs shows a new Resource Packs screen with the current
 * selection instead, with the same "on Done" action as the old one (the options screen's, or a
 * mod's). The fields are found by type, not by name (names differ between versions and
 * mappings); anything unexpected (another mod's subclass, a changed screen, the data packs
 * screen) keeps the old screen.
 */
public final class PackSelectionScreens {
    /** Where a Resource Packs screen came from. */
    private static final class Origin {
        /** The game's own screen that this one was opened instead of, or null when it is that one. */
        final Screen vanilla;
        final java.lang.ref.WeakReference<Screen> parent;

        Origin(Screen vanilla, Screen parent) {
            this.vanilla = vanilla;
            this.parent = new java.lang.ref.WeakReference<Screen>(parent);
        }
    }

    private static final java.util.Map<Screen, Origin> origins = new java.util.WeakHashMap<Screen, Origin>();

    private PackSelectionScreens() {
    }

    /** The game was asked to open its own Resource Packs screen {@code vanilla}, over {@code current}. */
    public static void opening(Screen vanilla, Screen current) {
        if (!origins.containsKey(vanilla)) origins.put(vanilla, new Origin(null, current));
    }

    /** {@code screen} came up in place of {@code vanilla}. */
    public static void replaced(Screen vanilla, Screen screen) {
        Origin from = origins.get(vanilla);
        if (from != null && !origins.containsKey(screen)) origins.put(screen, new Origin(vanilla, from.parent.get()));
    }

    /** True for a screen that a mod or custom client opened in place of the game's Resource Packs screen. */
    public static boolean isReplacement(Screen screen) {
        Origin origin = origins.get(screen);
        return origin != null && origin.vanilla != null;
    }

    /**
     * Back to {@code screen} after Packs changed the packs: a Resource Packs screen is made new and
     * opened the way the game does it (from its parent), so a client's own screen comes up again
     * and reads the packs selected now.
     */
    public static void setRefreshed(Minecraft mc, Screen screen) {
        Origin origin = screen == null ? null : origins.get(screen);
        Screen vanilla = origin != null && origin.vanilla != null ? origin.vanilla : screen;
        Screen fresh = refreshed(vanilla);
        if (fresh == vanilla) {
            gg.texturepacks.mod.gui.Screens.set(mc, screen);
            return;
        }
        // A client's screen takes the open screen as the one to go back to, not Packs.
        if (origin != null && origin.parent.get() != null) gg.texturepacks.mod.gui.Screens.set(mc, origin.parent.get());
        gg.texturepacks.mod.gui.Screens.set(mc, fresh);
    }

    /**
     * Whether a screen that only reads like a Resource Packs screen by its name is about other
     * packs: the same mods list data packs with the same class, over another repository.
     */
    public static boolean listsOtherPacks(Screen screen) {
        try {
            Object repository = repositoryIn(screen, 3);
            return repository != null && repository != Minecraft.getInstance().getResourcePackRepository();
        } catch (Throwable t) {
            return false;
        }
    }

    /** The first pack repository held by {@code owner} or by the objects of the same mod it holds. */
    private static Object repositoryIn(Object owner, int depth) throws IllegalAccessException {
        String home = topPackages(owner.getClass());
        List<Object> next = new ArrayList<Object>();
        for (Class<?> c = owner.getClass(); c != null && topPackages(c).equals(home); c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                boolean repository = PackRepository.class.isAssignableFrom(f.getType());
                if (!repository && (depth == 0 || !topPackages(f.getType()).equals(home))) continue;
                f.setAccessible(true);
                Object value = f.get(owner);
                if (value == null) continue;
                if (repository) return value;
                next.add(value);
            }
        }
        for (Object o : next) {
            Object found = repositoryIn(o, depth - 1);
            if (found != null) return found;
        }
        return null;
    }

    /** The first three parts of a class's package, enough to tell one mod from another. */
    private static String topPackages(Class<?> type) {
        String[] parts = type.getName().split("\\.");
        return parts.length < 4 ? type.getName() : parts[0] + "." + parts[1] + "." + parts[2];
    }

    /** A Resource Packs screen showing the packs selected now, in place of {@code screen}; else {@code screen}. */
    private static Screen refreshed(Screen screen) {
        try {
            PackSelectionModel model = resourcePacksModel(screen);
            if (model == null) return screen;
            Path packDir = (Path) fieldOfType(PackSelectionScreen.class, screen, Path.class);
            Consumer<PackRepository> output = output(model);
            if (packDir == null || output == null) return screen;
            closeWatcher(screen);
            Minecraft mc = Minecraft.getInstance();
            return new PackSelectionScreen(mc.getResourcePackRepository(), output, packDir, screen.getTitle());
        } catch (Throwable t) {
            Log.debug("could not refresh the resource packs screen: " + t);
            return screen;
        }
    }

    private static boolean refreshable(Screen screen) {
        try {
            return resourcePacksModel(screen) != null;
        } catch (IllegalAccessException e) {
            return false;
        }
    }

    /**
     * After a Packs change that finished while a Resource Packs screen is open (a download that
     * ended after Packs closed, or Lunar's second reload): that screen is replaced by one showing
     * the packs selected now, so its Done does not put the old ones back.
     */
    public static void refreshOpen(Minecraft mc) {
        Screen open = gg.texturepacks.mod.gui.Screens.current(mc);
        if (open != null && (origins.containsKey(open) || refreshable(open))) setRefreshed(mc, open);
    }

    /**
     * Gives the game the order shown on a Resource Packs screen that Packs opens over. Vanilla
     * hands the game every toggle at once but a move only on Done, so a move made just before
     * opening Packs would be lost when Packs changes the packs and shows a new screen. With this,
     * Packs builds on the order the player sees, as Done would have.
     */
    public static void keepOrder(Screen screen) {
        try {
            PackSelectionModel model = resourcePacksModel(screen);
            if (model == null) return;
            List<String> shown = new ArrayList<String>();
            model.getSelected().forEach(entry -> shown.add(entry.getId()));
            Collections.reverse(shown); // the screen lists the top pack first, the game the bottom one
            PackRepository repo = Minecraft.getInstance().getResourcePackRepository();
            List<String> live = new ArrayList<String>(repo.getSelectedIds());
            if (shown.equals(live) || !new HashSet<String>(shown).equals(new HashSet<String>(live))) return;
            repo.setSelected(shown);
        } catch (Throwable t) {
            Log.debug("could not read the resource packs screen's order: " + t);
        }
    }

    /** The model of vanilla's own Resource Packs screen (not the data packs one), else null. */
    private static PackSelectionModel resourcePacksModel(Screen screen) throws IllegalAccessException {
        if (screen == null || screen.getClass() != PackSelectionScreen.class) return null;
        PackSelectionModel model = (PackSelectionModel) fieldOfType(PackSelectionScreen.class, screen, PackSelectionModel.class);
        if (model == null) return null;
        Object repo = fieldOfType(PackSelectionModel.class, model, PackRepository.class);
        return repo == Minecraft.getInstance().getResourcePackRepository() ? model : null;
    }

    private static Object fieldOfType(Class<?> owner, Object target, Class<?> type) throws IllegalAccessException {
        Field found = null;
        for (Field f : owner.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType() != type) continue;
            if (found != null) return null; // two of them: not the screen this expects
            found = f;
        }
        if (found == null) return null;
        found.setAccessible(true);
        return found.get(target);
    }

    /** The model's {@code Consumer<PackRepository>}: what the screen does on Done. */
    @SuppressWarnings("unchecked")
    private static Consumer<PackRepository> output(PackSelectionModel model) throws IllegalAccessException {
        if (model == null) return null;
        Field found = null;
        for (Field f : PackSelectionModel.class.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType() != Consumer.class) continue;
            Type generic = f.getGenericType();
            if (!(generic instanceof ParameterizedType)) continue;
            Type[] args = ((ParameterizedType) generic).getActualTypeArguments();
            if (args.length != 1 || args[0] != PackRepository.class) continue;
            if (found != null) return null;
            found = f;
        }
        if (found == null) return null;
        found.setAccessible(true);
        return (Consumer<PackRepository>) found.get(model);
    }

    /** The old screen's folder watcher is closed only by its Done: close it here, it is not coming back. */
    private static void closeWatcher(Screen screen) {
        for (Field f : PackSelectionScreen.class.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || !AutoCloseable.class.isAssignableFrom(f.getType())) continue;
            try {
                f.setAccessible(true);
                Object watcher = f.get(screen);
                if (watcher != null) {
                    ((AutoCloseable) watcher).close();
                    f.set(screen, null);
                }
            } catch (Throwable t) {
                Log.debug("could not close the resource packs screen's folder watcher: " + t);
            }
        }
    }
}
