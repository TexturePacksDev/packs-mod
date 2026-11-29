package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.auth.Iso;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.get.SignIn;
import gg.texturepacks.mod.legacy.social.Sharing;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;

import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

/**
 * Account on 1.8.9: the player's face and Minecraft name; the linked Packs account (clickable to
 * open the player's profile on the site, hidden in streamer mode); Pack Enthusiast until a date in
 * gold, or one Get Pack Enthusiasts button; Share My Pack and Icons on Players toggles; Settings
 * and Sign in / Sign out. Viewing the tab never runs the Mojang handshake: a stored token is
 * restored, otherwise there is a Sign in button.
 */
public final class AccountPanel extends Panel implements AuthService.Listener {
    private static final int ID_SIGN = 400;
    private static final int ID_ENTHUSIASTS = 401;
    private static final int ID_SHARE = 403;
    private static final int ID_OTHERS = 404;
    private static final int ID_SETTINGS = 406;
    private static final int LINK_COLOR = 0xFF54D7FF;
    private static final int LINK_HOVER = 0xFF8BE5FF;

    private final Scroll scroll = new Scroll();
    private GuiButton sign;
    private GuiButton enthusiasts;
    private GuiButton share;
    private GuiButton others;
    private GuiButton settings;
    private AuthService.State state;
    private boolean listening;
    private String memberLine;
    private GuiButton[] all = new GuiButton[0];
    private int togglesState = -1;
    /** Click target for the linked website username (when shown and not in streamer mode). */
    private String linkedUser;
    private int linkX0;
    private int linkY0;
    private int linkX1;
    private int linkY1;

    @Override
    public float scroll() {
        return scroll.value;
    }

    @Override
    public void init(int width, int height) {
        sign = addList(new GuiButton(ID_SIGN, 0, 0, 150, 20, ""));
        enthusiasts = addList(new GuiButton(ID_ENTHUSIASTS, 0, 0, 150, 20, Ui.tr("packs.enthusiasts.get")));
        share = addList(new GuiButton(ID_SHARE, 0, 0, 150, 20, ""));
        others = addList(new GuiButton(ID_OTHERS, 0, 0, 150, 20, ""));
        settings = addList(new GuiButton(ID_SETTINGS, 0, 0, 150, 20, Ui.tr("packs.settings.title")));
        all = new GuiButton[]{sign, enthusiasts, share, others, settings};
        togglesState = -1;
        clearLink();
        screen.setTooltip(share, Ui.tr("packs.settings.share_pack.tooltip"));
        screen.setTooltip(others, Ui.tr("packs.settings.show_icons.tooltip"));
        LegacyClient.whenReady(new Runnable() {
            @Override
            public void run() {
                PacksCore core = LegacyClient.coreOrNull();
                if (core == null) return;
                if (!listening) {
                    listening = true;
                    core.auth().addListener(AccountPanel.this);
                }
                onAuthState(core.auth().state());
                core.auth().restore();
                if (core.auth().state().phase == AuthService.Phase.SIGNED_IN) core.auth().refreshMe();
            }
        });
    }

    private void clearLink() {
        linkedUser = null;
        linkX0 = linkY0 = linkX1 = linkY1 = 0;
    }

    @Override
    public void onAuthState(AuthService.State s) {
        state = s;
        memberLine = null;
        AuthDtos.Me me = s.me;
        if (me != null && me.isMember()) {
            long until = me.membership.until == null ? 0 : Iso.parseMillis(me.membership.until, 0);
            memberLine = until > 0 ? Ui.tr("packs.account.member_until", DateFormat.getDateInstance(DateFormat.MEDIUM, gameLocale()).format(new Date(until)))
                    : Ui.tr("packs.account.member");
        }
    }

    /** The game's language as a Locale (en_US to en-US), for the membership date. */
    private static Locale gameLocale() {
        String code = Minecraft.getMinecraft().gameSettings.language;
        if (code == null || code.isEmpty()) return Locale.getDefault();
        String[] parts = code.split("_");
        return parts.length >= 2 ? new Locale(parts[0], parts[1].toUpperCase(Locale.ROOT)) : new Locale(parts[0]);
    }

    @Override
    public void drawList(int mouseX, int mouseY, float partialTicks) {
        PacksCore core = LegacyClient.coreOrNull();
        int top = screen.top();
        int bottom = screen.bottom();
        int y0 = top + 10 - (int) scroll.value;
        int y = y0;
        int colW = 310;
        int x = width / 2 - colW / 2;
        for (GuiButton b : all) b.visible = false;
        clearLink();
        if (core == null) {
            Ui.centered(Ui.tr("packs.discover.loading"), width / 2, top + 20, Ui.GREY);
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        UUID id = mc.getSession().getProfile() == null ? null : mc.getSession().getProfile().getId();
        PacksGui.face(id, x, y, 32);
        Ui.text(mc.getSession().getUsername(), x + 40, y + 5, Ui.WHITE);
        Ui.text(Ui.tr("packs.link.minecraft_account"), x + 40, y + 17, Ui.GREY);
        y += 42;
        Settings st = core.settings();
        AuthService.State s = state == null ? core.auth().state() : state;
        boolean signedIn = s.phase == AuthService.Phase.SIGNED_IN && core.auth().hasToken();
        if (s.phase == AuthService.Phase.OFFLINE_ACCOUNT) {
            Ui.text(Ui.tr("packs.account.offline"), x, y, Ui.WHITE);
            Ui.text(Ui.tr("packs.get.offline_account"), x, y + 12, Ui.GREY);
            y += 28;
        } else if (signedIn) {
            AuthDtos.Me me = s.me;
            String user = me != null && me.user != null ? me.user.username : null;
            if (user == null || user.isEmpty() || st.streamerMode) {
                Ui.text(Ui.tr("packs.account.linked"), x, y, Ui.WHITE);
            } else {
                drawLinkedUser(user, x, y, mouseX, mouseY, top, bottom);
            }
            y += 14;
            if (memberLine != null) {
                Ui.text(memberLine, x, y, Ui.GOLD);
                y += 16;
            } else if (me != null) {
                enthusiasts.xPosition = x;
                enthusiasts.yPosition = y;
                enthusiasts.visible = true;
                y += 28;
            } else {
                y += 6;
            }
        } else if (s.phase == AuthService.Phase.WORKING) {
            Ui.text(Ui.tr("packs.get.signing_in"), x, y, Ui.GREY);
            y += 16;
        } else {
            Ui.text(Ui.tr("packs.account.signed_out"), x, y, Ui.GREY);
            y += 16;
        }
        // Toggles and buttons in the vanilla two-column grid (labels made again only on a change).
        int toggles = (st.sharePack ? 2 : 0) | (st.showIconsOnOthers ? 4 : 0);
        if (toggles != togglesState) {
            togglesState = toggles;
            share.displayString = OptionsGui.onOff(Ui.tr("packs.settings.share_pack"), st.sharePack);
            others.displayString = OptionsGui.onOff(Ui.tr("packs.settings.show_icons"), st.showIconsOnOthers);
        }
        share.enabled = !Sharing.busy();
        place(share, x, y);
        place(others, x + 160, y);
        y += 24;
        place(settings, x, y);
        boolean offline = s.phase == AuthService.Phase.OFFLINE_ACCOUNT;
        sign.displayString = Ui.tr(signedIn ? "packs.account.sign_out" : "packs.account.sign_in");
        if (!offline) place(sign, x + 160, y);
        sign.enabled = s.phase != AuthService.Phase.WORKING;
        y += 24;
        scroll.set(y - y0 + 10, bottom - top);
    }

    private void drawLinkedUser(String user, int x, int y, int mouseX, int mouseY, int top, int bottom) {
        String template = Ui.tr("packs.account.linked_to", "\0");
        int split = template.indexOf('\0');
        String prefix = split >= 0 ? template.substring(0, split) : template + " ";
        String suffix = split >= 0 ? template.substring(split + 1) : "";
        int cx = x;
        if (!prefix.isEmpty()) {
            Ui.text(prefix, cx, y, Ui.WHITE);
            cx += Ui.width(prefix);
        }
        int uw = Ui.width(user);
        boolean inList = mouseY >= top && mouseY < bottom;
        boolean hovered = inList && mouseX >= cx && mouseX < cx + uw && mouseY >= y - 1 && mouseY < y + 10;
        int color = hovered ? LINK_HOVER : LINK_COLOR;
        Ui.text(user, cx, y, color);
        Gui.drawRect(cx, y + 9, cx + uw, y + 10, color);
        linkedUser = user;
        linkX0 = cx;
        linkY0 = y - 1;
        linkX1 = cx + uw;
        linkY1 = y + 10;
        if (hovered) screen.tip(Ui.userPage(user), mouseX, mouseY);
        cx += uw;
        if (!suffix.isEmpty()) Ui.text(suffix, cx, y, Ui.WHITE);
    }

    private static void place(GuiButton b, int x, int y) {
        b.xPosition = x;
        b.yPosition = y;
        b.visible = true;
    }

    @Override
    public void drawListOverlay(int mouseX, int mouseY) {
        scroll.draw(width / 2 + 165, screen.top(), screen.bottom());
    }

    @Override
    public void listClicked(int mouseX, int mouseY, int button) {
        if (button != 0 || linkedUser == null) return;
        if (mouseX >= linkX0 && mouseX < linkX1 && mouseY >= linkY0 && mouseY < linkY1) {
            Ui.click();
            Links.confirm(screen, Ui.userPage(linkedUser));
        }
    }

    @Override
    public void action(GuiButton b) {
        final PacksCore core = LegacyClient.coreOrNull();
        if (core == null) return;
        Settings st = core.settings();
        switch (b.id) {
            case ID_SIGN:
                if (core.auth().state().phase == AuthService.Phase.SIGNED_IN) {
                    core.auth().signOut();
                } else {
                    SignIn.ensure(new SignIn.Result() {
                        @Override
                        public void signedIn() {
                            core.auth().refreshMe();
                        }

                        @Override
                        public void resumedAfterLink() {
                        }

                        @Override
                        public void failed(AuthService.State state) {
                        }
                    });
                }
                break;
            case ID_ENTHUSIASTS:
                Links.confirm(screen, Ui.enthusiastsLink());
                break;
            case ID_SHARE:
                Sharing.set(!st.sharePack);
                break;
            case ID_OTHERS:
                final boolean on = !st.showIconsOnOthers;
                core.editSettings(new PacksCore.SettingsEditor() {
                    @Override
                    public void edit(Settings s) {
                        s.showIconsOnOthers = on;
                    }
                });
                break;
            case ID_SETTINGS:
                Minecraft.getMinecraft().displayGuiScreen(new SettingsScreen(screen));
                break;
            default:
                break;
        }
    }

    @Override
    public void wheel(int direction, int mouseX, int mouseY) {
        scroll.wheel(direction);
    }

    @Override
    public void removed() {
        PacksCore core = LegacyClient.coreOrNull();
        if (core != null && listening) core.auth().removeListener(this);
        listening = false;
    }
}
