package gg.texturepacks.mod.ornithe.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.resource.Identifier;

import java.util.List;

/** Achievement-style top-right sliding notifications for 1.8.9. */
public final class Toasts {
    private static final Identifier BACKGROUND = new Identifier("textures/gui/achievement/achievement_background.png");
    private static final long SHOW_MS = 3000L;
    private static final int TEXT_W = 120;
    private static final GuiElement DRAWER = new GuiElement();

    private static String text;
    private static String line1;
    private static String line2;
    private static long shownAt;

    private Toasts() {
    }

    public static void show(String message) {
        text = message;
        shownAt = System.currentTimeMillis();
        List<String> lines = Minecraft.getInstance().textRenderer.split(message == null ? "" : message, TEXT_W);
        line1 = lines.isEmpty() ? "" : lines.get(0);
        line2 = null;
        if (lines.size() == 2) {
            line2 = lines.get(1);
        } else if (lines.size() > 2) {
            StringBuilder rest = new StringBuilder();
            for (int i = 1; i < lines.size(); i++) {
                if (rest.length() > 0) rest.append(' ');
                rest.append(lines.get(i));
            }
            line2 = Ui.trim(rest.toString(), TEXT_W);
        }
    }

    public static void show(String title, String detail) {
        text = title + " " + detail;
        shownAt = System.currentTimeMillis();
        line1 = Ui.trim(title, TEXT_W);
        line2 = detail == null || detail.isEmpty() ? null : Ui.trim(detail, TEXT_W);
    }

    public static String current() {
        return text != null && System.currentTimeMillis() - shownAt < SHOW_MS ? text : null;
    }

    public static void render() {
        if (text == null) return;
        long age = System.currentTimeMillis() - shownAt;
        if (age >= SHOW_MS) {
            text = null;
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Window sr = new Window(mc);
        Ui.setupOverlayProjection(mc, sr);
        double d = age / (double) SHOW_MS * 2.0D;
        if (d > 1.0D) d = 2.0D - d;
        d = d * 4.0D;
        d = 1.0D - d;
        if (d < 0.0D) d = 0.0D;
        d = d * d;
        d = d * d;
        int x = sr.getWidth() - 160;
        int y = -(int) (d * 36.0D);
        GlStateManager.disableDepthTest();
        GlStateManager.depthMask(false);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        mc.getTextureManager().bind(BACKGROUND);
        DRAWER.drawTexture(x, y, 96, 202, 160, 32);
        Ui.image(Ui.PACKS_ICON, x + 8, y + 8, 16, 16, 16, 16, 1f);
        if (line2 == null) {
            mc.textRenderer.draw(line1, x + 30, y + 12, 0xFFFFFFFF);
        } else {
            mc.textRenderer.draw(line1, x + 30, y + 7, 0xFFFFFFFF);
            mc.textRenderer.draw(line2, x + 30, y + 16, 0xFFFFFFFF);
        }
        GlStateManager.depthMask(true);
        GlStateManager.enableDepthTest();
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }
}
