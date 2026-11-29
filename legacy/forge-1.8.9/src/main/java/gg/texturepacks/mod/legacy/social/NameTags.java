package gg.texturepacks.mod.legacy.social;

import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.legacy.gui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.Team;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import org.lwjgl.opengl.GL11;

/**
 * The Packs icon left of a Packs player's name tag on 1.8.9, without mixins: after vanilla drew
 * the label ({@code RenderLivingEvent.Specials.Post}), the same checks and transforms as
 * {@code RendererLivingEntity.renderName} and {@code Render.renderLivingLabel} are repeated and
 * the label's dark plate grows 10 px to the left with the 8 px icon in it (green, gold for Pack
 * Enthusiasts). The name itself stays where vanilla put it. Like the name, the icon has a faint
 * see-through pass and a solid pass; sneaking players get vanilla's sneaking label look.
 */
public final class NameTags {
    private static final float SCALE = 0.02666667F;

    @SubscribeEvent
    public void onSpecialsPost(RenderLivingEvent.Specials.Post<EntityLivingBase> event) {
        if (!(event.entity instanceof AbstractClientPlayer)) return;
        AbstractClientPlayer player = (AbstractClientPlayer) event.entity;
        Minecraft mc = Minecraft.getMinecraft();
        RenderManager rm = mc.getRenderManager();
        if (player == rm.livingPlayer || mc.thePlayer == null) return;
        PresenceDtos.User user = Presence.user(player.getUniqueID());
        if (user == null) return;
        if (!canRenderName(player, mc.thePlayer, rm)) return;
        double distSq = player.getDistanceSqToEntity(rm.livingPlayer);
        float range = player.isSneaking() ? RendererLivingEntity.NAME_TAG_RANGE_SNEAK : RendererLivingEntity.NAME_TAG_RANGE;
        if (distSq >= range * range) return;
        String name = player.getDisplayName().getFormattedText();
        FontRenderer font = mc.fontRendererObj;
        int half = font.getStringWidth(name) / 2;
        int dy = name.equals("deadmau5") ? -10 : 0;
        double y = event.y;
        GlStateManager.pushMatrix();
        if (player.isSneaking()) {
            GlStateManager.translate((float) event.x, (float) y + player.height + 0.5F, (float) event.z);
        } else {
            // RenderPlayer puts the below-name score line under the name when one is shown.
            if (distSq < 100.0D) {
                ScoreObjective objective = player.getWorldScoreboard().getObjectiveInDisplaySlot(2);
                if (objective != null) y += font.FONT_HEIGHT * 1.15F * SCALE;
            }
            GlStateManager.translate((float) event.x, (float) y + player.height + 0.5F, (float) event.z);
        }
        GL11.glNormal3f(0.0F, 1.0F, 0.0F);
        GlStateManager.rotate(-rm.playerViewY, 0.0F, 1.0F, 0.0F);
        GlStateManager.rotate(rm.playerViewX, 1.0F, 0.0F, 0.0F);
        GlStateManager.scale(-SCALE, -SCALE, SCALE);
        if (player.isSneaking()) GlStateManager.translate(0.0F, 9.374999F, 0.0F);
        GlStateManager.disableLighting();
        GlStateManager.depthMask(false);
        if (!player.isSneaking()) GlStateManager.disableDepth();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        int x0 = -half - 11;
        int x1 = -half - 1;
        // The plate, extended to the left (same colour as vanilla's: black at 25 %).
        GlStateManager.disableTexture2D();
        Tessellator t = Tessellator.getInstance();
        WorldRenderer w = t.getWorldRenderer();
        w.begin(7, DefaultVertexFormats.POSITION_COLOR);
        w.pos(x0, -1 + dy, 0.0D).color(0.0F, 0.0F, 0.0F, 0.25F).endVertex();
        w.pos(x0, 8 + dy, 0.0D).color(0.0F, 0.0F, 0.0F, 0.25F).endVertex();
        w.pos(x1, 8 + dy, 0.0D).color(0.0F, 0.0F, 0.0F, 0.25F).endVertex();
        w.pos(x1, -1 + dy, 0.0D).color(0.0F, 0.0F, 0.0F, 0.25F).endVertex();
        t.draw();
        GlStateManager.enableTexture2D();
        boolean gold = user.isEnthusiast();
        if (player.isSneaking()) {
            icon(mc, x0 + 1, dy, gold, 0.125F);
        } else {
            icon(mc, x0 + 1, dy, gold, 0.125F);
            GlStateManager.enableDepth();
            GlStateManager.depthMask(true);
            icon(mc, x0 + 1, dy, gold, 1.0F);
        }
        GlStateManager.enableDepth();
        GlStateManager.depthMask(true);
        GlStateManager.enableLighting();
        GlStateManager.disableBlend();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.popMatrix();
    }

    private static void icon(Minecraft mc, int x, int y, boolean gold, float alpha) {
        mc.getTextureManager().bindTexture(Ui.BADGES);
        GlStateManager.color(1.0F, 1.0F, 1.0F, alpha);
        float u = gold ? 8 : 0;
        Tessellator t = Tessellator.getInstance();
        WorldRenderer w = t.getWorldRenderer();
        w.begin(7, DefaultVertexFormats.POSITION_TEX);
        w.pos(x, y, 0.0D).tex(u / 16.0F, 0.0D).endVertex();
        w.pos(x, y + 8, 0.0D).tex(u / 16.0F, 1.0D).endVertex();
        w.pos(x + 8, y + 8, 0.0D).tex((u + 8) / 16.0F, 1.0D).endVertex();
        w.pos(x + 8, y, 0.0D).tex((u + 8) / 16.0F, 0.0D).endVertex();
        t.draw();
    }

    /** RendererLivingEntity.canRenderName for players, repeated (it is protected). */
    static boolean canRenderName(AbstractClientPlayer entity, EntityPlayerSP self, RenderManager rm) {
        Team team = entity.getTeam();
        Team own = self.getTeam();
        if (team != null) {
            Team.EnumVisible v = team.getNameTagVisibility();
            switch (v) {
                case ALWAYS:
                    return true;
                case NEVER:
                    return false;
                case HIDE_FOR_OTHER_TEAMS:
                    return own == null || team.isSameTeam(own);
                case HIDE_FOR_OWN_TEAM:
                    return own == null || !team.isSameTeam(own);
                default:
                    return true;
            }
        }
        return Minecraft.isGuiEnabled() && entity != rm.livingPlayer && !entity.isInvisibleToPlayer(self) && entity.riddenByEntity == null;
    }
}
