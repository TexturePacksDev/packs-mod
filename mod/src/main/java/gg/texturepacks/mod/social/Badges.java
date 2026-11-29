package gg.texturepacks.mod.social;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.gui.compat.Mc;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The Packs icon in front of a player's name, in the name tag and the tab list (SPEC section 4,
 * "Social"). The icon is a glyph of our own bitmap font ({@code assets/packs/font/icons.json},
 * private use code points), so it is plain text: it composes with teams, other mods' name changes
 * and resource packs, and the game draws it like any letter. Green for Packs players, gold for
 * Pack Enthusiasts.
 * <p>
 * Called from the render thread for every visible name each frame: a map read and, when the name
 * and tier are the same as last time, the same component as last time (no allocation).
 */
public final class Badges {
    /** Private use code points of {@code assets/packs/font/icons.json}. */
    public static final String MEMBER_GLYPH = "\uE000";
    public static final String ENTHUSIAST_GLYPH = "\uE001";
    /** A 2 px space of the same font: icon to name is 3 px, closer than a word space (4 px plus 1). */
    private static final String GAP = "\uE002";

    private static final int NONE = 0;
    private static final int MEMBER = 1;
    private static final int ENTHUSIAST = 2;
    private static final int MAX_CACHED = 512;

    private static final Style ICON_STYLE = Mc.iconStyle(Identifier.fromNamespaceAndPath("packs", "icons"));
    public static final Component MEMBER_ICON = Component.literal(MEMBER_GLYPH).withStyle(ICON_STYLE);
    public static final Component ENTHUSIAST_ICON = Component.literal(ENTHUSIAST_GLYPH).withStyle(ICON_STYLE);
    private static final Component MEMBER_PREFIX = Component.literal(MEMBER_GLYPH + GAP).withStyle(ICON_STYLE);
    private static final Component ENTHUSIAST_PREFIX = Component.literal(ENTHUSIAST_GLYPH + GAP).withStyle(ICON_STYLE);

    private static final class Cached {
        final Component source;
        final int tier;
        final Component result;

        Cached(Component source, int tier, Component result) {
            this.source = source;
            this.tier = tier;
            this.result = result;
        }
    }

    private static final Map<UUID, Cached> cache = new HashMap<UUID, Cached>();

    private Badges() {
    }

    /** The icon for a presence answer (gold for Enthusiasts). */
    public static Component icon(PresenceDtos.User user) {
        return user != null && user.isEnthusiast() ? ENTHUSIAST_ICON : MEMBER_ICON;
    }

    /** A name tag: the icon and a space before the name of a Packs player, else null (unchanged). */
    public static Component nameTag(Entity entity, Component name) {
        if (!(entity instanceof Player)) return null;
        return decorate(entity.getUUID(), name);
    }

    /**
     * A tab list name: the icon and a space before it for a Packs player, else null (unchanged).
     * Your own row shows your icon too while Show My Icon is on and you are signed in, so you see
     * what other Packs players see next to your name.
     */
    public static Component tabName(PlayerInfo info, Component name) {
        if (info == null) return null;
        UUID id = profileId(info);
        return id != null && id.equals(selfId()) ? decorateSelf(id, name) : decorate(id, name);
    }

    private static UUID selfId() {
        net.minecraft.client.User user = net.minecraft.client.Minecraft.getInstance().getUser();
        return user == null ? null : user.getProfileId();
    }

    /** Our own tier: green, or gold as a Pack Enthusiast, while signed in and presence is enabled. */
    static int selfTier(PacksCore core) {
        if (!core.config().features.presence) return NONE;
        gg.texturepacks.mod.core.auth.AuthService.State state = core.auth().state();
        if (state.phase != gg.texturepacks.mod.core.auth.AuthService.Phase.SIGNED_IN || !core.auth().hasToken()) return NONE;
        return state.me != null && state.me.isMember() ? ENTHUSIAST : MEMBER;
    }

    private static Component decorateSelf(UUID id, Component name) {
        if (name == null) return null;
        PacksCore core = PacksClient.coreOrNull();
        if (core == null || !core.settings().showIconsOnOthers) return null;
        return build(id, name, selfTier(core));
    }

    public static UUID profileId(PlayerInfo info) {
        return Mc.profileId(info);
    }

    public static String profileName(PlayerInfo info) {
        return Mc.profileName(info);
    }

    private static Component decorate(UUID id, Component name) {
        if (id == null || name == null) return null;
        PacksCore core = PacksClient.coreOrNull();
        if (core == null || !core.settings().showIconsOnOthers) return null;
        PresenceDtos.User user = core.presence().get(id);
        int tier = user == null ? NONE : user.isEnthusiast() ? ENTHUSIAST : MEMBER;
        return build(id, name, tier);
    }

    private static Component build(UUID id, Component name, int tier) {
        if (tier == NONE) return null;
        Cached c = cache.get(id);
        if (c != null && c.tier == tier && (c.source == name || c.source.equals(name))) return c.result;
        MutableComponent out = Component.empty().append(tier == ENTHUSIAST ? ENTHUSIAST_PREFIX : MEMBER_PREFIX).append(name);
        if (cache.size() >= MAX_CACHED) cache.clear();
        cache.put(id, new Cached(name, tier, out));
        return out;
    }

    /** Forgets the built names (world left, settings changed). */
    public static void clear() {
        cache.clear();
    }
}
