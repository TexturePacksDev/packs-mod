package gg.texturepacks.mod.gui.players;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.get.GetFlow;
import gg.texturepacks.mod.gui.Colors;
import gg.texturepacks.mod.gui.PacksScreen;
import gg.texturepacks.mod.gui.pack.PackScreen;
import gg.texturepacks.mod.gui.compat.PacksTab;
import gg.texturepacks.mod.social.Badges;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Players (SPEC section 4): the Packs players in the current world, from presence (the players in
 * the tab list the server told us about), each with their face, name, the gold mark for Pack
 * Enthusiasts, and the pack they share with Get and Page. Get runs right here (the button shows
 * the progress) with the pack's full card. The presence answer carries only slug, title and icon,
 * so the full cards of every shared pack are fetched in one {@code POST /packs/batch} when the rows
 * are built (and again at the click when that did not work): updates are offered and exclusive
 * packs say "Not available for download" before any click, as on the pack page. A failed Get says why in the row with the pack page's wording and offers
 * that page's one action (Retry only where a retry can help). Empty states are one line. Rows
 * refresh once a second and when an answer arrives, and only when something they show changed.
 */
public final class PlayersTab extends PacksTab implements PlayersPanel.Actions {
    private final PacksScreen screen;
    private final PlayersPanel panel;
    /** Full cards fetched for shared packs this session (slug to card), the 256 used last. */
    private static final Map<String, ModCard> FULL = new java.util.LinkedHashMap<String, ModCard>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, ModCard> eldest) {
            return size() > 256;
        }
    };
    /** When a batch for a slug was last sent (slug to ms), so a failure is retried after a minute, not every second. */
    private static final Map<String, Long> ASKED = new java.util.LinkedHashMap<String, Long>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > 256;
        }
    };
    private static final long ASK_AGAIN_MS = 60_000L;
    /** Slugs whose full card is being fetched (the row says Getting meanwhile). */
    private final Set<String> resolving = new HashSet<String>();
    /** The error of each failed row, built once per flow version. */
    private final Map<String, PackScreen.Problem> problems = new HashMap<String, PackScreen.Problem>();
    private final Map<String, Integer> problemVersions = new HashMap<String, Integer>();
    private String signature = "";
    private int ticks;

    public PlayersTab(Font font, PacksScreen screen) {
        super(Component.translatable("packs.tab.players"));
        this.screen = screen;
        this.panel = new PlayersPanel(font, this);
        refresh();
    }

    /** Every client tick while the screen is open. */
    public void tick() {
        // Every tick while a Get runs (its label moves), once a second otherwise.
        if (ticks++ % 20 == 0 || running) refresh();
    }

    private boolean running;

    /** Builds the rows when the players, their packs or a Get state changed. */
    public void refresh() {
        Minecraft mc = Minecraft.getInstance();
        PacksCore core = PacksClient.coreOrNull();
        ClientPacketListener connection = mc.getConnection();
        Component empty;
        List<PlayersPanel.Row> rows = new ArrayList<PlayersPanel.Row>();
        StringBuilder sig = new StringBuilder();
        running = false;
        if (core == null) {
            empty = Component.translatable("packs.discover.loading");
        } else if (mc.level == null || connection == null) {
            empty = Component.translatable("packs.players.no_world");
        } else if (!core.settings().showIconsOnOthers) {
            empty = Component.translatable("packs.players.hidden");
        } else {
            empty = Component.translatable("packs.players.empty");
            UUID self = mc.player == null ? null : mc.player.getUUID();
            for (PlayerInfo info : connection.getOnlinePlayers()) {
                UUID id = Badges.profileId(info);
                if (id == null || id.equals(self)) continue;
                PresenceDtos.User user = core.presence().get(id);
                if (user == null) continue;
                PlayersPanel.Row r = new PlayersPanel.Row();
                r.id = id;
                r.name = Badges.profileName(info);
                r.skin = info.getSkin();
                r.user = user;
                fill(core, r);
                rows.add(r);
                sig.append(id).append(user.t).append(r.hasPack ? user.pack.slug : "-").append(r.getLabel.getString())
                        .append(r.packLine.getString()).append(';');
            }
            rows.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
            prefetchCards(core, rows);
        }
        sig.append('|').append(empty.getString());
        String next = sig.toString();
        if (next.equals(signature)) return;
        signature = next;
        panel.setRows(rows, empty);
    }

    /** The row's texts and its Get label from the player's pack, our installs and the Get flow. */
    private void fill(PacksCore core, PlayersPanel.Row r) {
        PresenceDtos.User u = r.user;
        // Narration says the mark the gold icon shows.
        r.nameLine = u.isEnthusiast()
                ? net.minecraft.network.chat.CommonComponents.joinForNarration(Component.literal(r.name), Component.translatable("packs.players.enthusiast"))
                : Component.literal(r.name);
        r.hasPack = u.pack != null && ModCard.isValidSlug(u.pack.slug);
        r.packColor = Colors.SECONDARY;
        if (!r.hasPack) {
            r.packLine = Component.translatable("packs.players.no_pack");
            r.getLabel = Component.translatable("packs.pack.get");
            r.getActive = false;
            return;
        }
        String title = u.pack.title == null || u.pack.title.isEmpty() ? u.pack.slug : u.pack.title;
        r.packLine = Component.literal(title);
        r.getActive = true;
        r.action = null;
        GetFlow flow = GetFlow.peek(u.pack.slug);
        if (resolving.contains(u.pack.slug)) {
            running = true;
            r.getActive = false;
            r.getLabel = Component.translatable("packs.players.getting");
            return;
        }
        if (flow != null && flow.running()) {
            running = true;
            r.getActive = false;
            r.getLabel = flow.stage() == GetFlow.Stage.DOWNLOADING
                    ? Component.translatable("packs.players.percent", Math.round(flow.progress() * 100))
                    : Component.translatable("packs.players.getting");
            return;
        }
        if (flow != null && flow.stage() == GetFlow.Stage.ERROR) {
            // The pack page's words for the problem, and its one action (none when nothing helps).
            PackScreen.Problem p = problems.get(u.pack.slug);
            Integer seen = problemVersions.get(u.pack.slug);
            if (p == null || seen == null || seen != flow.version()) {
                p = PackScreen.Problem.of(flow.errorCode(), flow.apiError(), flow.card);
                problems.put(u.pack.slug, p);
                problemVersions.put(u.pack.slug, flow.version());
            }
            r.packLine = p.message;
            r.packColor = p.color;
            r.action = p.actionRun(screen, flow, this::refresh);
            r.getLabel = p.action != null ? p.action : Component.translatable("packs.pack.get");
            r.getActive = r.action != null;
            return;
        }
        ModCard full = knownCard(core, u.pack.slug);
        if (full != null && full.exclusive) {
            // Listed on the site but never handed out: say so before a click, like the pack page,
            // after the title (the player still sees which pack it is).
            r.packLine = Component.literal(title).append(Component.translatable("packs.separator"))
                    .append(Component.translatable("packs.get.exclusive"));
            r.getLabel = Component.translatable("packs.pack.get");
            r.getActive = false;
            return;
        }
        boolean applied = false;
        boolean installed = false;
        int fmt = core.game().packFormat();
        for (Library.Entry e : core.library().allOf(u.pack.slug)) {
            if (e.color != null) continue;
            if (PackApplier.get().isSelected(e.file)) applied = true;
            if (e.fmt == fmt) installed = true;
        }
        if (applied) {
            r.getLabel = Component.translatable("packs.get.applied");
            r.getActive = false;
        } else {
            r.getLabel = Component.translatable(installed ? "packs.get.apply" : "packs.pack.get");
        }
    }

    /** One batch call for the shared packs whose full card this session does not know yet. */
    private void prefetchCards(final PacksCore core, List<PlayersPanel.Row> rows) {
        final List<String> wanted = new ArrayList<String>();
        long now = System.currentTimeMillis();
        for (PlayersPanel.Row r : rows) {
            if (!r.hasPack) continue;
            String slug = r.user.pack.slug;
            if (wanted.contains(slug) || knownCard(core, slug) != null) continue;
            Long asked = ASKED.get(slug);
            if (asked != null && now - asked < ASK_AGAIN_MS) continue;
            if (wanted.size() >= 100) break;
            wanted.add(slug);
        }
        if (wanted.isEmpty()) return;
        for (String slug : wanted) ASKED.put(slug, now);
        core.executors().api(() -> {
            final List<ModCard> found = new ArrayList<ModCard>();
            try {
                Catalog.Cards cards = core.api().batch(wanted, false);
                for (ModCard c : cards.items) {
                    if (c != null && wanted.contains(c.slug)) found.add(c);
                }
            } catch (ApiException e) {
                gg.texturepacks.mod.core.util.Log.debug("card batch failed: " + e.code);
            }
            if (!found.isEmpty()) {
                Minecraft.getInstance().execute(() -> {
                    for (ModCard c : found) FULL.put(c.slug, c);
                    signature = "";
                    refresh();
                });
            }
            return null;
        });
    }

    private static ModCard cardOf(PlayersPanel.Row r) {
        ModCard full = FULL.get(r.user.pack.slug);
        if (full != null) return full;
        ModCard card = new ModCard();
        card.slug = r.user.pack.slug;
        card.title = r.user.pack.title == null || r.user.pack.title.isEmpty() ? r.user.pack.slug : r.user.pack.title;
        card.icon = r.user.pack.icon;
        card.ver = "";
        return card;
    }

    /**
     * The pack's full card from what this session already has (the pack page's cached detail, the
     * Recently viewed card), or null when it has to be fetched.
     */
    private static ModCard knownCard(PacksCore core, String slug) {
        ModCard full = FULL.get(slug);
        if (full != null) return full;
        Catalog.Detail detail = core.json().peek(ApiClient.packPath(slug, core.game().packFormat()), Catalog.Detail.class);
        if (detail != null && detail.card != null && slug.equals(detail.card.slug)) return detail.card;
        ModCard recent = core.recents().card(slug);
        return recent != null && recent.updated > 0 && recent.thumb != null ? recent : null;
    }

    @Override
    public void get(PlayersPanel.Row row) {
        if (!row.hasPack) return;
        if (row.action != null) {
            // A failed Get: the row's button is the problem's own action (Retry, Pack Enthusiasts, browser).
            row.action.run();
            refresh();
            return;
        }
        final PacksCore core = PacksClient.coreOrNull();
        if (core == null) return;
        final String slug = row.user.pack.slug;
        ModCard known = knownCard(core, slug);
        if (known != null) {
            startGet(known);
            return;
        }
        ASKED.put(slug, System.currentTimeMillis());
        // Only slug, title and icon came with the presence answer: fetch the full card first, so a
        // later Update is offered and exclusive packs are refused like on the pack page.
        final ModCard stub = cardOf(row);
        resolving.add(slug);
        refresh();
        core.executors().api(() -> {
            ModCard full = null;
            try {
                Catalog.Cards cards = core.api().batch(Collections.singletonList(slug), false);
                for (ModCard c : cards.items) {
                    if (slug.equals(c.slug)) full = c;
                }
            } catch (ApiException e) {
                gg.texturepacks.mod.core.util.Log.debug("card lookup failed: " + e.code);
            }
            final ModCard use = full != null ? full : stub;
            final boolean fetched = full != null;
            Minecraft.getInstance().execute(() -> {
                resolving.remove(slug);
                if (fetched) FULL.put(slug, use);
                startGet(use);
            });
            return null;
        });
    }

    private void startGet(ModCard card) {
        if (card.exclusive) {
            // Listed but never handed out: the row says so (no sign-in, no install call).
            FULL.put(card.slug, card);
            signature = "";
            refresh();
            return;
        }
        GetFlow flow = GetFlow.of(card);
        flow.reset();
        problems.remove(card.slug);
        flow.start();
        refresh();
    }

    @Override
    public void page(PlayersPanel.Row row) {
        if (row.hasPack) screen.openPack(cardOf(row));
    }

    /** Rows shown (tests). */
    public int rowCount() {
        return panel.rowCount();
    }

    @Override
    public void visitChildren(Consumer<AbstractWidget> visitor) {
        visitor.accept(panel);
    }

    @Override
    public void doLayout(ScreenRectangle area) {
        panel.setX(area.left());
        panel.setY(area.top() + 6);
        panel.setWidth(area.width());
        panel.setHeight(Math.max(20, area.height() - 12));
    }
}
