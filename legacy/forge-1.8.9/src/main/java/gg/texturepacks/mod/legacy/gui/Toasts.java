package gg.texturepacks.mod.legacy.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ResourceLocation;

/**
 * 1.8.9 has no toasts; the vanilla notice of that era is the achievement popup sliding in at
 * the top right. Packs uses the same frame and motion for "Dewier 140k applied in 1.4 s", "Linked
 * to flxme" and similar one-line notes, drawn at the end of the frame over any screen. The text
 * is wrapped once when it is shown, to at most two lines that fit the 32 px frame (a long pack
 * title is cut with "...").
 */
public final class Toasts {
    private static final ResourceLocation BACKGROUND = new ResourceLocation("textures/gui/achievement/achievement_background.png");
    private static final long SHOW_MS = 3000L;

    private static final int TEXT_W = 120;

    private static String text;
    private static String line1;
    private static String line2;
    private static long shownAt;

    private Toasts() {
    }

    public static void show(String message) {
        text = message;
        shownAt = System.currentTimeMillis();
        java.util.List<String> lines = Minecraft.getMinecraft().fontRendererObj.listFormattedStringToWidth(message == null ? "" : message, TEXT_W);
        line1 = lines.isEmpty() ? "" : lines.get(0);
        line2 = null;
        if (lines.size() == 2) {
            line2 = lines.get(1);
        } else if (lines.size() > 2) {
            // More than the frame holds: the second line is cut with "...".
            StringBuilder rest = new StringBuilder();
            for (int i = 1; i < lines.size(); i++) {
                if (rest.length() > 0) rest.append(' ');
                rest.append(lines.get(i));
            }
            line2 = Ui.trim(rest.toString(), TEXT_W);
        }
    }

    /** A note with a title line (cut to fit) and a detail line (cut to fit). */
    public static void show(String title, String detail) {
        text = title + " " + detail;
        shownAt = System.currentTimeMillis();
        line1 = Ui.trim(title, TEXT_W);
        line2 = detail == null || detail.isEmpty() ? null : Ui.trim(detail, TEXT_W);
    }

    /** The note on screen now, or null (smoke checks). */
    public static String current() {
        return text != null && System.currentTimeMillis() - shownAt < SHOW_MS ? text : null;
    }

    /** End of a frame: draws the popup like GuiAchievement (slide in, stay, slide out). */
    public static void render() {
        if (text == null) return;
        long age = System.currentTimeMillis() - shownAt;
        if (age >= SHOW_MS) {
            text = null;
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        ScaledResolution sr = new ScaledResolution(mc);
        Ui.setupOverlayProjection(mc, sr);
        double d = age / (double) SHOW_MS * 2.0D;
        if (d > 1.0D) d = 2.0D - d;
        d = d * 4.0D;
        d = 1.0D - d;
        if (d < 0.0D) d = 0.0D;
        d = d * d;
        d = d * d;
        int x = sr.getScaledWidth() - 160;
        int y = -(int) (d * 36.0D);
        GlStateManager.disableDepth();
        GlStateManager.depthMask(false);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        mc.getTextureManager().bindTexture(BACKGROUND);
        new Gui().drawTexturedModalRect(x, y, 96, 202, 160, 32);
        Ui.image(Ui.PACKS_ICON, x + 8, y + 8, 15, 15, 15, 15, 1f);
        if (line2 == null) {
            mc.fontRendererObj.drawString(line1, x + 30, y + 12, 0xFFFFFFFF);
        } else {
            mc.fontRendererObj.drawString(line1, x + 30, y + 7, 0xFFFFFFFF);
            mc.fontRendererObj.drawString(line2, x + 30, y + 16, 0xFFFFFFFF);
        }
        GlStateManager.depthMask(true);
        GlStateManager.enableDepth();
    }
}
