package gg.texturepacks.mod.legacy.gui;

import com.mojang.authlib.GameProfile;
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
 * Account on 1.7.10, in a centred column: the player's face and Minecraft name on a flat panel; the
 * linked Packs account (a link to the player's profile on the site, hidden in streamer mode); Pack
 * Enthusiast until a date in gold, or one Get Pack Enthusiasts button; Share My Pack, Icons on
 * Players and Look-at Card as toggle rows (the label, then a vanilla ON or OFF button with a
 * tooltip), so the Packs Settings popup is not needed here; then Sign in / Sign out (red)
 * across the column. Viewing the tab never runs the Mojang handshake: a stored token is restored, otherwise
 * there is a Sign in button.
 */
public final class AccountPanel extends Panel implements AuthService.Listener {
    private static final int ID_SIGN = 400;
    private static final int ID_ENTHUSIASTS = 401;
    private static final int ID_SHARE = 403;
    private static final int ID_OTHERS = 404;
    private static final int ID_CARD = 405;
    private static final int MAX_COLUMN = 320;
    private static final int TOGGLE_W = 44;
    private static final int PROFILE_H = 44;

    private final Scroll scroll = new Scroll();
    private GuiButton sign;
    private GuiButton enthusiasts;
    private GuiButton share;
    private GuiButton others;
    private GuiButton card;
    private AuthService.State state;
    private boolean active;
    private boolean listening;
    private String memberLine;
    private GuiButton[] all = new GuiButton[0];
    private int togglesState = -1;
    private int colW;
    private String shareLabel = "";
    private String othersLabel = "";
    private String cardLabel = "";
    /** Click target for the linked website username (when shown and not in streamer mode). */
    private String linkedUser;
    private int linkX0;
    private int linkY0;
    private int linkX1;
    private int linkY1;
    /** The linked line's parts for {@link #linkText} (made once per name, not every frame). */
    private String linkText;
    private String linkPrefix = "";
    private String linkSuffix = "";
    private String linkUrl = "";

    @Override
    public float scroll() {
        return scroll.value;
    }

    @Override
    public void init(int width, int height) {
        colW = Math.min(MAX_COLUMN, screen.contentWidth());
        int half = (colW - 8) / 2;
        sign = addList(new GuiButton(ID_SIGN, 0, 0, colW, 20, ""));
        enthusiasts = addList(new GuiButton(ID_ENTHUSIASTS, 0, 0, half, 20, Ui.tr("packs.enthusiasts.get")));
        enthusiasts.packedFGColour = Ui.GOLD;
        share = addList(new GuiButton(ID_SHARE, 0, 0, TOGGLE_W, 20, ""));
        others = addList(new GuiButton(ID_OTHERS, 0, 0, TOGGLE_W, 20, ""));
        card = addList(new GuiButton(ID_CARD, 0, 0, TOGGLE_W, 20, ""));
        shareLabel = Ui.trim(Ui.tr("packs.settings.share_pack"), colW - TOGGLE_W - 8);
        othersLabel = Ui.trim(Ui.tr("packs.settings.show_icons"), colW - TOGGLE_W - 8);
        cardLabel = Ui.trim(Ui.tr("packs.settings.look_card"), colW - TOGGLE_W - 8);
        all = new GuiButton[]{sign, enthusiasts, share, others, card};
        togglesState = -1;
        linkText = null;
        clearLink();
        screen.setTooltip(share, Ui.tr("packs.settings.share_pack.tooltip"));
        screen.setTooltip(others, Ui.tr("packs.settings.show_icons.tooltip"));
        screen.setTooltip(card, Ui.tr("packs.settings.look_card.tooltip"));
        active = true;
        LegacyClient.whenReady(new Runnable() {
            @Override
            public void run() {
                if (!active) return;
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
        int x = width / 2 - colW / 2;
        for (GuiButton b : all) b.visible = false;
        clearLink();
        if (core == null) {
            Ui.centered(Ui.tr("packs.discover.loading"), width / 2, top + 20, Ui.GREY);
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        GameProfile profile = mc.getSession().func_148256_e();
        UUID id = profile == null ? null : profile.getId();
        Settings st = core.settings();
        AuthService.State s = state == null ? core.auth().state() : state;
        boolean signedIn = s.phase == AuthService.Phase.SIGNED_IN && core.auth().hasToken();
        AuthDtos.Me me = signedIn ? s.me : null;

        // PROFILE: the face, then the Minecraft name, the account line and the gold Enthusiast
        // line, centred on the face, all on one flat panel.
        Ui.sectionTitle(Ui.tr("packs.account.section.profile"), x, y, Ui.WHITE);
        y += 14;
        Ui.panel(x, y, colW, PROFILE_H);
        PacksGui.face(id, x + 6, y + 6, 32);
        int tx = x + 46;
        String second = null;
        int secondColor = Ui.GREY;
        String user = null;
        if (s.phase == AuthService.Phase.OFFLINE_ACCOUNT) {
            second = Ui.tr("packs.get.offline_account");
        } else if (signedIn) {
            user = me != null && me.user != null ? me.user.username : null;
            if (user == null || user.isEmpty() || st.streamerMode) {
                user = null;
                second = Ui.tr("packs.account.linked");
            }
        } else if (s.phase == AuthService.Phase.WORKING) {
            second = Ui.tr("packs.get.signing_in");
        } else {
            second = Ui.tr("packs.account.signed_out");
        }
        String third = signedIn ? memberLine : null;
        int lines = third != null ? 3 : 2;
        int ty = y + 6 + (32 - (lines * 12 - 3)) / 2;
        Ui.text(Ui.trim(mc.getSession().getUsername(), colW - 52), tx, ty, Ui.WHITE);
        if (user != null) drawLinkedUser(user, tx, ty + 12, mouseX, mouseY, top, bottom);
        else Ui.text(Ui.trim(second, colW - 52), tx, ty + 12, secondColor);
        if (third != null) Ui.text(Ui.trim(third, colW - 52), tx, ty + 24, signedIn ? Ui.GOLD : Ui.GREY);
        y += PROFILE_H + 6;
        if (signedIn && memberLine == null && me != null) {
            enthusiasts.xPosition = x;
            enthusiasts.yPosition = y;
            enthusiasts.visible = true;
            y += 24;
        }
        y += 6;

        // SETTINGS
        Ui.sectionTitle(Ui.tr("packs.account.section.settings"), x, y, Ui.WHITE);
        y += 16;
        // Toggle rows: the label, then a vanilla ON or OFF button (made again only on a change).
        int toggles = (st.lookAtCard ? 1 : 0) | (st.sharePack ? 2 : 0) | (st.showIconsOnOthers ? 4 : 0);
        if (toggles != togglesState) {
            togglesState = toggles;
            Ui.toggle(share, st.sharePack);
            Ui.toggle(others, st.showIconsOnOthers);
            Ui.toggle(card, st.lookAtCard);
        }
        share.enabled = !Sharing.busy();
        Ui.text(shareLabel, x, y + 6, Ui.WHITE);
        place(share, x + colW - TOGGLE_W, y);
        y += 24;
        Ui.text(othersLabel, x, y + 6, Ui.WHITE);
        place(others, x + colW - TOGGLE_W, y);
        y += 24;
        Ui.text(cardLabel, x, y + 6, Ui.WHITE);
        place(card, x + colW - TOGGLE_W, y);
        y += 30;
        boolean offline = s.phase == AuthService.Phase.OFFLINE_ACCOUNT;
        sign.displayString = Ui.tr(signedIn ? "packs.account.sign_out" : "packs.account.sign_in");
        sign.packedFGColour = signedIn ? Ui.RED : 0;
        sign.enabled = s.phase != AuthService.Phase.WORKING;
        if (!offline) {
            place(sign, x, y);
            y += 24;
        }
        scroll.set(y - y0 + 10, bottom - top);
    }

    private void drawLinkedUser(String user, int x, int y, int mouseX, int mouseY, int top, int bottom) {
        if (!user.equals(linkText)) {
            // "Linked to <user>" split around the name, and the profile link, once per name.
            String template = Ui.tr("packs.account.linked_to", "\0");
            int split = template.indexOf('\0');
            linkText = user;
            linkPrefix = split >= 0 ? template.substring(0, split) : template + " ";
            linkSuffix = split >= 0 ? template.substring(split + 1) : "";
            linkUrl = Ui.userPage(user);
        }
        int cx = x;
        if (!linkPrefix.isEmpty()) {
            Ui.text(linkPrefix, cx, y, Ui.WHITE);
            cx += Ui.width(linkPrefix);
        }
        int uw = Ui.width(user);
        boolean inList = mouseY >= top && mouseY < bottom;
        boolean hovered = inList && mouseX >= cx && mouseX < cx + uw && mouseY >= y - 1 && mouseY < y + 10;
        // The username is a link: white with a gray underline, a white one while hovered.
        Ui.text(user, cx, y, Ui.WHITE);
        Gui.drawRect(cx, y + 9, cx + uw, y + 10, 0xFF000000 | (hovered ? Ui.WHITE : Ui.GREY));
        linkedUser = user;
        linkX0 = cx;
        linkY0 = y - 1;
        linkX1 = cx + uw;
        linkY1 = y + 10;
        if (hovered) screen.tip(linkUrl, mouseX, mouseY);
        cx += uw;
        if (!linkSuffix.isEmpty()) Ui.text(linkSuffix, cx, y, Ui.WHITE);
    }

    private static void place(GuiButton b, int x, int y) {
        b.xPosition = x;
        b.yPosition = y;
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
    public void action(GuiButton b) {
        final PacksCore core = LegacyClient.coreOrNull();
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
                // As the Packs Settings popup does it: flip the stored setting, nothing else.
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
        PacksCore core = LegacyClient.coreOrNull();
        if (core != null && listening) core.auth().removeListener(this);
        listening = false;
    }
}
