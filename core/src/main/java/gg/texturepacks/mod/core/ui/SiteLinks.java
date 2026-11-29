package gg.texturepacks.mod.core.ui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.api.dto.ModConfig;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Pattern;

/**
 * Every web link the mod opens, shared across all Minecraft versions and loaders: only https on
 * texturepacks.gg, validated so a bad string can never throw on the render thread; anything else
 * falls back to the site's home page.
 */
public final class SiteLinks {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private SiteLinks() {
    }

    public static String site(PacksCore core) {
        return core == null ? ModConfig.Links.SITE : core.config().links.site;
    }

    public static String enthusiasts(PacksCore core) {
        return core == null ? ModConfig.Links.ENTHUSIASTS : core.config().links.enthusiasts;
    }

    public static String privacy(PacksCore core) {
        return core == null ? ModConfig.Links.PRIVACY : core.config().links.privacy;
    }

    /** A pack's page on the site (the home page for a slug the mod would not trust). */
    public static String packPage(PacksCore core, String slug) {
        String base = site(core);
        return ModCard.isValidSlug(slug) ? base + "/packs/" + slug : base;
    }

    /** A user's profile page on the site (the home page for a username the mod would not trust). */
    public static String userPage(PacksCore core, String username) {
        String base = site(core);
        return username != null && USERNAME.matcher(username).matches() ? base + "/user/" + username : base;
    }

    /** {@code url} as a URI when it is a trusted texturepacks.gg link, else the site's home page. */
    public static URI safe(String url) {
        String chosen = ModConfig.isTrustedLink(url) ? url : ModConfig.Links.SITE;
        try {
            return new URI(chosen);
        } catch (URISyntaxException e) {
            return URI.create(ModConfig.Links.SITE);
        }
    }
}
