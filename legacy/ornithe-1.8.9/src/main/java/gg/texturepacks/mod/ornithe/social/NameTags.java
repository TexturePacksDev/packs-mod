package gg.texturepacks.mod.ornithe.social;

import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.ornithe.gui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.scoreboard.team.AbstractTeam;
import org.lwjgl.opengl.GL11;

/** Draws the blue/gold Packs icon to the left of a Packs player's name tag (coexists with PolyNametag & TierTag). */
public final class NameTags {
    private static final float SCALE = 0.02666667F;
    private static final float NAME_TAG_RANGE = 64.0F;
    private static final float NAME_TAG_RANGE_SNEAK = 32.0F;

    private NameTags() {
    }

    public static void render(LivingEntity entity, double x, double yIn, double z) {
        if (!(entity instanceof ClientPlayerEntity)) return;
        ClientPlayerEntity player = (ClientPlayerEntity) entity;
        Minecraft mc = Minecraft.getInstance();
        EntityRenderDispatcher rm = mc.getEntityRenderDispatcher();
        if (player == rm.camera || mc.player == null) return;
        PresenceDtos.User user = Presence.user(player.getUuid());
        if (user == null) return;
        if (!canRenderName(player, mc.player, rm)) return;
        double distSq = player.squaredDistanceTo(rm.camera);
        float range = player.isSneaking() ? NAME_TAG_RANGE_SNEAK : NAME_TAG_RANGE;
        if (distSq >= range * range) return;
        String name = player.getDisplayName().getFormattedString();
        TextRenderer font = mc.textRenderer;
        int half = font.getWidth(name) / 2;
        int dy = name.equals("deadmau5") ? -10 : 0;
        double y = yIn;
        GlStateManager.pushMatrix();
        if (player.isSneaking()) {
            GlStateManager.translatef((float) x, (float) y + player.height + 0.5F, (float) z);
        } else {
            if (distSq < 100.0D) {
                ScoreboardObjective objective = player.getScoreboard().getDisplayObjective(2);
                if (objective != null) y += font.fontHeight * 1.15F * SCALE;
            }
            GlStateManager.translatef((float) x, (float) y + player.height + 0.5F, (float) z);
        }
        GL11.glNormal3f(0.0F, 1.0F, 0.0F);
        GlStateManager.rotatef(-rm.cameraYaw, 0.0F, 1.0F, 0.0F);
        GlStateManager.rotatef(rm.cameraPitch, 1.0F, 0.0F, 0.0F);
        GlStateManager.scalef(-SCALE, -SCALE, SCALE);
        if (player.isSneaking()) GlStateManager.translatef(0.0F, 9.374999F, 0.0F);
        GlStateManager.disableLighting();
        GlStateManager.depthMask(false);
        if (!player.isSneaking()) GlStateManager.disableDepthTest();
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(770, 771, 1, 0);
        int x0 = -half - 11;
        int x1 = -half - 1;
        GlStateManager.disableTexture();
        Tesselator t = Tesselator.getInstance();
        BufferBuilder w = t.getBuffer();
        w.begin(7, DefaultVertexFormat.POSITION_COLOR);
        w.vertex(x0, -1 + dy, 0.0D).color(0.0F, 0.0F, 0.0F, 0.25F).nextVertex();
        w.vertex(x0, 8 + dy, 0.0D).color(0.0F, 0.0F, 0.0F, 0.25F).nextVertex();
        w.vertex(x1, 8 + dy, 0.0D).color(0.0F, 0.0F, 0.0F, 0.25F).nextVertex();
        w.vertex(x1, -1 + dy, 0.0D).color(0.0F, 0.0F, 0.0F, 0.25F).nextVertex();
        t.end();
        GlStateManager.enableTexture();
        boolean gold = user.isEnthusiast();
        if (player.isSneaking()) {
            icon(mc, x0 + 1, dy, gold, 0.125F);
        } else {
            icon(mc, x0 + 1, dy, gold, 0.125F);
            GlStateManager.enableDepthTest();
            GlStateManager.depthMask(true);
            icon(mc, x0 + 1, dy, gold, 1.0F);
        }
        GlStateManager.enableDepthTest();
        GlStateManager.depthMask(true);
        GlStateManager.enableLighting();
        GlStateManager.disableBlend();
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.popMatrix();
    }

    private static void icon(Minecraft mc, int x, int y, boolean gold, float alpha) {
        mc.getTextureManager().bind(Ui.BADGES);
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, alpha);
        float u = gold ? 8 : 0;
        Tesselator t = Tesselator.getInstance();
        BufferBuilder w = t.getBuffer();
        w.begin(7, DefaultVertexFormat.POSITION_TEX);
        w.vertex(x, y, 0.0D).texture(u / 16.0F, 0.0D).nextVertex();
        w.vertex(x, y + 8, 0.0D).texture(u / 16.0F, 1.0D).nextVertex();
        w.vertex(x + 8, y + 8, 0.0D).texture((u + 8) / 16.0F, 1.0D).nextVertex();
        w.vertex(x + 8, y, 0.0D).texture((u + 8) / 16.0F, 0.0D).nextVertex();
        t.end();
    }

    static boolean canRenderName(ClientPlayerEntity entity, LocalClientPlayerEntity self, EntityRenderDispatcher rm) {
        AbstractTeam team = entity.getScoreboardTeam();
        AbstractTeam own = self.getScoreboardTeam();
        if (team != null) {
            AbstractTeam.Visibility v = team.getNameTagVisibility();
            switch (v) {
                case ALWAYS:
                    return true;
                case NEVER:
                    return false;
                case HIDE_FOR_OTHER_TEAMS:
                    return own == null || team.isAlliedTo(own);
                case HIDE_FOR_OWN_TEAM:
                    return own == null || !team.isAlliedTo(own);
                default:
                    return true;
            }
        }
        return Minecraft.isDisplayGui() && entity != rm.camera && !entity.isInvisibleTo(self) && entity.rider == null;
    }
}
