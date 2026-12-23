package gg.texturepacks.mod.gui.compat;

import gg.texturepacks.mod.core.ui.PackScreens;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;

import java.util.ArrayList;
import java.util.List;

/** The widgets of any screen, read and added to without the loader's init event. */
public final class ScreenWidgets {
    /** Every {@link Screen}, through {@code ScreenMixin} (not in safe mode). */
    public interface Adder {
        void packs$add(AbstractWidget widget);
    }

    private ScreenWidgets() {
    }

    public static List<AbstractWidget> of(Screen screen) {
        List<AbstractWidget> out = new ArrayList<AbstractWidget>();
        for (GuiEventListener l : screen.children()) {
            if (l instanceof AbstractWidget w) out.add(w);
        }
        return out;
    }

    /**
     * Where {@code screen} has something to click: its widgets, and those inside containers that
     * are not widgets themselves (layouts some mods add as one child).
     */
    public static List<PackScreens.Box> boxes(ContainerEventHandler screen, GuiEventListener except) {
        List<PackScreens.Box> out = new ArrayList<PackScreens.Box>();
        for (GuiEventListener l : screen.children()) {
            if (l == except || (l instanceof AbstractWidget w && !Widgets.isShown(w))) continue;
            if (!(l instanceof AbstractWidget) && l instanceof ContainerEventHandler inner && inner != screen) {
                out.addAll(boxes(inner, except));
                continue;
            }
            ScreenRectangle r = l.getRectangle();
            if (r.width() > 0 && r.height() > 0) out.add(new PackScreens.Box(r.left(), r.top(), r.width(), r.height()));
        }
        return out;
    }

    /** False when the widget could not be added. */
    public static boolean add(Screen screen, AbstractWidget widget) {
        if (!((Object) screen instanceof Adder adder)) return false;
        adder.packs$add(widget);
        return true;
    }
}
