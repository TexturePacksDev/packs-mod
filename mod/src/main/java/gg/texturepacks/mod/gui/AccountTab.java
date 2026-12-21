package gg.texturepacks.mod.gui;

import gg.texturepacks.mod.gui.compat.Widgets;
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
import gg.texturepacks.mod.safety.SafeMode;
import gg.texturepacks.mod.social.Badges;
import gg.texturepacks.mod.social.Sharing;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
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
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Account: a column (at most 380 px) under the header with two groups. PROFILE: the player's head
 * and Minecraft name, the linked Packs account, Pack Enthusiasts status (gold text) or one button
 * to the site, on a flat panel. SETTINGS, the one place in the Packs screen for them: Share My Pack
 * (signed in only), Icons on Players and Look-at Card as ON/OFF rows, the gold Safe Mode recovery
 * button while Safe Mode is on (or waits for a restart), then Sign out across the column. Signed
 * out the profile is a short centered prompt and one green Sign in button. A short window first drops the sub-lines, then the group
 * titles; the shortest puts the profile on one row, tightens the gaps and moves Safe Mode into the
 * bottom row. A toggle's sub-line shows as a hover tooltip only once the row is too short to print it. Viewing the tab never runs the Mojang handshake: a stored sign-in is restored (with
 * the last /me, so nothing flashes a default). The Packs Settings popup holds the same toggles for
 * Mod Menu and NeoForge's config button; nothing here opens it.
 */
public final class AccountTab extends PacksTab {
    private static final int COL_MAX_W = 380;
    private static final int PAD = 8;
    private static final int HEAD_SIZE = 32;
    private static final int GAP = 8;
    private static final int ROW_GAP = 4;
    private static final int BUTTON_H = 20;
    private static final int LINE = 12;
    /** Space above the column, under the header. */
    private static final int TOP = 12;
    /** A group title row and the space under it. */
    private static final int TITLE_ROW = 14;
    private static final int TITLE_GAP = 4;
    /** Space between the two groups. */
    private static final int GROUP_GAP = 10;
    /** The shortest windows: smaller gaps between the rows and between the groups. */
    private static final int TIGHT_GAP = 4;
    private static final int TIGHT_GROUP_GAP = 6;
    /** Sign out label: a lighter red that reads on the stone button. */
    private static final int SIGN_OUT_RED = 0xFF6B6B;

    private final Screen screen;
    private final ProfileCard view;
    private final SleekButton signIn;
    private final SleekButton enthusiasts;
    private final SleekButton signOut;
    private final SleekButton safeMode;
    private final SleekToggle sharePack;
    private final SleekToggle iconsOnOthers;
    private final SleekToggle lookCard;
    /** The toggles' sub-lines as hover tooltips, used only when the rows are too short to print them. */
    private final Tooltip shareTip = Tooltip.create(Component.translatable("packs.settings.share_pack.tooltip"));
    private final Tooltip iconsTip = Tooltip.create(Component.translatable("packs.settings.show_icons.tooltip"));
    private final Tooltip lookTip = Tooltip.create(Component.translatable("packs.settings.look_card.tooltip"));
    private final SectionLabel profileTitle = new SectionLabel("packs.account.section.profile", "Profile");
    private final SectionLabel settingsTitle = new SectionLabel("packs.account.section.settings", "Settings");
    private AuthService.State state;
    private ScreenRectangle area = new ScreenRectangle(0, 0, 1, 1);

    private Component line1 = Component.empty();
    private int line1Color = Theme.TEXT_SECONDARY;
    private String linkedUser;
    private Component line2;
    private int line2Color = Theme.TEXT_SECONDARY;
    private Component narration = Component.empty();

    public AccountTab(Font font, Screen screen) {
        super(Component.translatable("packs.tab.account"));
        this.screen = screen;
        this.view = new ProfileCard(font);
        PacksCore core = PacksClient.coreOrNull();
        boolean share = core == null || core.settings().sharePack;
        boolean others = core == null || core.settings().showIconsOnOthers;
        boolean look = core == null || core.settings().lookAtCard;

        signIn = new SleekButton(150, BUTTON_H, Component.translatable("packs.account.sign_in"), Theme.Style.PRIMARY_GREEN, this::signIn);
        enthusiasts = new SleekButton(120, BUTTON_H, Component.translatable("packs.enthusiasts.get"), Theme.Style.GOLD,
                () -> Links.confirm(screen, Links.enthusiasts()));
        signOut = new SleekButton(150, BUTTON_H, Component.translatable("packs.account.sign_out").withColor(SIGN_OUT_RED),
                Theme.Style.SECONDARY, this::signOut);
        safeMode = new SleekButton(150, BUTTON_H, Component.translatable("packs.settings.safe_mode.leave"), Theme.Style.GOLD, () -> {
            SafeMode.clear();
            Narration.say(Component.translatable("packs.settings.safe_mode.restart"));
            syncSafeMode();
            doLayout(area);
        });
        safeMode.setTooltip(Tooltip.create(Component.translatable("packs.settings.safe_mode.tooltip")));

        sharePack = new SleekToggle(COL_MAX_W, 32,
                Component.translatable("packs.settings.share_pack"),
                Component.translatable("packs.settings.share_pack.tooltip"),
                share, Sharing::set);

        iconsOnOthers = new SleekToggle(COL_MAX_W, 32,
                Component.translatable("packs.settings.show_icons"),
                Component.translatable("packs.settings.show_icons.tooltip"),
                others, v -> {
            PacksCore c = PacksClient.coreOrNull();
            if (c != null) {
                c.editSettings(s -> s.showIconsOnOthers = v);
                Badges.clear();
            }
        });

        lookCard = new SleekToggle(COL_MAX_W, 32,
                Component.translatable("packs.settings.look_card"),
                Component.translatable("packs.settings.look_card.tooltip"),
                look, v -> {
            PacksCore c = PacksClient.coreOrNull();
            if (c != null) c.editSettings(s -> s.lookAtCard = v);
        });

        apply(core == null ? null : core.auth().state());
    }

    public void shown() {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null) return;
        syncToggles(core);
        AuthService auth = core.auth();
        apply(auth.state());
        if (auth.state().phase == AuthService.Phase.SIGNED_IN) auth.refreshMe();
        else auth.restore();
    }

    public void onAuthState(AuthService.State next) {
        String before = narration.getString();
        apply(next);
        PacksCore core = PacksClient.coreOrNull();
        if (core != null) syncToggles(core);
        if (!before.equals(narration.getString())) Narration.say(narration);
    }

    private void syncToggles(PacksCore core) {
        if (Sharing.busy()) return;
        if (sharePack.value() != core.settings().sharePack) sharePack.setValue(core.settings().sharePack);
        if (iconsOnOthers.value() != core.settings().showIconsOnOthers) iconsOnOthers.setValue(core.settings().showIconsOnOthers);
        if (lookCard.value() != core.settings().lookAtCard) lookCard.setValue(core.settings().lookAtCard);
    }

    /** The Safe Mode recovery button, as in the settings popup: shown while Safe Mode is on or waits for a restart. */
    private void syncSafeMode() {
        boolean on = SafeMode.on();
        Widgets.setShown(safeMode, on || SafeMode.restartNeeded());
        safeMode.active = on;
        safeMode.setMessage(Component.translatable(on ? "packs.settings.safe_mode.leave" : "packs.settings.safe_mode.restart"));
    }

    private AuthService.Phase phase() {
        return state == null ? AuthService.Phase.SIGNED_OUT : state.phase;
    }

    private void apply(AuthService.State next) {
        state = next;
        AuthService.Phase phase = phase();
        boolean signedIn = phase == AuthService.Phase.SIGNED_IN;
        AuthDtos.Me me = signedIn ? next.me : null;
        Widgets.setShown(signIn, phase == AuthService.Phase.SIGNED_OUT || phase == AuthService.Phase.ERROR);
        signIn.setMessage(Component.translatable(phase == AuthService.Phase.ERROR ? "packs.action.retry" : "packs.account.sign_in"));
        signIn.active = PacksClient.coreOrNull() != null;
        Widgets.setShown(enthusiasts, signedIn && me != null && !me.isMember());
        Widgets.setShown(sharePack, signedIn);
        Widgets.setShown(signOut, signedIn);
        syncSafeMode();
        prepareTexts(phase, me);
        doLayout(area);
    }

    private void prepareTexts(AuthService.Phase phase, AuthDtos.Me me) {
        PacksCore core = PacksClient.coreOrNull();
        boolean streamer = core != null && core.settings().streamerMode;
        line2 = null;
        linkedUser = null;
        line1Color = Theme.TEXT_SECONDARY;
        line2Color = Theme.TEXT_SECONDARY;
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
                    line2Color = Theme.GOLD;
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
                line2Color = Theme.RED;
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
        visitor.accept(profileTitle);
        visitor.accept(view);
        visitor.accept(enthusiasts);
        visitor.accept(signIn);
        visitor.accept(settingsTitle);
        visitor.accept(sharePack);
        visitor.accept(iconsOnOthers);
        visitor.accept(lookCard);
        visitor.accept(safeMode);
        visitor.accept(signOut);
    }

    @Override
    protected Component extraNarration() {
        return narration;
    }

    @Override
    public void doLayout(ScreenRectangle rect) {
        this.area = rect;
        int colW = Math.min(COL_MAX_W, Math.max(200, rect.width() - 32));
        int x = rect.left() + (rect.width() - colW) / 2;
        boolean signedIn = phase() == AuthService.Phase.SIGNED_IN;
        int toggles = Widgets.isShown(sharePack) ? 3 : 2;

        // The roomiest form that fits: 32 px rows with their sub-lines, then 22 px rows, then the
        // tight form (20 px rows, smaller gaps, the profile on one row, Safe Mode in the bottom row).
        int level = 0;
        int bodyH = bodyHeight(0, signedIn, toggles);
        if (TOP + bodyH > rect.height() - GAP) {
            level = 1;
            bodyH = bodyHeight(1, signedIn, toggles);
            if (4 + bodyH > rect.height() - 4) {
                level = 2;
                bodyH = bodyHeight(2, signedIn, toggles);
            }
        }
        boolean tight = level == 2;
        int toggleH = toggleHeight(level);
        int gap = tight ? TIGHT_GAP : GAP;
        // The 32 px rows print each sub-line, so a tooltip would repeat it; shorter rows hide it.
        boolean subLines = level == 0;
        sharePack.setTooltip(subLines ? null : shareTip);
        iconsOnOthers.setTooltip(subLines ? null : iconsTip);
        lookCard.setTooltip(subLines ? null : lookTip);
        boolean row = signedIn || tight;
        boolean safeInRow = tight && Widgets.isShown(safeMode);
        int profileH = view.measure(row);

        // Top aligned under the header; a window too short for the group titles drops them.
        boolean titles = !tight && TOP + 2 * (TITLE_ROW + TITLE_GAP) + bodyH <= rect.height() - GAP;
        int y = rect.top() + (titles ? TOP : Math.max(4, Math.min(TOP, rect.height() - bodyH - gap)));
        Widgets.setShown(profileTitle, titles);
        Widgets.setShown(settingsTitle, titles);

        if (titles) {
            profileTitle.place(x, y, colW);
            y += TITLE_ROW + TITLE_GAP;
        }
        view.setPosition(x, y);
        view.setWidth(colW);
        view.setHeight(profileH);
        if (Widgets.isShown(enthusiasts)) {
            int entW = Math.min(120, colW / 3);
            enthusiasts.setWidth(entW);
            enthusiasts.setHeight(BUTTON_H);
            enthusiasts.setPosition(x + colW - PAD - entW, y + PAD + (HEAD_SIZE - BUTTON_H) / 2);
        }
        view.prepare(row);
        y += profileH;

        if (Widgets.isShown(signIn)) {
            y += gap;
            signIn.setPosition(x, y);
            signIn.setWidth(colW);
            y += BUTTON_H;
        }
        y += tight ? TIGHT_GROUP_GAP : GROUP_GAP;

        if (titles) {
            settingsTitle.place(x, y, colW);
            y += TITLE_ROW + TITLE_GAP;
        }
        if (Widgets.isShown(sharePack)) {
            placeToggle(sharePack, x, y, colW, toggleH);
            y += toggleH + ROW_GAP;
        }
        placeToggle(iconsOnOthers, x, y, colW, toggleH);
        y += toggleH + ROW_GAP;
        placeToggle(lookCard, x, y, colW, toggleH);
        y += toggleH;
        if (Widgets.isShown(safeMode) && !safeInRow) {
            y += ROW_GAP;
            safeMode.setPosition(x, y);
            safeMode.setWidth(colW);
            y += BUTTON_H;
        }
        y += gap;

        // The bottom row: [Safe Mode] [Sign out], equal widths (empty when signed out).
        int count = (safeInRow ? 1 : 0) + (Widgets.isShown(signOut) ? 1 : 0);
        if (count == 0) return;
        int bw = (colW - (count - 1) * GAP) / count;
        int bx = x;
        if (safeInRow) {
            safeMode.setPosition(bx, y);
            safeMode.setWidth(bw);
            bx += bw + GAP;
        }
        if (Widgets.isShown(signOut)) {
            signOut.setPosition(bx, y);
            signOut.setWidth(x + colW - bx);
        }
    }

    private static int toggleHeight(int level) {
        return level == 0 ? 32 : level == 1 ? 22 : 20;
    }

    /** The column's height (without the group titles) at a layout level: 0 roomy, 1 compact, 2 tight. */
    private int bodyHeight(int level, boolean signedIn, int toggles) {
        boolean tight = level == 2;
        int gap = tight ? TIGHT_GAP : GAP;
        int h = view.measure(signedIn || tight);
        if (Widgets.isShown(signIn)) h += gap + BUTTON_H;
        h += tight ? TIGHT_GROUP_GAP : GROUP_GAP;
        h += toggles * toggleHeight(level) + (toggles - 1) * ROW_GAP;
        if (Widgets.isShown(safeMode) && !tight) h += ROW_GAP + BUTTON_H;
        boolean bottomRow = Widgets.isShown(signOut) || (tight && Widgets.isShown(safeMode));
        return bottomRow ? h + gap + BUTTON_H : h;
    }

    private static void placeToggle(SleekToggle toggle, int x, int y, int w, int h) {
        toggle.setPosition(x, y);
        toggle.setWidth(w);
        toggle.setHeight(h);
    }

    /** A group title (UPPERCASE white, Theme.sectionTitle) on its own 14 px row; not focusable, silent. */
    private static final class SectionLabel extends PacksWidget {
        private final String text;

        SectionLabel(String key, String fallback) {
            super(0, 0, 1, TITLE_ROW, Component.translatableWithFallback(key, fallback));
            this.text = getMessage().getString().toUpperCase(Locale.ROOT);
        }

        void place(int x, int y, int w) {
            setPosition(x, y);
            setWidth(w);
            setHeight(TITLE_ROW);
        }

        @Override
        protected void draw(Gfx g, int mouseX, int mouseY, float delta) {
            Theme.sectionTitle(g, getX(), getY() + (TITLE_ROW - 8) / 2, text);
        }

        @Override
        public ComponentPath nextFocusPath(FocusNavigationEvent event) {
            return null;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
        }
    }

    // ------------------------------------------------------------------ profile block

    /**
     * The profile block on a flat panel. Signed in (and in the shortest windows): one row, head
     * left, then the name, the linked account or sign-in state and the gold Enthusiast line.
     * Otherwise a centered prompt. Every string it draws is prepared in {@link #prepare} (layout),
     * so drawing allocates nothing.
     */
    private final class ProfileCard extends PacksWidget {
        private final Font font;
        private final List<FormattedCharSequence> tooltip = new ArrayList<FormattedCharSequence>(1);
        /** One row (head left, text right) rather than the centered prompt. */
        private boolean row;
        private int linkX;
        private int linkY;
        private int linkW;

        // Prepared texts
        private String nameText = "";
        private Component nameCentered = Component.empty();
        private String prefixText = "";
        private Component linkText = Component.empty();
        private String line1Text = "";
        private Component line1Centered = Component.empty();
        private String line2Text;
        private Component line2Centered;

        ProfileCard(Font font) {
            super(0, 0, COL_MAX_W, HEAD_SIZE + 2 * PAD, Component.translatable("packs.tab.account"));
            this.font = font;
        }

        /** The block's height in the current state, as one row or as the centered prompt. */
        int measure(boolean asRow) {
            if (asRow) return PAD + HEAD_SIZE + PAD;
            return PAD + HEAD_SIZE + 6 + LINE + LINE + (line2 != null ? LINE : 0) - 3 + PAD;
        }

        /** Trims and places every string for the current size and state. */
        void prepare(boolean asRow) {
            this.row = asRow;
            int x = getX();
            int y = getY();
            String name = Minecraft.getInstance().getUser().getName();
            linkW = 0;
            tooltip.clear();
            if (!asRow) {
                int room = Math.max(20, width - 2 * PAD);
                nameCentered = Component.literal(Ui.trim(font, name, room));
                line1Centered = Component.literal(Ui.trim(font, line1.getString(), room));
                line2Centered = line2 == null ? null : Component.literal(Ui.trim(font, line2.getString(), room));
                return;
            }
            int tx = x + PAD + HEAD_SIZE + 8;
            int room = Math.max(20, (Widgets.isShown(enthusiasts) ? enthusiasts.getX() - 8 : x + width - PAD) - tx);
            nameText = Ui.trim(font, name, room);
            int ly = textTop(y) + LINE;
            if (linkedUser != null) {
                String full = line1.getString();
                int idx = full.lastIndexOf(linkedUser);
                prefixText = idx >= 0 ? full.substring(0, idx) : "";
                int preW = font.width(prefixText);
                String shownUser = Ui.trim(font, linkedUser, Math.max(12, room - preW));
                linkText = Component.literal(shownUser).withStyle(ChatFormatting.UNDERLINE);
                linkX = tx + preW;
                linkY = ly;
                linkW = font.width(shownUser);
                tooltip.add(Component.literal(Links.userPage(linkedUser)).getVisualOrderText());
            } else {
                line1Text = Ui.trim(font, line1.getString(), room);
            }
            line2Text = line2 == null ? null : Ui.trim(font, line2.getString(), room);
        }

        /** Top of the first text line, the lines centred on the head. */
        private int textTop(int y) {
            int lines = line2 != null ? 3 : 2;
            return y + PAD + (HEAD_SIZE - (lines * LINE - 3)) / 2;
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
            Theme.panel(g, x, y, width, height);

            if (!row) {
                int cx = x + width / 2;
                int hy = y + PAD;
                Mc.playerFace(g, cx - HEAD_SIZE / 2, hy, HEAD_SIZE);
                int ty = hy + HEAD_SIZE + 6;
                g.centeredText(nameCentered, cx, ty, Theme.TEXT_PRIMARY);
                g.centeredText(line1Centered, cx, ty + LINE, line1Color);
                if (line2Centered != null) g.centeredText(line2Centered, cx, ty + 2 * LINE, line2Color);
                return;
            }

            int hx = x + PAD;
            int hy = y + PAD;
            Mc.playerFace(g, hx, hy, HEAD_SIZE);

            int tx = hx + HEAD_SIZE + 8;
            int ty = textTop(y);
            g.text(nameText, tx, ty, Theme.TEXT_PRIMARY, true);
            if (linkW > 0) {
                g.text(prefixText, tx, linkY, line1Color, true);
                g.text(linkText, linkX, linkY, Theme.TEXT_PRIMARY, true);
                if (overLink(mouseX, mouseY)) g.tooltip(tooltip, mouseX, mouseY);
            } else {
                g.text(line1Text, tx, ty + LINE, line1Color, true);
            }
            if (line2Text != null) g.text(line2Text, tx, ty + 2 * LINE, line2Color, true);
        }

        @Override
        public List<TestTarget> clickTargetsForTest() {
            return Collections.emptyList();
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
