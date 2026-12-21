package gg.texturepacks.mod.social;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.gui.PacksScreen;
import gg.texturepacks.mod.gui.Screens;
import gg.texturepacks.mod.gui.Theme;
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
 * their pack for 300 ms shows a small card to the right of the crosshair (above the hotbar when the
 * window is too narrow), so it never covers the player: a dark panel with a 1 px gray border, the
 * pack's square icon, its title in white and "Press [B] to view" in gray with the key in white on a
 * vanilla-looking key box. B then opens that pack's page. Never with the HUD hidden (F1), never
 * over a screen, and off with the Look-at Card setting.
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
    private static final int GAP = 6;
    private static final int ICON = 16;
    private static final int PAD_X = 6;
    private static final int PAD_Y = 5;
    /** Card fill and border. */
    private static final int CARD_FILL = 0xE0101010;
    private static final int CARD_BORDER = 0xFF3F3F3F;
    /** Distance from the crosshair to the card's left edge. */
    private static final int CROSSHAIR_GAP = 14;
    /** Distance from the crosshair down to the card's top edge. */
    private static final int CROSSHAIR_BELOW = 12;
    /** The key box: 12 px tall, its text on the hint line's baseline. */
    private static final int KEY_H = 12;
    /** Title line to hint line. */
    private static final int HINT_DY = 14;
    /** The hotbar, hearts and armour rows the fallback place stays above. */
    private static final int HOTBAR_ROOM = 64;

    private static KeyMapping key;
    private static UUID target;
    private static long since;
    private static PresenceDtos.Pack pack;
    private static Component title;
    private static Component hint;
    private static String hintKey = "";
    private static boolean showHint = true;

    private static final String KEY_TOKEN = "\uE000PACKS_KEY\uE001";
    // The card's layout, prepared each tick so a frame only draws (no allocation)
    private static String keyLabel = "B";
    /** The hint split around the key name; {@code hintSplit} false draws {@link #hint} whole. */
    private static boolean hintSplit;
    private static String hintBefore = "";
    private static String hintAfter = "";
    private static int hintBeforeW;
    private static int keyCapW;
    private static int keyLabelW;
    private static int textW;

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
            String template = Component.translatable("packs.look.view", KEY_TOKEN).getString();
            int tokenIdx = template.indexOf(KEY_TOKEN);
            hintSplit = tokenIdx >= 0 && template.indexOf(KEY_TOKEN, tokenIdx + KEY_TOKEN.length()) < 0;
            if (hintSplit) {
                hintBefore = template.substring(0, tokenIdx);
                hintAfter = template.substring(tokenIdx + KEY_TOKEN.length());
            } else {
                hintBefore = "";
                hintAfter = "";
            }
        }
        // Key Hints off: the card shows the pack only.
        showHint = core.settings().keybindHint;
        layout(mc);
    }

    /** Sizes the card around the prepared hint split ("Press ", key cap, " to view"). */
    private static void layout(Minecraft mc) {
        keyLabel = hintKey.isEmpty() ? "B" : hintKey;
        keyLabelW = mc.font.width(keyLabel);
        keyCapW = Math.max(12, keyLabelW + 6);
        int hintW = 0;
        if (showHint && hintSplit) {
            hintBeforeW = mc.font.width(hintBefore);
            hintW = hintBeforeW + keyCapW + mc.font.width(hintAfter);
        } else if (showHint && hint != null) {
            hintW = mc.font.width(hint);
        }
        textW = Math.max(mc.font.width(title), hintW);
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

    /** Draws the card beside the crosshair: dark panel, square icon, white title, gray hint with a key box. */
    public static void render(Gfx g) {
        if (!showing()) return;
        Minecraft mc = Minecraft.getInstance();
        Textures.get().beginFrame();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int contentH = showHint ? HINT_DY + KEY_H - 2 : ICON;
        int boxW = PAD_X + ICON + GAP + textW + PAD_X;
        int boxH = contentH + 2 * PAD_Y;
        // Right of and just below the crosshair, as on 1.8.9: a player's name tag is always above
        // the point aimed at, so the card never covers it. Above the hotbar when that would leave
        // the window.
        int bx = sw / 2 + CROSSHAIR_GAP;
        int by = sh / 2 + CROSSHAIR_BELOW;
        if (bx + boxW > sw - 4 || by + boxH > sh - HOTBAR_ROOM) {
            bx = (sw - boxW) / 2;
            by = sh - HOTBAR_ROOM - boxH;
        }
        g.fill(bx, by, bx + boxW, by + boxH, CARD_FILL);
        g.outline(bx, by, boxW, boxH, CARD_BORDER);
        int ix = bx + PAD_X;
        int iy = by + (boxH - ICON) / 2;
        Ui.packIcon(g, pack.icon, PacksExecutors.PRIORITY_VISIBLE, ix, iy, ICON, System.currentTimeMillis());
        int tx = ix + ICON + GAP;
        if (!showHint) {
            g.text(title, tx, by + (boxH - 8) / 2, Theme.TEXT_PRIMARY, true);
            return;
        }
        g.text(title, tx, by + PAD_Y, Theme.TEXT_PRIMARY, true);
        // Every piece of the hint line shares this text top, so the baselines line up.
        int hy = by + PAD_Y + HINT_DY;
        if (!hintSplit) {
            g.text(hint, tx, hy, Theme.TEXT_SECONDARY, true);
            return;
        }
        int cx = tx;
        if (!hintBefore.isEmpty()) {
            g.text(hintBefore, cx, hy, Theme.TEXT_SECONDARY, true);
            cx += hintBeforeW;
        }
        // Vanilla-looking key: dark face in a lighter frame, the key name white with shadow
        int ky = hy - 2;
        g.fill(cx + 1, ky + 1, cx + keyCapW - 1, ky + KEY_H - 1, Theme.TAG);
        g.outline(cx, ky, keyCapW, KEY_H, CARD_BORDER);
        g.text(keyLabel, cx + (keyCapW - keyLabelW) / 2, hy, Theme.TEXT_PRIMARY, true);
        cx += keyCapW;
        if (!hintAfter.isEmpty()) g.text(hintAfter, cx, hy, Theme.TEXT_SECONDARY, true);
    }
}
