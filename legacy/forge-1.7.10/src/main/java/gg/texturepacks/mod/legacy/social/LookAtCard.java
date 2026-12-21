package gg.texturepacks.mod.legacy.social;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.gui.PackScreen;
import gg.texturepacks.mod.legacy.gui.Tex;
import gg.texturepacks.mod.legacy.gui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import org.lwjgl.opengl.GL11;

/**
 * Looking at a Packs player who shares a pack shows a small vanilla tooltip panel under the
 * crosshair after 300 ms: the pack icon, its title and "Press B to view"; B then opens that pack's
 * page. Never with F1, never over a screen, never with Look-at Card or Icons on Players off.
 * <p>
 * Never in a fight either: no card for 5 s after attacking or taking damage, while sprinting,
 * while using an item (eating, blocking, drawing a bow), while holding a sword, bow or axe, and
 * for players closer than 6 blocks. The 300 ms wait starts again after any of these.
 */
public final class LookAtCard {
    private static final double RANGE = 32.0D;
    private static final long DWELL_MS = 300L;
    /** No card this long after attacking or taking damage. */
    static final long COMBAT_MS = 5000L;
    /** No card for players closer than this (blocks). */
    static final double MIN_DISTANCE = 6.0D;
    /** Ticks a player's last attack counts as recent (5 s at 20 ticks a second). */
    private static final int COMBAT_TICKS = 100;

    private static long lastCombat;
    /** Why the card is held back right now ("combat", "sprinting", "using", "weapon", "close"), or null. */
    private static String suppressed;

    private static KeyBinding key;
    private static EntityPlayer target;
    private static long since;
    private static PresenceDtos.Pack showing;

    private LookAtCard() {
    }

    public static void init(KeyBinding openKey) {
        key = openKey;
    }

    public static void reset() {
        target = null;
        showing = null;
        suppressed = null;
    }

    /** Forgets the last fight (world change, smoke walk). */
    public static void clearCombat() {
        lastCombat = 0;
    }

    /** Once per client tick: who is under the crosshair (a ray against nearby players and blocks). */
    public static void tick(Minecraft mc) {
        PacksCore core = LegacyClient.coreOrNull();
        if (core == null || mc.theWorld == null || mc.thePlayer == null || !core.settings().lookAtCard || !core.settings().showIconsOnOthers) {
            reset();
            return;
        }
        if (mc.theWorld.playerEntities.size() < 2) {
            // Nobody else around (singleplayer, an empty server): no ray, no player loop.
            reset();
            return;
        }
        suppressed = combat(mc);
        EntityPlayer hit = suppressed == null ? pick(mc) : null;
        if (hit != null && hit.getDistanceToEntity(mc.thePlayer) < MIN_DISTANCE) {
            suppressed = "close";
            hit = null;
        }
        if (hit != target) {
            target = hit;
            since = System.currentTimeMillis();
            showing = null;
        }
        if (target == null) return;
        PresenceDtos.User u = Presence.user(target.getUniqueID());
        if (u == null || u.pack == null || !ModCard.isValidSlug(u.pack.slug)) {
            showing = null;
            return;
        }
        showing = System.currentTimeMillis() - since >= DWELL_MS ? u.pack : null;
    }

    /** Why the player is fighting right now (the card stays away), or null. */
    private static String combat(Minecraft mc) {
        EntityClientPlayerMP me = mc.thePlayer;
        long now = System.currentTimeMillis();
        boolean aimingAtEntity = mc.objectMouseOver != null && mc.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.ENTITY;
        boolean attacking = aimingAtEntity && (me.isSwingInProgress || mc.gameSettings.keyBindAttack.getIsKeyPressed());
        boolean attackedRecently = me.getLastAttacker() != null && me.ticksExisted - me.getLastAttackerTime() < COMBAT_TICKS;
        if (attacking || attackedRecently || me.hurtTime > 0) lastCombat = now;
        if (lastCombat > 0 && now - lastCombat < COMBAT_MS) return "combat";
        if (me.isSprinting()) return "sprinting";
        if (me.isUsingItem()) return "using";
        ItemStack held = me.getHeldItem();
        Item item = held == null ? null : held.getItem();
        if (item instanceof ItemSword || item instanceof ItemBow || item instanceof ItemAxe) return "weapon";
        return null;
    }

    /** Why the card is held back now, or null (smoke checks). */
    public static String suppressed() {
        return suppressed;
    }

    /** The fight check alone, right now (smoke checks of states the next tick would undo, like sprinting). */
    public static String combatForSmoke(Minecraft mc) {
        return combat(mc);
    }

    private static EntityPlayer pick(Minecraft mc) {
        EntityLivingBase view = mc.renderViewEntity;
        if (view == null) return null;
        // On 1.7.10 client, EntityPlayer.getPosition(1.0F) returns eye coordinates (posY already includes 1.62).
        Vec3 eyes = view.getPosition(1.0F);
        Vec3 look = view.getLook(1.0F);
        Vec3 end = eyes.addVector(look.xCoord * RANGE, look.yCoord * RANGE, look.zCoord * RANGE);
        double limit = RANGE;
        // World.func_147447_a mutates its first Vec3 argument in place on 1.7.10: pass a fresh copy.
        Vec3 rayStart = Vec3.createVectorHelper(eyes.xCoord, eyes.yCoord, eyes.zCoord);
        MovingObjectPosition block = mc.theWorld.func_147447_a(rayStart, end, false, true, false);
        if (block != null && block.hitVec != null) limit = eyes.distanceTo(block.hitVec);
        EntityPlayer best = null;
        double bestDist = limit;
        for (Object o : mc.theWorld.playerEntities) {
            if (!(o instanceof EntityPlayer)) continue;
            EntityPlayer p = (EntityPlayer) o;
            if (p == view || p.isInvisibleToPlayer(mc.thePlayer)) continue;
            if (p.getDistanceSqToEntity(view) > RANGE * RANGE) continue;
            AxisAlignedBB box = p.boundingBox.expand(0.1D, 0.1D, 0.1D);
            MovingObjectPosition m = box.calculateIntercept(eyes, end);
            if (m == null || m.hitVec == null) continue;
            double d = eyes.distanceTo(m.hitVec);
            if (d < bestDist) {
                bestDist = d;
                best = p;
            }
        }
        return best;
    }

    /** True when a card is up (B opens its pack). */
    public static boolean showing() {
        return showing != null;
    }

    /** B pressed in game: opens the shown pack's page. */
    public static boolean openIfShowing(Minecraft mc) {
        if (showing == null || mc.gameSettings.hideGUI || mc.gameSettings.showDebugInfo) return false;
        ModCard card = new ModCard();
        card.slug = showing.slug;
        card.title = showing.title;
        card.icon = showing.icon;
        card.normalize();
        mc.displayGuiScreen(new PackScreen(null, card));
        return true;
    }

    private static int hintKeyCode = Integer.MIN_VALUE;
    private static String hintLanguage;
    private static String hintCached;
    private static int hintWidth;
    /** The shown pack's title, cut once per pack. */
    private static PresenceDtos.Pack titleOf;
    private static String title = "";
    private static int titleWidth;

    /**
     * "Press B to view" with the key's display name, made again only when the binding or the
     * language changes. GameSettings.getKeyDisplayString handles mouse bindings (stored as
     * button - 100, negative), which LWJGL's Keyboard.getKeyName cannot (it indexes an array).
     */
    private static String hint() {
        int code = key == null ? 0 : key.getKeyCode();
        if (code == 0) return null; // the Packs key is not bound: no "Press NONE"
        String language = Minecraft.getMinecraft().gameSettings.language;
        boolean langChanged = language == null ? hintLanguage != null : !language.equals(hintLanguage);
        if (hintCached == null || code != hintKeyCode || langChanged) {
            hintKeyCode = code;
            hintLanguage = language;
            hintCached = Ui.tr("packs.look.view", GameSettings.getKeyDisplayString(code));
            hintWidth = Ui.width(hintCached);
        }
        return hintCached;
    }

    /** The card's key hint as drawn now (smoke checks). */
    public static String hintText() {
        return hint();
    }

    /** HUD, after everything else (RenderGameOverlayEvent.Post ALL). */
    public static void render(ScaledResolution sr) {
        Minecraft mc = Minecraft.getMinecraft();
        if (showing == null || mc.currentScreen != null || mc.gameSettings.hideGUI || mc.gameSettings.showDebugInfo) return;
        PacksCore core = LegacyClient.coreOrNull();
        if (showing != titleOf) {
            titleOf = showing;
            title = Ui.trim(showing.title == null ? showing.slug : showing.title, 160);
            titleWidth = Ui.width(title);
        }
        String hintText = core == null || core.settings().keybindHint ? hint() : null;
        boolean hint = hintText != null;
        int padX = 8;
        int padY = 5;
        int iconSize = 16;
        int textW = Math.max(titleWidth, hintText == null ? 0 : hintWidth);
        int w = padX + iconSize + 6 + textW + padX;
        int h = (hint ? 19 : iconSize) + 2 * padY;
        int x = sr.getScaledWidth() / 2 - w / 2;
        int y = sr.getScaledHeight() / 2 + 14;
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        // The popup panel: flat dark gray, a 1 px gray border, square corners.
        Ui.modal(x, y, w, h);
        int ix = x + padX;
        int iy = y + (h - iconSize) / 2;
        Tex.Image icon = Tex.get().image(showing.icon, false);
        if (!Tex.get().draw(icon, ix, iy, iconSize, iconSize)) Ui.image(Ui.UNKNOWN_PACK, ix, iy, iconSize, iconSize, 64, 64, 1f);
        int tx = ix + iconSize + 6;
        if (hint) {
            Ui.text(title, tx, y + padY, Ui.WHITE);
            Ui.text(hintText, tx, y + padY + 11, Ui.GREY);
        } else {
            Ui.text(title, tx, y + (h - 8) / 2, Ui.WHITE);
        }
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glColor4f(1f, 1f, 1f, 1f);
    }
}
