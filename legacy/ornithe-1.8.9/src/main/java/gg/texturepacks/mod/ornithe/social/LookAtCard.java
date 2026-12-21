package gg.texturepacks.mod.ornithe.social;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.gui.PackScreen;
import gg.texturepacks.mod.ornithe.gui.Tex;
import gg.texturepacks.mod.ornithe.gui.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.options.GameOptions;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.AxeItem;
import net.minecraft.item.BowItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.SwordItem;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.HitResult;

/** Look-at card shown under the crosshair after 300 ms when aiming at a Packs player (suppressed during PvP). */
public final class LookAtCard {
    private static final double RANGE = 32.0D;
    private static final long DWELL_MS = 300L;
    static final long COMBAT_MS = 5000L;
    static final double MIN_DISTANCE = 6.0D;
    private static final int COMBAT_TICKS = 100;

    private static long lastCombat;
    private static String suppressed;

    private static KeyBinding key;
    private static PlayerEntity target;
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

    public static void clearCombat() {
        lastCombat = 0;
    }

    public static void tick(Minecraft mc) {
        PacksCore core = OrnitheClient.coreOrNull();
        if (core == null || mc.world == null || mc.player == null || !core.settings().lookAtCard || !core.settings().showIconsOnOthers) {
            reset();
            return;
        }
        if (mc.world.players.size() < 2) {
            reset();
            return;
        }
        suppressed = combat(mc);
        PlayerEntity hit = suppressed == null ? pick(mc) : null;
        if (hit != null && hit.distanceTo(mc.player) < MIN_DISTANCE) {
            suppressed = "close";
            hit = null;
        }
        if (hit != target) {
            target = hit;
            since = System.currentTimeMillis();
            showing = null;
        }
        if (target == null) return;
        PresenceDtos.User u = Presence.user(target.getUuid());
        if (u == null || u.pack == null || !ModCard.isValidSlug(u.pack.slug)) {
            showing = null;
            return;
        }
        showing = System.currentTimeMillis() - since >= DWELL_MS ? u.pack : null;
    }

    private static String combat(Minecraft mc) {
        LocalClientPlayerEntity me = mc.player;
        long now = System.currentTimeMillis();
        boolean aimingAtEntity = mc.crosshairTarget != null && mc.crosshairTarget.type == HitResult.Type.ENTITY;
        boolean attacking = aimingAtEntity && (me.armSwinging || mc.options.attackKey.isPressed());
        boolean attackedRecently = me.getLastAttackedMob() != null && me.ticks - me.getLastAttackTime() < COMBAT_TICKS;
        if (attacking || attackedRecently || me.damagedTimer > 0) lastCombat = now;
        if (lastCombat > 0 && now - lastCombat < COMBAT_MS) return "combat";
        if (me.isSprinting()) return "sprinting";
        if (me.hasItemInUse()) return "using";
        ItemStack held = me.getItemInHand();
        Item item = held == null ? null : held.getItem();
        if (item instanceof SwordItem || item instanceof BowItem || item instanceof AxeItem) return "weapon";
        return null;
    }

    public static String suppressed() {
        return suppressed;
    }

    private static PlayerEntity pick(Minecraft mc) {
        Entity view = mc.getCamera();
        if (view == null) return null;
        Vec3d eyes = view.getEyePosition(1.0F);
        Vec3d look = view.getRotationVector(1.0F);
        Vec3d end = eyes.add(look.x * RANGE, look.y * RANGE, look.z * RANGE);
        double limit = RANGE;
        HitResult block = mc.world.rayTrace(eyes, end, false, true, false);
        if (block != null && block.facePos != null) limit = eyes.distanceTo(block.facePos);
        PlayerEntity best = null;
        double bestDist = limit;
        for (PlayerEntity p : mc.world.players) {
            if (p == view || p.isSpectator() || p.isInvisibleTo(mc.player)) continue;
            if (p.squaredDistanceTo(view) > RANGE * RANGE) continue;
            Box box = p.getShape().expanded(0.1D, 0.1D, 0.1D);
            HitResult m = box.clip(eyes, end);
            if (m == null || m.facePos == null) continue;
            double d = eyes.distanceTo(m.facePos);
            if (d < bestDist) {
                bestDist = d;
                best = p;
            }
        }
        return best;
    }

    public static boolean showing() {
        return showing != null;
    }

    public static boolean openIfShowing(Minecraft mc) {
        if (showing == null || mc.options.hideGui || mc.options.debugEnabled) return false;
        ModCard card = new ModCard();
        card.slug = showing.slug;
        card.title = showing.title;
        card.icon = showing.icon;
        card.normalize();
        mc.openScreen(new PackScreen(null, card));
        return true;
    }

    private static int hintKeyCode = Integer.MIN_VALUE;
    private static String hintLanguage;
    private static String hintCached;
    private static int hintWidth;
    private static PresenceDtos.Pack titleOf;
    private static String title = "";
    private static int titleWidth;

    private static String hint() {
        int code = key == null ? 0 : key.getKeyCode();
        if (code == 0) return null;
        String language = Minecraft.getInstance().options.language;
        if (hintCached == null || code != hintKeyCode
                || !(language == null ? hintLanguage == null : language.equals(hintLanguage))) {
            hintKeyCode = code;
            hintLanguage = language;
            hintCached = Ui.tr("packs.look.view", GameOptions.getKeyName(code));
            hintWidth = Ui.width(hintCached);
        }
        return hintCached;
    }

    public static void render(Window sr) {
        Minecraft mc = Minecraft.getInstance();
        if (showing == null || mc.screen != null || mc.options.hideGui || mc.options.debugEnabled) return;
        PacksCore core = OrnitheClient.coreOrNull();
        if (showing != titleOf) {
            titleOf = showing;
            title = Ui.trim(showing.title == null ? showing.slug : showing.title, 160);
            titleWidth = Ui.width(title);
        }
        String hintText = core == null || core.settings().keybindHint ? hint() : null;
        boolean hint = hintText != null;
        int pad = 4;
        int iconSize = 16;
        int textW = Math.max(titleWidth, hintText == null ? 0 : hintWidth);
        int w = pad + iconSize + 4 + textW + pad + 2;
        int h = hint ? 30 : 24;
        int x = sr.getWidth() / 2 - w / 2;
        int y = sr.getHeight() / 2 + 12;
        GlStateManager.disableDepthTest();
        GuiElement.fill(x, y, x + w, y + h, Ui.MODAL);
        Ui.outline(x, y, w, h, Ui.MODAL_BORDER);
        int ix = x + pad;
        int iy = y + (h - iconSize) / 2;
        Tex.Image icon = Tex.get().image(showing.icon, false);
        if (!Tex.get().draw(icon, ix, iy, iconSize, iconSize)) {
            Ui.image(Ui.UNKNOWN_PACK, ix, iy, iconSize, iconSize, 64, 64, 1f);
        }
        int tx = ix + iconSize + 4;
        if (hint) {
            Ui.text(title, tx, y + 6, Ui.WHITE);
            Ui.text(hintText, tx, y + 17, Ui.GREY);
        } else {
            Ui.text(title, tx, y + (h - 8) / 2, Ui.WHITE);
        }
        GlStateManager.enableDepthTest();
        GlStateManager.color4f(1f, 1f, 1f, 1f);
    }
}
