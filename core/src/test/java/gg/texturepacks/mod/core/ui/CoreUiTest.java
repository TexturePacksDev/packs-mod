package gg.texturepacks.mod.core.ui;

import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreUiTest {
    private static ModCard card(String slug, boolean enthusiast) {
        ModCard c = new ModCard();
        c.slug = slug;
        c.title = slug;
        c.enthusiast = enthusiast;
        return c;
    }

    private static Catalog.Section section(String id, ModCard... cards) {
        Catalog.Section s = new Catalog.Section();
        s.id = id;
        s.items = Arrays.asList(cards);
        return s;
    }

    @Test
    void siteLinksValidateSlugsAndUsernames() {
        assertEquals("https://texturepacks.gg/packs/flxme-50k", SiteLinks.packPage(null, "flxme-50k"));
        assertEquals("https://texturepacks.gg", SiteLinks.packPage(null, "../bad"));
        assertEquals("https://texturepacks.gg/user/flxme", SiteLinks.userPage(null, "flxme"));
        assertEquals("https://texturepacks.gg", SiteLinks.userPage(null, "bad/path"));
        assertEquals("https://modrinth.com/mod/packs/version/CLIsohTJ", SiteLinks.modrinthVersion("CLIsohTJ"));
        assertEquals("https://modrinth.com/mod/packs", SiteLinks.modrinthVersion("../bad"));
        assertEquals("https://modrinth.com/mod/packs", SiteLinks.safe("https://modrinth.com/mod/packs").toString());
        assertEquals("https://modrinth.com/mod/packs/version/CLIsohTJ", SiteLinks.safe("https://modrinth.com/mod/packs/version/CLIsohTJ").toString());
        assertEquals("https://texturepacks.gg", SiteLinks.safe("https://modrinth.com/mod/other").toString());
        assertEquals("https://texturepacks.gg", SiteLinks.safe("https://evil.example.com").toString());
    }

    @Test
    void recolorPaletteParsesHexAndKnownColors() {
        assertEquals(Integer.valueOf(0xE0302A), RecolorPalette.siteRgb("red"));
        assertNull(RecolorPalette.siteRgb("ultraviolet"));
        assertEquals("2fd6e0", RecolorPalette.parseHex("#2FD6E0"));
        assertEquals("2fd6e0", RecolorPalette.parseHex("2fd6e0"));
        assertNull(RecolorPalette.parseHex("#12345"));
        assertTrue(RecolorPalette.isHex("2fd6e0"));
        assertFalse(RecolorPalette.isHex("red"));
    }

    @Test
    void installPolicyAllowsSignedOutDownloadsOnly() {
        assertFalse(InstallPolicy.requiresSignIn(null));
        assertTrue(InstallPolicy.requiresSignIn("red"));
        assertFalse(InstallPolicy.shouldRetryAuth(null, AuthService.Phase.SIGNED_OUT));
        assertTrue(InstallPolicy.shouldRetryAuth(null, AuthService.Phase.SIGNED_IN));
        assertTrue(InstallPolicy.shouldRetryAuth("red", AuthService.Phase.SIGNED_OUT));
    }

    @Test
    void discoverSectionsHidesEnthusiastsForFreeAndScattersInstead() {
        Catalog.Home raw = new Catalog.Home();
        raw.sections.add(section(DiscoverSections.TRENDING, card("a", false), card("b", false), card("c", false), card("d", false)));
        raw.sections.add(section(DiscoverSections.POPULAR, card("a", false), card("b", false)));
        raw.sections.add(section(DiscoverSections.NEW, card("a", false), card("e", false), card("f", false), card("g", false)));
        raw.sections.add(section(DiscoverSections.ENTHUSIASTS, card("pe1", true), card("pe2", true), card("pe3", true), card("pe4", true)));

        Map<String, List<ModCard>> cats = new LinkedHashMap<String, List<ModCard>>();
        cats.put(DiscoverSections.PVP, Arrays.asList(card("a", false), card("p1", false), card("p2", false)));

        List<ModCard> playerPacks = Collections.singletonList(card("lobby-pack", false));

        // Non-enthusiast view
        Catalog.Home free = DiscoverSections.planHome(raw, playerPacks, Collections.<ModCard>emptyList(), cats, false);
        assertEquals(DiscoverSections.PLAYERS, free.sections.get(0).id, "players section is at the top");
        assertEquals(1, free.sections.get(0).items.size(), "no enthusiast packs scattered into players section");
        for (Catalog.Section s : free.sections) {
            assertFalse(DiscoverSections.POPULAR.equals(s.id), "generic Popular dropped when Trending exists");
            assertFalse(DiscoverSections.ENTHUSIASTS.equals(s.id), "Pack Enthusiasts category hidden for non-members");
        }
        Catalog.Section trending = free.sections.get(1);
        assertEquals(DiscoverSections.TRENDING, trending.id);
        assertTrue(trending.items.stream().anyMatch(c -> c.enthusiast), "enthusiast packs scattered into Trending");
        Catalog.Section newSec = free.sections.get(2);
        assertEquals("e", newSec.items.get(0).slug, "duplicate slug 'a' demoted in New");

        // Member view
        Catalog.Home member = DiscoverSections.planHome(raw, Collections.<ModCard>emptyList(), Collections.<ModCard>emptyList(), cats, true);
        assertFalse(DiscoverSections.PLAYERS.equals(member.sections.get(0).id), "players section omitted when empty");
        assertEquals(DiscoverSections.ENTHUSIASTS, member.sections.get(member.sections.size() - 1).id,
                "Pack Enthusiasts category shown for members");
    }
}
