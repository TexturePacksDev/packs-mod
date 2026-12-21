package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.api.dto.PresenceDtos;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.apply.LegacyApplier;
import gg.texturepacks.mod.legacy.get.GetFlow;
import gg.texturepacks.mod.legacy.social.Presence;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiPlayerInfo;
import net.minecraft.entity.player.EntityPlayer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Players on 1.7.10: the Packs players on this server (from the tab list and loaded world players)
 * with their face, the green or gold Packs icon, the name, the pack they share with its icon, and
 * Get (runs right here: Getting, n%, Applied) and Page. One-line empty states: not in a world,
 * Icons on Players off, nobody here. Each row's texts are made when the player, their pack, the
 * Get or the width changes, not every frame.
 */
public final class PlayersPanel extends Panel {
    private static final int ROW_H = 26;
    private static final int ID_ROW = 2000;

    private static final int MAX_ROWS = 512;

    /** One player entry discovered from playerInfoList or world.playerEntities. */
    private static final class PlayerEntry {
        final UUID id;
        final String name;

        PlayerEntry(UUID id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    /** One player's row, prepared from the presence answer it was made from. */
    private static final class Row {
        PresenceDtos.User user;
        boolean made;
        String name = "";
        String enthusiast = "";
        ModCard card;
        String title = "";
        int titleWidth = -1;
        String titleDraw = "";
        String getLabel = "";
        int getWidth = 56;
        boolean getEnabled = true;
        GetFlow sigFlow;
        int sigVersion = Integer.MIN_VALUE;
        int sigStage = -2;
        int sigPercent = -2;
        int sigApplier = Integer.MIN_VALUE;
        int sigLibrary = Integer.MIN_VALUE;
    }

    private final Scroll scroll = new Scroll();
    private final List<GuiButton> buttons = new ArrayList<GuiButton>();
    /** The row behind each button (buttons come in pairs: Page at even, Get at odd indexes). */
    private final List<Row> buttonRows = new ArrayList<Row>();
    private final Map<UUID, Row> rowCache = new HashMap<UUID, Row>();
    private final List<PlayerEntry> rows = new ArrayList<PlayerEntry>();
    private final Set<UUID> seen = new HashSet<UUID>();
    private int left;
    private int contentW;

    @Override
    public float scroll() {
        return scroll.value;
    }

    @Override
    public void init(int width, int height) {
        contentW = Math.min(width - 32, 460);
        left = (width - contentW) / 2 - 4;
        buttons.clear();
        buttonRows.clear();
        rowCache.clear();
    }

    private GuiButton button(int i) {
        while (buttons.size() <= i) {
            GuiButton b = new GuiButton(ID_ROW + buttons.size(), 0, 0, 50, 20, "");
            buttons.add(b);
            buttonRows.add(null);
            addList(b);
        }
        return buttons.get(i);
    }

    @Override
    public void drawList(int mouseX, int mouseY, float partialTicks) {
        for (GuiButton b : buttons) b.visible = false;
        Minecraft mc = Minecraft.getMinecraft();
        PacksCore core = LegacyClient.coreOrNull();
        int top = screen.top();
        int bottom = screen.bottom();
        if (mc.theWorld == null || mc.getNetHandler() == null) {
            Ui.centered(Ui.tr("packs.players.no_world"), width / 2, top + 20, Ui.GREY);
            scroll.set(0, bottom - top);
            return;
        }
        if (core != null && !core.settings().showIconsOnOthers) {
            Ui.centered(Ui.tr("packs.players.hidden"), width / 2, top + 20, Ui.GREY);
            scroll.set(0, bottom - top);
            return;
        }
        rows.clear();
        seen.clear();
        UUID self = mc.thePlayer == null ? null : mc.thePlayer.getUniqueID();
        for (Object obj : mc.getNetHandler().playerInfoList) {
            if (!(obj instanceof GuiPlayerInfo)) continue;
            GuiPlayerInfo info = (GuiPlayerInfo) obj;
            if (info.name == null) continue;
            UUID id = Presence.uuidForName(info.name);
            if (id == null || id.equals(self) || !seen.add(id)) continue;
            if (Presence.user(id) != null) rows.add(new PlayerEntry(id, info.name));
        }
        for (Object obj : mc.theWorld.playerEntities) {
            if (!(obj instanceof EntityPlayer)) continue;
            EntityPlayer player = (EntityPlayer) obj;
            UUID id = player.getUniqueID();
            if (id == null || id.equals(self) || !seen.add(id)) continue;
            if (Presence.user(id) != null) rows.add(new PlayerEntry(id, player.getCommandSenderName()));
        }
        if (rows.isEmpty()) {
            Ui.centered(Ui.tr("packs.players.empty"), width / 2, top + 20, Ui.GREY);
            scroll.set(0, bottom - top);
            return;
        }
        int y = top + 6 - (int) scroll.value;
        int y0 = y;
        int b = 0;
        for (PlayerEntry entry : rows) {
            if (y + ROW_H > top && y < bottom) b = drawRow(entry, y, mouseX, mouseY, b);
            y += ROW_H;
        }
        scroll.set(y - y0 + 6, bottom - top);
    }

    /** The prepared row for a player (made again when their presence answer changes). */
    private Row row(PlayerEntry entry, PresenceDtos.User user, int nameW) {
        Row row = rowCache.get(entry.id);
        if (row == null) {
            if (rowCache.size() >= MAX_ROWS) rowCache.clear();
            row = new Row();
            rowCache.put(entry.id, row);
        }
        if (!row.made || row.user != user) {
            row.made = true;
            row.user = user;
            row.name = Ui.trim(entry.name, nameW);
            row.enthusiast = Ui.trim(Ui.tr("packs.players.enthusiast"), nameW);
            boolean shares = user != null && user.pack != null && ModCard.isValidSlug(user.pack.slug);
            row.card = shares ? cardOf(user.pack) : null;
            row.title = shares ? (user.pack.title == null ? row.card.slug : user.pack.title) : "";
            row.titleWidth = -1;
            row.sigFlow = null;
            row.sigVersion = Integer.MIN_VALUE;
        }
        return row;
    }

    private int drawRow(PlayerEntry entry, int y, int mouseX, int mouseY, int b) {
        UUID id = entry.id;
        PresenceDtos.User user = Presence.user(id);
        // Name (and the gold Pack Enthusiast line) in a fixed column, so the packs line up.
        int nameW = Math.min(120, Math.max(80, contentW / 4));
        Row row = row(entry, user, nameW);
        PacksGui.face(id, left, y + 2, 16);
        boolean gold = user != null && user.isEnthusiast();
        Ui.badge(left + 20, y + 6, 8, gold);
        if (gold) {
            Ui.text(row.name, left + 32, y + 2, Ui.WHITE);
            Ui.text(row.enthusiast, left + 32, y + 12, Ui.GOLD);
        } else {
            Ui.text(row.name, left + 32, y + 8, Ui.WHITE);
        }
        int bx = left + contentW;
        int px = left + 32 + nameW + 10;
        if (row.card != null) {
            GuiButton page = button(b);
            buttonRows.set(b++, row);
            page.displayString = Ui.tr("packs.library.page");
            page.width = 44;
            bx -= page.width;
            place(page, bx, y + 3);
            GuiButton get = button(b);
            buttonRows.set(b++, row);
            updateGet(row, GetFlow.peek(row.card.slug));
            get.displayString = row.getLabel;
            get.width = row.getWidth;
            bx -= get.width + 4;
            place(get, bx, y + 3);
            // Running, or already the applied pack: nothing to press.
            get.enabled = row.getEnabled;
            Tex.Image icon = Tex.get().image(user.pack.icon, false);
            if (!Tex.get().draw(icon, px, y + 4, 16, 16)) Ui.image(Ui.UNKNOWN_PACK, px, y + 4, 16, 16, 64, 64, 1f);
            int titleW = bx - px - 26;
            if (titleW != row.titleWidth) {
                row.titleWidth = titleW;
                row.titleDraw = Ui.trim(row.title, titleW);
            }
            Ui.text(row.titleDraw, px + 20, y + 8, Ui.WHITE);
        } else {
            Ui.text(Ui.tr("packs.players.no_pack"), px, y + 8, Ui.GREY);
        }
        return b;
    }

    /** The row's Get label, made again only when the flow, the stack or the library changed. */
    private static void updateGet(Row row, GetFlow flow) {
        int version = flow == null ? -1 : flow.version();
        int stage = flow == null ? -1 : flow.stage().ordinal();
        int percent = flow != null && flow.stage() == GetFlow.Stage.DOWNLOADING ? Math.round(flow.progress() * 100) : -1;
        int applier = LegacyApplier.get().generation();
        PacksCore core = LegacyClient.coreOrNull();
        int library = core == null ? -1 : core.library().version();
        if (flow == row.sigFlow && version == row.sigVersion && stage == row.sigStage && percent == row.sigPercent
                && applier == row.sigApplier && library == row.sigLibrary) {
            return;
        }
        row.sigFlow = flow;
        row.sigVersion = version;
        row.sigStage = stage;
        row.sigPercent = percent;
        row.sigApplier = applier;
        row.sigLibrary = library;
        row.getLabel = getLabel(flow, row.card);
        row.getWidth = Math.max(56, Ui.width(row.getLabel) + 12);
        row.getEnabled = (flow == null || !flow.running()) && !Ui.tr("packs.get.applied").equals(row.getLabel);
    }

    private static String getLabel(GetFlow flow, ModCard card) {
        if (flow != null) {
            switch (flow.stage()) {
                case DOWNLOADING:
                    return Ui.tr("packs.players.percent", Math.round(flow.progress() * 100));
                case SIGNING_IN:
                case STARTING:
                case PREPARING:
                case APPLYING:
                    return Ui.tr("packs.players.getting");
                case DONE:
                    return Ui.tr("packs.get.applied");
                case ERROR:
                    return Ui.tr("packs.action.retry");
                default:
                    break;
            }
        }
        PacksCore core = LegacyClient.coreOrNull();
        if (core != null) {
            for (gg.texturepacks.mod.core.install.Library.Entry e : core.library().allOf(card.slug)) {
                if (e.color == null && LegacyApplier.get().isSelected(e.file)) return Ui.tr("packs.get.applied");
                if (e.color == null && e.fmt == core.game().packFormat()) return Ui.tr("packs.get.apply");
            }
        }
        return Ui.tr("packs.pack.get");
    }

    private static ModCard cardOf(PresenceDtos.Pack pack) {
        ModCard c = new ModCard();
        c.slug = pack.slug;
        c.title = pack.title;
        c.icon = pack.icon;
        c.normalize();
        return c;
    }

    private static void place(GuiButton b, int x, int y) {
        b.xPosition = x;
        b.yPosition = y;
        b.visible = true;
        b.enabled = true;
    }

    @Override
    public void drawListOverlay(int mouseX, int mouseY) {
        scroll.draw(left + contentW + 8, screen.top(), screen.bottom());
    }

    @Override
    public void action(GuiButton b) {
        int index = buttons.indexOf(b);
        Row row = index < 0 ? null : buttonRows.get(index);
        if (row == null || row.card == null) return;
        ModCard card = row.card;
        if (index % 2 == 0) {
            Minecraft.getMinecraft().displayGuiScreen(new PackScreen(screen, card));
        } else {
            GetFlow flow = GetFlow.of(card);
            flow.reset();
            flow.start();
        }
    }

    @Override
    public void wheel(int direction, int mouseX, int mouseY) {
        scroll.wheel(direction);
    }

    @Override
    public void mouseClickedAnywhere(int mouseX, int mouseY, int button) {
        if (button == 0) scroll.press(mouseX, mouseY, left + contentW + 8, screen.top(), screen.bottom());
    }

    @Override
    public void mouseDragged(int mouseX, int mouseY) {
        scroll.drag(mouseY, screen.top(), screen.bottom());
    }

    @Override
    public void mouseReleased() {
        scroll.release();
    }
}
