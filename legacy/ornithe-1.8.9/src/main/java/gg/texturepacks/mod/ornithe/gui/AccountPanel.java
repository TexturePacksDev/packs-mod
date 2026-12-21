package gg.texturepacks.mod.ornithe.gui;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.auth.Iso;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import gg.texturepacks.mod.ornithe.get.SignIn;
import gg.texturepacks.mod.ornithe.social.Sharing;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.gui.widget.ButtonWidget;

import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

/**
 * Account tab on Ornithe 1.8.9: a centred column with the profile block (Minecraft account, linked texturepacks.gg
 * user, Pack Enthusiast status), ON/OFF rows for Share My Pack, Icons on Players and Look-at Card (the same
 * settings as the Packs Settings popup, so this tab is the one place for them), then a full-width Sign in / Sign out.
 */
public final class AccountPanel extends Panel implements AuthService.Listener {
    private static final int ID_SIGN = 400;
    private static final int ID_ENTHUSIASTS = 401;
    private static final int ID_SHARE = 403;
    private static final int ID_OTHERS = 404;
    private static final int ID_CARD = 405;
    private static final int MAX_W = 320;
    private static final int PAD = 8;
    private static final int LABEL = 0xE0E0E0;
    private static final int LABEL_HOT = 0xFFFFA0;

    private final Scroll scroll = new Scroll();
    private ColorButton sign;
    private ColorButton enthusiasts;
    private ToggleButton share;
    private ToggleButton others;
    private ToggleButton card;
    private AuthService.State state;
    private boolean active = true;
    private boolean listening;
    private String memberLine;
    private ButtonWidget[] all = new ButtonWidget[0];
    private int togglesState = -1;
    private String shareLabel = "";
    private String othersLabel = "";
    private String cardLabel = "";
    private String linkPrefix;
    private String linkSuffix;
    private int linkPrefixW;
    private String linkedUser;
    private int linkX0;
    private int linkY0;
    private int linkX1;
    private int linkY1;

    @Override
    public void init(int width, int height) {
        active = true;
        int colW = colW();
        sign = (ColorButton) addList(new ColorButton(ID_SIGN, 0, 0, colW, 20, "", LABEL, LABEL_HOT));
        enthusiasts = (ColorButton) addList(new ColorButton(ID_ENTHUSIASTS, 0, 0, colW - 2 * PAD, 20,
                Ui.trim(Ui.tr("packs.enthusiasts.get"), colW - 2 * PAD - 8), Ui.GOLD, Ui.YELLOW));
        share = (ToggleButton) addList(new ToggleButton(ID_SHARE, 0, 0, false));
        others = (ToggleButton) addList(new ToggleButton(ID_OTHERS, 0, 0, false));
        card = (ToggleButton) addList(new ToggleButton(ID_CARD, 0, 0, false));
        all = new ButtonWidget[]{sign, enthusiasts, share, others, card};
        togglesState = -1;
        shareLabel = Ui.trim(Ui.tr("packs.settings.share_pack"), colW - ToggleButton.W - 8);
        othersLabel = Ui.trim(Ui.tr("packs.settings.show_icons"), colW - ToggleButton.W - 8);
        cardLabel = Ui.trim(Ui.tr("packs.settings.look_card"), colW - ToggleButton.W - 8);
        String template = Ui.tr("packs.account.linked_to", "\0");
        int split = template.indexOf('\0');
        linkPrefix = split >= 0 ? template.substring(0, split) : template + " ";
        linkSuffix = split >= 0 ? template.substring(split + 1) : "";
        linkPrefixW = Ui.width(linkPrefix);
        clearLink();
        screen.setTooltip(share, Ui.tr("packs.settings.share_pack.tooltip"));
        screen.setTooltip(others, Ui.tr("packs.settings.show_icons.tooltip"));
        screen.setTooltip(card, Ui.tr("packs.settings.look_card.tooltip"));
        OrnitheClient.whenReady(new Runnable() {
            @Override
            public void run() {
                if (!active) return;
                PacksCore core = OrnitheClient.coreOrNull();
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

    private int colW() {
        return Math.min(MAX_W, Ui.contentWidth(width));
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

    private static Locale gameLocale() {
        String code = Minecraft.getInstance().options.language;
        if (code == null || code.isEmpty()) return Locale.getDefault();
        String[] parts = code.split("_");
        return parts.length >= 2 ? new Locale(parts[0], parts[1].toUpperCase(Locale.ROOT)) : new Locale(parts[0]);
    }

    @Override
    public void drawList(int mouseX, int mouseY, float partialTicks) {
        PacksCore core = OrnitheClient.coreOrNull();
        int top = screen.top();
        int bottom = screen.bottom();
        int y0 = top + 10 - (int) scroll.value;
        int y = y0;
        int colW = colW();
        int x = width / 2 - colW / 2;
        for (ButtonWidget b : all) b.visible = false;
        clearLink();
        if (core == null) {
            Ui.centered(Ui.tr("packs.discover.loading"), width / 2, top + 20, Ui.GREY);
            return;
        }
        Settings st = core.settings();
        AuthService.State s = state == null ? core.auth().state() : state;
        boolean signedIn = s.phase == AuthService.Phase.SIGNED_IN && core.auth().hasToken();
        boolean offline = s.phase == AuthService.Phase.OFFLINE_ACCOUNT;
        AuthDtos.Me me = s.me;
        int statusH;
        if (offline) statusH = 22;
        else if (signedIn) statusH = memberLine != null ? 22 : me != null ? 36 : 10;
        else statusH = 10;
        int blockH = PAD + 32 + 6 + statusH + PAD;
        Ui.panel(x, y, colW, blockH);

        Minecraft mc = Minecraft.getInstance();
        UUID id = mc.getSession().getProfile() == null ? null : mc.getSession().getProfile().getId();
        PacksGui.face(id, x + PAD, y + PAD, 32);
        Ui.text(mc.getSession().getUsername(), x + PAD + 40, y + PAD + 5, Ui.WHITE);
        Ui.text(Ui.tr("packs.link.minecraft_account"), x + PAD + 40, y + PAD + 17, Ui.GREY);
        int sy = y + PAD + 32 + 6;
        int sx = x + PAD;
        if (offline) {
            Ui.text(Ui.tr("packs.account.offline"), sx, sy, Ui.WHITE);
            Ui.text(Ui.tr("packs.get.offline_account"), sx, sy + 12, Ui.GREY);
        } else if (signedIn) {
            String user = me != null && me.user != null ? me.user.username : null;
            if (user == null || user.isEmpty() || st.streamerMode) {
                Ui.text(Ui.tr("packs.account.linked"), sx, sy, Ui.GREY);
            } else {
                drawLinkedUser(user, sx, sy, mouseX, mouseY, top, bottom);
            }
            if (memberLine != null) {
                Ui.text(memberLine, sx, sy + 12, Ui.GOLD);
            } else if (me != null) {
                place(enthusiasts, sx, sy + 14);
            }
        } else if (s.phase == AuthService.Phase.WORKING) {
            Ui.text(Ui.tr("packs.get.signing_in"), sx, sy, Ui.GREY);
        } else {
            Ui.text(Ui.tr("packs.account.signed_out"), sx, sy, Ui.GREY);
        }
        y += blockH + 10;

        int toggles = (st.sharePack ? 2 : 0) | (st.showIconsOnOthers ? 4 : 0) | (st.lookAtCard ? 8 : 0);
        if (toggles != togglesState) {
            togglesState = toggles;
            share.set(st.sharePack);
            others.set(st.showIconsOnOthers);
            card.set(st.lookAtCard);
        }
        share.active = !Sharing.busy();
        y = toggleRow(shareLabel, share, x, y, colW);
        y = toggleRow(othersLabel, others, x, y, colW);
        y = toggleRow(cardLabel, card, x, y, colW);
        if (signedIn) {
            sign.message = Ui.tr("packs.account.sign_out");
            sign.color = Ui.RED;
            sign.hotColor = 0xFF7777;
        } else {
            sign.message = Ui.tr("packs.account.sign_in");
            sign.color = LABEL;
            sign.hotColor = LABEL_HOT;
        }
        sign.active = s.phase != AuthService.Phase.WORKING;
        if (!offline) {
            place(sign, x, y + 6);
            y += 30;
        }
        scroll.set(y - y0 + 10, bottom - top);
    }

    /** One settings row: white label on the left, the ON/OFF button on the right. Returns the next row's y. */
    private static int toggleRow(String label, ToggleButton b, int x, int y, int w) {
        Ui.text(label, x, y + 6, Ui.WHITE);
        place(b, x + w - ToggleButton.W, y);
        return y + 24;
    }

    private void drawLinkedUser(String user, int x, int y, int mouseX, int mouseY, int top, int bottom) {
        int cx = x;
        if (!linkPrefix.isEmpty()) {
            Ui.text(linkPrefix, cx, y, Ui.GREY);
            cx += linkPrefixW;
        }
        int uw = Ui.width(user);
        boolean inList = mouseY >= top && mouseY < bottom;
        boolean hovered = inList && mouseX >= cx && mouseX < cx + uw && mouseY >= y - 1 && mouseY < y + 10;
        Ui.text(user, cx, y, Ui.WHITE);
        if (hovered) GuiElement.fill(cx, y + 9, cx + uw, y + 10, Ui.TEXT_PRIMARY);
        linkedUser = user;
        linkX0 = cx;
        linkY0 = y - 1;
        linkX1 = cx + uw;
        linkY1 = y + 10;
        if (hovered) screen.tip(Ui.userPage(user), mouseX, mouseY);
        cx += uw;
        if (!linkSuffix.isEmpty()) Ui.text(linkSuffix, cx, y, Ui.GREY);
    }

    private static void place(ButtonWidget b, int x, int y) {
        b.x = x;
        b.y = y;
        b.visible = true;
    }

    @Override
    public void drawListOverlay(int mouseX, int mouseY) {
        scroll.draw(width - 10, screen.top() + 4, screen.bottom() - 4);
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
    public void action(ButtonWidget b) {
        final PacksCore core = OrnitheClient.coreOrNull();
        if (core == null) return;
        Settings st = core.settings();
        switch (b.id) {
            case ID_SIGN:
                if (core.auth().state().phase == AuthService.Phase.SIGNED_IN && core.auth().hasToken()) {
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
            case ID_CARD:
                core.editSettings(new PacksCore.SettingsEditor() {
                    @Override
                    public void edit(Settings s) {
                        s.lookAtCard = !s.lookAtCard;
                    }
                });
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
        active = false;
        PacksCore core = OrnitheClient.coreOrNull();
        if (core != null && listening) core.auth().removeListener(this);
        listening = false;
    }
}
