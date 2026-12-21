package gg.texturepacks.mod.legacy.social;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.legacy.gui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraftforge.client.event.RenderLivingEvent;
import org.lwjgl.opengl.GL11;

/**
 * The Packs icon left of a Packs player's name tag on 1.7.10, without mixins: after vanilla drew
 * the label ({@code RenderLivingEvent.Specials.Post}), the same checks and transforms as
 * {@code RendererLivingEntity.passSpecialRender} and {@code Render.func_147906_a} are repeated and
 * the label's dark plate grows 10 px to the left with the 8 px icon in it (green, gold for Pack
 * Enthusiasts). The name itself stays where vanilla put it. Like the name, the icon has a faint
 * see-through pass and a solid pass; sneaking players get vanilla's sneaking label look.
 */
public final class NameTags {
    private static final float SCALE = 0.02666667F;

    @SubscribeEvent
    public void onSpecialsPost(RenderLivingEvent.Specials.Post event) {
        if (!(event.entity instanceof AbstractClientPlayer)) return;
        AbstractClientPlayer player = (AbstractClientPlayer) event.entity;
        Minecraft mc = Minecraft.getMinecraft();
        RenderManager rm = RenderManager.instance;
        if (player == rm.livingPlayer || mc.thePlayer == null) return;
        PresenceDtos.User user = Presence.user(player.getUniqueID());
        if (user == null) return;
        if (!canRenderName(player, mc.thePlayer, rm)) return;
        double distSq = player.getDistanceSqToEntity(rm.livingPlayer);
        float range = player.isSneaking() ? RendererLivingEntity.NAME_TAG_RANGE_SNEAK : RendererLivingEntity.NAME_TAG_RANGE;
        if (distSq >= range * range) return;
        String name = player.func_145748_c_().getFormattedText();
        FontRenderer font = mc.fontRenderer;
        int half = font.getStringWidth(name) / 2;
        int dy = name.equals("deadmau5") ? -10 : 0;
        double y = event.y;
        GL11.glPushMatrix();
        if (player.isSneaking()) {
            GL11.glTranslatef((float) event.x, (float) y + player.height + 0.5F, (float) event.z);
        } else {
            // RenderPlayer puts the below-name score line under the name when one is shown.
            if (distSq < 100.0D) {
                ScoreObjective objective = player.getWorldScoreboard().func_96539_a(2);
                if (objective != null) y += font.FONT_HEIGHT * 1.15F * SCALE;
            }
            if (player.isPlayerSleeping()) y -= 1.5D;
            GL11.glTranslatef((float) event.x, (float) y + player.height + 0.5F, (float) event.z);
        }
        GL11.glNormal3f(0.0F, 1.0F, 0.0F);
        GL11.glRotatef(-rm.playerViewY, 0.0F, 1.0F, 0.0F);
        GL11.glRotatef(rm.playerViewX, 1.0F, 0.0F, 0.0F);
        GL11.glScalef(-SCALE, -SCALE, SCALE);
        if (player.isSneaking()) GL11.glTranslatef(0.0F, 0.25F / SCALE, 0.0F);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDepthMask(false);
        if (!player.isSneaking()) GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_BLEND);
        OpenGlHelper.glBlendFunc(770, 771, 1, 0);
        int x0 = -half - 11;
        int x1 = -half - 1;
        // The plate, extended to the left (same colour as vanilla's: black at 25 %).
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setColorRGBA_F(0.0F, 0.0F, 0.0F, 0.25F);
        t.addVertex(x0, -1 + dy, 0.0D);
        t.addVertex(x0, 8 + dy, 0.0D);
        t.addVertex(x1, 8 + dy, 0.0D);
        t.addVertex(x1, -1 + dy, 0.0D);
        t.draw();
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        boolean gold = user.isEnthusiast();
        if (player.isSneaking()) {
            icon(mc, x0 + 1, dy, gold, 0.125F);
        } else {
            icon(mc, x0 + 1, dy, gold, 0.125F);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(true);
            icon(mc, x0 + 1, dy, gold, 1.0F);
        }
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        GL11.glPopMatrix();
    }

    private static void icon(Minecraft mc, int x, int y, boolean gold, float alpha) {
        mc.getTextureManager().bindTexture(Ui.BADGES);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, alpha);
        float u = gold ? 8 : 0;
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.addVertexWithUV(x, y, 0.0D, u / 16.0F, 0.0D);
        t.addVertexWithUV(x, y + 8, 0.0D, u / 16.0F, 1.0D);
        t.addVertexWithUV(x + 8, y + 8, 0.0D, (u + 8) / 16.0F, 1.0D);
        t.addVertexWithUV(x + 8, y, 0.0D, (u + 8) / 16.0F, 0.0D);
        t.draw();
    }

    /** RendererLivingEntity.func_110813_b (canRenderName) for 1.7.10 players. */
    static boolean canRenderName(AbstractClientPlayer entity, EntityClientPlayerMP self, RenderManager rm) {
        return Minecraft.isGuiEnabled() && entity != rm.livingPlayer && !entity.isInvisibleToPlayer(self) && entity.riddenByEntity == null;
    }
}
