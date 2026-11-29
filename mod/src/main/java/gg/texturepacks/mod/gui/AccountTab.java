package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.auth.Iso;
import gg.texturepacks.mod.get.SignIn;
import gg.texturepacks.mod.gui.compat.Gfx;
import gg.texturepacks.mod.gui.compat.Mc;
import gg.texturepacks.mod.gui.compat.PacksTab;
import gg.texturepacks.mod.gui.compat.PacksWidget;
import gg.texturepacks.mod.gui.compat.Widgets;
import gg.texturepacks.mod.social.Badges;
import gg.texturepacks.mod.social.Sharing;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.FocusNavigationEvent;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Account: the player's head and Minecraft name, the linked Packs account, Pack Enthusiasts
 * status (gold) or one button to the site, Share My Pack, Icons on Players, Settings and
 * Sign out. Viewing the tab never runs the Mojang handshake: a stored sign-in is restored
 * (with the last /me, so nothing flashes a default), otherwise one Sign in button does it.
 */
public final class AccountTab extends PacksTab {
    private static final int BUTTON_W = 150;
    private static final int COLUMN_GAP = 10;
    private static final int ROW = 24;
    private static final int COLUMN_W = 2 * BUTTON_W + COLUMN_GAP;
    private static final int HEAD_BLOCK = 32;

    private final Screen screen;
    private final View view;
    private final Button signIn;
    private final Button enthusiasts;
    private final Button settings;
    private final Button signOut;
    private final CycleButton<Boolean> sharePack;
    private final CycleButton<Boolean> iconsOnOthers;
    private AuthService.State state;
    private ScreenRectangle area = new ScreenRectangle(0, 0, 1, 1);

    // Prepared texts (built in apply, never per frame).
    private Component line1 = Component.empty();
    private int line1Color = Colors.SECONDARY;
    private String linkedUser;
    private Component line2;
    private int line2Color = Colors.SECONDARY;
    private Component narration = Component.empty();

    public AccountTab(Font font, Screen screen) {
        super(Component.translatable("packs.tab.account"));
        this.screen = screen;
        this.view = new View(font);
        PacksCore core = PacksClient.coreOrNull();
        boolean share = core == null || core.settings().sharePack;
        boolean others = core == null || core.settings().showIconsOnOthers;
        signIn = Button.builder(Component.translatable("packs.account.sign_in"), b -> signIn()).width(BUTTON_W).build();
        enthusiasts = Button.builder(Component.translatable("packs.enthusiasts.get"), b -> Links.confirm(screen, Links.enthusiasts()))
                .width(BUTTON_W).build();
        settings = Button.builder(Component.translatable("packs.settings.title"), b -> Screens.set(Minecraft.getInstance(), new PacksSettingsScreen(screen)))
                .width(BUTTON_W).build();
        signOut = Button.builder(Component.translatable("packs.account.sign_out"), b -> signOut()).width(BUTTON_W).build();
        // Toggles start from the saved settings (never a default that then flips).
        sharePack = Widgets.toggle(Component.translatable("packs.settings.share_pack"), share,
                Component.translatable("packs.settings.share_pack.tooltip"), BUTTON_W, (b, v) -> Sharing.set(v));
        iconsOnOthers = Widgets.toggle(Component.translatable("packs.settings.show_icons"), others,
                Component.translatable("packs.settings.show_icons.tooltip"), BUTTON_W, (b, v) -> {
                    PacksCore c = PacksClient.coreOrNull();
                    if (c != null) {
                        c.editSettings(s -> s.showIconsOnOthers = v);
                        Badges.clear();
                    }
                });
        apply(core == null ? null : core.auth().state());
    }

    /** The tab was selected or the screen opened: restore a stored sign-in and refresh /me. */
    public void shown() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return;
        syncToggles(core);
        AuthService auth = core.auth();
        apply(auth.state());
        if (auth.state().phase == AuthService.Phase.SIGNED_IN) auth.refreshMe();
        else auth.restore();
    }

    /** Auth changed (main thread). */
    public void onAuthState(AuthService.State next) {
        String before = narration.getString();
        apply(next);
        PacksCore core = PacksClient.coreOrNull();
        if (core != null) syncToggles(core);
        if (!before.equals(narration.getString())) Narration.say(narration);
    }

    private void syncToggles(PacksCore core) {
        if (Sharing.busy()) return;
        if (sharePack.getValue() != core.settings().sharePack) sharePack.setValue(core.settings().sharePack);
        if (iconsOnOthers.getValue() != core.settings().showIconsOnOthers) iconsOnOthers.setValue(core.settings().showIconsOnOthers);
    }

    private void apply(AuthService.State next) {
        state = next;
        AuthService.Phase phase = next == null ? AuthService.Phase.SIGNED_OUT : next.phase;
        boolean signedIn = phase == AuthService.Phase.SIGNED_IN;
        AuthDtos.Me me = signedIn ? next.me : null;
        signIn.visible = phase == AuthService.Phase.SIGNED_OUT || phase == AuthService.Phase.ERROR;
        signIn.setMessage(Component.translatable(phase == AuthService.Phase.ERROR ? "packs.action.retry" : "packs.account.sign_in"));
        signIn.active = PacksClient.coreOrNull() != null;
        // Only once membership is known: a member never sees the button flash.
        enthusiasts.visible = signedIn && me != null && !me.isMember();
        sharePack.visible = signedIn;
        signOut.visible = signedIn;
        prepareTexts(phase, me);
        doLayout(area);
    }

    /** Builds every string the frame draws, once per state change. */
    private void prepareTexts(AuthService.Phase phase, AuthDtos.Me me) {
        PacksCore core = PacksClient.coreOrNull();
        boolean streamer = core != null && core.settings().streamerMode;
        line2 = null;
        linkedUser = null;
        line1Color = Colors.SECONDARY;
        line2Color = Colors.SECONDARY;
        switch (phase) {
            case SIGNED_IN: {
                String user = me != null && me.user != null ? me.user.username : null;
                boolean showUser = user != null && !user.isEmpty() && !streamer;
                linkedUser = showUser ? user : null;
                line1 = showUser ? Component.translatable("packs.account.linked_to", user)
                        : Component.translatable("packs.account.linked");
                if (me != null && me.isMember()) {
                    long until = me.membership.until == null ? 0 : Iso.parseMillis(me.membership.until, 0);
                    line2 = until > 0
                            ? Component.translatable("packs.account.member_until", DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(new Date(until)))
                            : Component.translatable("packs.account.member");
                    line2Color = Colors.GOLD;
                }
                break;
            }
            case OFFLINE_ACCOUNT:
                line1 = Component.translatable("packs.account.offline");
                line2 = Component.translatable("packs.get.offline_account");
                break;
            case WORKING:
            case LINK_REQUIRED:
                line1 = Component.translatable("packs.get.signing_in");
                break;
            case ERROR:
                line1 = Component.translatable("packs.account.signed_out");
                line2 = Component.translatable(errorKey(state.errorCode));
                line2Color = Colors.ERROR;
                break;
            default:
                line1 = Component.translatable("packs.account.signed_out");
                break;
        }
        List<Component> parts = new ArrayList<Component>(3);
        parts.add(Component.literal(Minecraft.getInstance().getUser().getName()));
        parts.add(line1);
        if (line2 != null) parts.add(line2);
        narration = CommonComponents.joinForNarration(parts.toArray(new Component[0]));
    }

    private void signIn() {
        SignIn.ensure(new SignIn.Result() {
            @Override
            public void signedIn() {
                PacksCore core = PacksClient.coreOrNull();
                if (core != null) apply(core.auth().state());
            }

            @Override
            public void failed(AuthService.State failed) {
                apply(failed);
            }
        });
    }

    private void signOut() {
        PacksCore core = PacksClient.coreOrNull();
        if (core != null) core.auth().signOut();
    }

    @Override
    public void visitChildren(Consumer<AbstractWidget> visitor) {
        visitor.accept(view);
        visitor.accept(signIn);
        visitor.accept(enthusiasts);
        visitor.accept(sharePack);
        visitor.accept(iconsOnOthers);
        visitor.accept(settings);
        visitor.accept(signOut);
    }

    /** Spoken when the tab is selected: the account and status shown in the drawn part. */
    @Override
    protected Component extraNarration() {
        return narration;
    }

    @Override
    public void doLayout(ScreenRectangle rect) {
        this.area = rect;
        int x = rect.left() + (rect.width() - COLUMN_W) / 2;
        int right = x + BUTTON_W + COLUMN_GAP;
        int y = rect.top() + 12;
        view.setPosition(x, y);
        view.setWidth(COLUMN_W);
        view.setHeight(HEAD_BLOCK);
        enthusiasts.setPosition(right, y + 6);
        y += HEAD_BLOCK + 12;
        AuthService.Phase phase = state == null ? AuthService.Phase.SIGNED_OUT : state.phase;
        if (phase == AuthService.Phase.SIGNED_IN) {
            place(sharePack, x, y);
            place(iconsOnOthers, right, y);
            y += ROW;
            place(settings, x, y);
            place(signOut, right, y);
        } else if (signIn.visible) {
            place(signIn, x, y);
            place(iconsOnOthers, right, y);
            y += ROW;
            place(settings, x, y);
        } else {
            place(iconsOnOthers, x, y);
            place(settings, right, y);
        }
    }

    private static void place(AbstractWidget w, int x, int y) {
        w.setPosition(x, y);
    }

    // ------------------------------------------------------------------ the drawn part

    /** Head, names and status lines. The linked username opens the profile on texturepacks.gg. */
    private final class View extends PacksWidget {
        private static final int LINK_COLOR = 0xFF54D7FF;
        private static final int LINK_HOVER = 0xFF9BEBFF;

        private final Font font;
        private final List<FormattedCharSequence> tooltip = new ArrayList<FormattedCharSequence>(1);
        private String nameShown = "";
        private String nameSource;
        private int nameRoom = -1;
        private String line1Shown = "";
        private Component line1Source;
        private int line1Room = -1;
        private String linkPrefix = "";
        private String linkName = "";
        private int linkX;
        private int linkY;
        private int linkW;

        View(Font font) {
            super(0, 0, COLUMN_W, HEAD_BLOCK, Component.translatable("packs.tab.account"));
            this.font = font;
        }

        private boolean overLink(double mx, double my) {
            return linkedUser != null && linkW > 0 && mx >= linkX && mx <= linkX + linkW && my >= linkY - 1 && my <= linkY + 10;
        }

        @Override
        protected boolean mouseDown(double mx, double my, int button) {
            if (button == 0 && overLink(mx, my)) {
                click();
                Links.confirm(screen, Links.userPage(linkedUser));
                return true;
            }
            return false;
        }

        @Override
        protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
            int x = getX();
            int y = getY();
            Mc.playerFace(g, x, y, 32);
            int tx = x + 40;
            // Room up to the Get Pack Enthusiasts button when it is there.
            int room = (enthusiasts.visible ? BUTTON_W + COLUMN_GAP : width) - 44;
            String name = Minecraft.getInstance().getUser().getName();
            if (!name.equals(nameSource) || room != nameRoom) {
                nameSource = name;
                nameRoom = room;
                nameShown = Ui.trim(font, name, room);
            }
            if (line1 != line1Source || room != line1Room) {
                line1Source = line1;
                line1Room = room;
                line1Shown = Ui.trim(font, line1.getString(), room);
                linkPrefix = "";
                linkName = "";
                if (linkedUser != null) {
                    String full = line1.getString();
                    int idx = full.lastIndexOf(linkedUser);
                    if (idx >= 0) {
                        String pre = full.substring(0, idx);
                        int preW = font.width(pre);
                        if (preW < room - 12) {
                            linkPrefix = pre;
                            linkName = Ui.trim(font, linkedUser, room - preW);
                        }
                    }
                }
            }
            g.text(nameShown, tx, y + 1, Colors.TEXT, true);
            if (linkedUser != null && !linkName.isEmpty()) {
                int ly = y + 12;
                int preW = font.width(linkPrefix);
                linkX = tx + preW;
                linkY = ly;
                linkW = font.width(linkName);
                boolean hover = overLink(mouseX, mouseY);
                g.text(linkPrefix, tx, ly, line1Color, true);
                Component linkComp = Component.literal(linkName).withStyle(ChatFormatting.UNDERLINE);
                g.text(linkComp, linkX, ly, hover ? LINK_HOVER : LINK_COLOR, true);
                if (hover) {
                    tooltip.clear();
                    tooltip.add(Component.literal(Links.userPage(linkedUser)).getVisualOrderText());
                    g.tooltip(tooltip, mouseX, mouseY);
                }
            } else {
                linkW = 0;
                g.text(line1Shown, tx, y + 12, line1Color, true);
            }
            if (line2 != null) g.text(line2, tx, y + 23, line2Color, true);
        }

        @Override
        public ComponentPath nextFocusPath(FocusNavigationEvent event) {
            return null;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            output.add(NarratedElementType.TITLE, narration);
        }
    }

    static String errorKey(String code) {
        if (code == null) return "packs.error.generic";
        switch (code) {
            case "not-verified":
            case AuthService.ERR_JOIN:
                return "packs.get.not_verified";
            case "mojang-unavailable":
                return "packs.get.mojang_down";
            case AuthService.ERR_MULTIPLAYER_OFF:
                return "packs.get.multiplayer_off";
            case AuthService.ERR_BANNED:
                return "packs.get.banned";
            case AuthService.ERR_LINK_EXPIRED:
                return "packs.link.expired";
            case AuthService.ERR_LINK_DENIED:
                return "packs.link.denied";
            case ApiException.OFFLINE:
                return "packs.error.offline";
            default:
                return "packs.error.generic";
        }
    }
}
