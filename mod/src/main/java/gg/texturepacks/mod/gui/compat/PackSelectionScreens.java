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
    private PackSelectionScreens() {
    }

    /** A Resource Packs screen showing the packs selected now, in place of {@code screen}; else {@code screen}. */
    public static Screen refreshed(Screen screen) {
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

    /**
     * After a Packs change that finished while a Resource Packs screen is open (a download that
     * ended after Packs closed, or Lunar's second reload): that screen is replaced by one showing
     * the packs selected now, so its Done does not put the old ones back.
     */
    public static void refreshOpen(Minecraft mc) {
        Screen open = gg.texturepacks.mod.gui.Screens.current(mc);
        Screen fresh = refreshed(open);
        if (fresh != open) gg.texturepacks.mod.gui.Screens.set(mc, fresh);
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
