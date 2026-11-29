package gg.texturepacks.mod.social;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.gui.Colors;
import gg.texturepacks.mod.gui.PacksScreen;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Mc;
import gg.texturepacks.mod.gui.pack.PackScreen;
import gg.texturepacks.mod.gui.tex.Textures;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;
import java.util.UUID;

/**
 * The look-at card (SPEC section 4, "Social"): resting the crosshair on a Packs player who shares
 * their pack for 300 ms shows a small card under the crosshair in vanilla's tooltip style: the
 * pack's icon, its title and "Press B to view". B then opens that pack's page. Never with the HUD
 * hidden (F1), never over a screen, and off with the Look-at Card setting.
 * <p>
 * It stays out of fights (most of the catalog is PvP packs, and in a fight you aim at the other
 * player all the time): hidden for 5 s after attacking or taking damage, while sprinting or using
 * an item, while holding a sword, axe, spear, bow, crossbow, trident or mace, and for players
 * closer than 6 blocks.
 * <p>
 * The target is found once per tick (a ray against the few players around, then one block check);
 * a frame only draws the prepared card.
 */
public final class LookAtCard {
    public static final long DWELL_MS = 300L;
    /** After attacking or taking damage the card stays hidden this long. */
    public static final long COMBAT_HIDE_MS = 5_000L;
    /** Players closer than this are fight range, never card range. */
    public static final double MIN_DISTANCE = 6.0;
    private static final double RANGE = 32.0;
    /** Until when the card stays hidden after a hit (System.currentTimeMillis). */
    private static long combatUntil;
    /** Why the card is hidden right now (tests), or null. */
    private static String hiddenBy;
    private static final int GAP = 4;
    private static final int ICON = 16;

    private static KeyMapping key;
    private static UUID target;
    private static long since;
    private static PresenceDtos.Pack pack;
    private static Component title;
    private static Component hint;
    private static String hintKey = "";
    private static int width;
    private static boolean showHint = true;

    private LookAtCard() {
    }

    public static void init(KeyMapping openKey) {
        key = openKey;
    }

    public static void reset() {
        target = null;
        pack = null;
        title = null;
    }

    /** Every client tick: who is under the crosshair, and their shared pack. */
    public static void tick(Minecraft mc) {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null || gg.texturepacks.mod.safety.Hooks.off() || !core.settings().lookAtCard || !core.settings().showIconsOnOthers || mc.level == null || mc.player == null) {
            hiddenBy = null;
            reset();
            return;
        }
        hiddenBy = fighting(mc);
        if (hiddenBy != null) {
            reset();
            return;
        }
        Player looked = lookedAt(mc);
        if (looked != null && mc.getCameraEntity() != null && looked.distanceTo(mc.getCameraEntity()) < MIN_DISTANCE) {
            hiddenBy = "close";
            reset();
            return;
        }
        PresenceDtos.User user = looked == null ? null : core.presence().get(looked.getUUID());
        PresenceDtos.Pack shared = user == null ? null : user.pack;
        if (shared == null || !ModCard.isValidSlug(shared.slug)) {
            reset();
            return;
        }
        if (!looked.getUUID().equals(target)) {
            target = looked.getUUID();
            since = System.currentTimeMillis();
        }
        if (pack != shared) {
            pack = shared;
            String t = shared.title == null || shared.title.isEmpty() ? shared.slug : shared.title;
            title = Component.literal(Ui.trim(mc.font, t, 160));
        }
        Component keyName = key == null ? Component.literal("B") : key.getTranslatedKeyMessage();
        if (hint == null || !keyName.getString().equals(hintKey)) {
            hintKey = keyName.getString();
            hint = Component.translatable("packs.look.view", keyName);
        }
        // Key Hints off: the card shows the pack only.
        showHint = core.settings().keybindHint;
        width = ICON + GAP + Math.max(mc.font.width(title), showHint ? mc.font.width(hint) : 0);
    }

    /** The local player attacked something (the loaders' attack events): no card for 5 s. */
    public static void noteAttack() {
        combatUntil = System.currentTimeMillis() + COMBAT_HIDE_MS;
    }

    /** Why the card must stay away now (a fight), or null. */
    private static String fighting(Minecraft mc) {
        net.minecraft.client.player.LocalPlayer me = mc.player;
        long now = System.currentTimeMillis();
        if (me.hurtTime > 0) combatUntil = now + COMBAT_HIDE_MS;
        // A swing at a player or into the air (a miss in a fight); breaking blocks does not count.
        if (mc.options.keyAttack.isDown() && (mc.hitResult == null || mc.hitResult.getType() != HitResult.Type.BLOCK)) {
            combatUntil = now + COMBAT_HIDE_MS;
        }
        if (now < combatUntil) return "combat";
        if (me.isSprinting()) return "sprinting";
        if (me.isUsingItem()) return "using";
        if (isWeapon(me.getMainHandItem()) || isWeapon(me.getOffhandItem())) return "weapon";
        return null;
    }

    /** Swords, axes, spears, bows, crossbows, tridents and maces (tags, so modded weapons count too). */
    static boolean isWeapon(net.minecraft.world.item.ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        if (stack.is(net.minecraft.tags.ItemTags.SWORDS) || stack.is(net.minecraft.tags.ItemTags.AXES)) return true;
        if (Mc.isSpear(stack)) return true;
        return stack.is(net.minecraft.world.item.Items.BOW) || stack.is(net.minecraft.world.item.Items.CROSSBOW)
                || stack.is(net.minecraft.world.item.Items.TRIDENT) || stack.is(net.minecraft.world.item.Items.MACE);
    }

    /** Why the card is hidden by the fight rules right now: combat, sprinting, using, weapon, close; null otherwise (tests). */
    public static String hiddenBy() {
        return hiddenBy;
    }

    /** Ends the after-hit pause (tests). */
    public static void clearCombat() {
        combatUntil = 0;
    }

    /** The nearest other player within 32 blocks whose box the view ray hits, with nothing solid between. */
    private static Player lookedAt(Minecraft mc) {
        net.minecraft.world.entity.Entity camera = mc.getCameraEntity();
        if (camera == null) return null;
        Vec3 eye = camera.getEyePosition(1f);
        Vec3 end = eye.add(camera.getViewVector(1f).scale(RANGE));
        Player best = null;
        double bestDist = Double.MAX_VALUE;
        Vec3 bestHit = null;
        for (Player p : mc.level.players()) {
            if (p == camera || p == mc.player || p.isSpectator() || p.isInvisibleTo(mc.player)) continue;
            if (p.distanceToSqr(eye) > RANGE * RANGE) continue;
            AABB box = p.getBoundingBox().inflate(0.1);
            Optional<Vec3> hit = box.clip(eye, end);
            if (!hit.isPresent()) continue;
            double d = hit.get().distanceToSqr(eye);
            if (d < bestDist) {
                bestDist = d;
                best = p;
                bestHit = hit.get();
            }
        }
        if (best == null) return null;
        HitResult block = mc.level.clip(new ClipContext(eye, bestHit, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, camera));
        if (block.getType() != HitResult.Type.MISS && block.getLocation().distanceToSqr(eye) < bestDist - 0.01) return null;
        return best;
    }

    /** True while the card is on screen. */
    public static boolean showing() {
        Minecraft mc = Minecraft.getInstance();
        return target != null && pack != null && title != null && !Mc.hudHidden(mc) && Screens.current(mc) == null
                && System.currentTimeMillis() - since >= DWELL_MS;
    }

    /** The slug the card shows (tests), or null. */
    public static String shownSlug() {
        return showing() ? pack.slug : null;
    }

    /** Key B while the card shows: that pack's page (Back returns to the game). */
    public static boolean openIfShowing(Minecraft mc) {
        if (!showing()) return false;
        ModCard card = new ModCard();
        card.slug = pack.slug;
        card.title = pack.title == null || pack.title.isEmpty() ? pack.slug : pack.title;
        card.icon = pack.icon;
        card.ver = "";
        PacksScreen root = new PacksScreen(null);
        Screens.set(mc, new PackScreen(root, null, card));
        return true;
    }

    /** Draws the card under the crosshair (HUD layer, after the crosshair). */
    public static void render(Gfx g) {
        if (!showing()) return;
        Minecraft mc = Minecraft.getInstance();
        // No Packs screen is open (the card hides then), so the HUD drives the texture uploads.
        Textures.get().beginFrame();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int h = showHint ? 18 : ICON;
        int x = (sw - width) / 2;
        int y = sh / 2 + 16;
        g.tooltipBackground(x, y, width, h);
        Ui.packIcon(g, pack.icon, PacksExecutors.PRIORITY_VISIBLE, x, y + (h - ICON) / 2, ICON, System.currentTimeMillis());
        if (showHint) {
            g.text(title, x + ICON + GAP, y, Colors.TEXT, true);
            g.text(hint, x + ICON + GAP, y + 10, Colors.SECONDARY, true);
        } else {
            g.text(title, x + ICON + GAP, y + 4, Colors.TEXT, true);
        }
    }
}
