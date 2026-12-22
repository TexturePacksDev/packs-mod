package gg.texturepacks.mod.get;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.apply.PackApplier;
import gg.texturepacks.mod.apply.SeeThroughGuard;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.install.Installer;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.install.SeeThrough;
import gg.texturepacks.mod.core.ui.InstallPolicy;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.gui.Snackbar;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One pack's Get, from the click to the pack being live (SPEC section 4, "Get button states"):
 * <pre>
 * IDLE -click-> (installed file for this version? APPLYING)
 *            -> SIGNING_IN (silent handshake, LinkScreen when needed, resumes after linking)
 *            -> STARTING (install call) -> PREPARING (server converting, its eta)
 *            -> DOWNLOADING (bytes, %) -> APPLYING (verify, one reload) -> DONE
 *            any step -> ERROR (code, the API error with limits when there is one)
 * </pre>
 * Flows live for the game session per pack and colour (a recolor is its own flow), so leaving the
 * pack page and coming back shows the running one. Main thread only; workers report through the
 * core's main-thread hand-off.
 */
public final class GetFlow {
    public enum Stage { IDLE, SIGNING_IN, STARTING, PREPARING, DOWNLOADING, APPLYING, DONE, ERROR }

    /** Client-side problem codes (server codes pass through as they are). */
    public static final String OFFLINE_ACCOUNT = "offline-account";
    public static final String NOT_A_PACK = "not-a-pack";
    public static final String DISABLED = "install-disabled";
    /** The server's code for packs that are listed but never handed out (ModCard.exclusive). */
    public static final String EXCLUSIVE = "exclusive";

    private static final Map<String, GetFlow> FLOWS = new HashMap<String, GetFlow>();

    /** The pack's card: replaced by a newer one while the flow is idle (an update arrived). */
    public ModCard card;
    /** Recolor target (a site colour name or 6 hex digits), or null for the pack as it is. */
    public final String color;
    private Stage stage = Stage.IDLE;
    private long stageSince = System.currentTimeMillis();
    private long clickNanos;
    private float progress;
    private Integer eta;
    private Integer position;
    private String errorCode;
    private ApiException apiError;
    private Installer.Job job;
    private boolean authRetried;
    /** Bumped on every change, so screens rebuild their status only when something changed. */
    private int version;
    private long libMs;
    private long authMs;
    private long authStartNanos;
    private long seeThroughMs;
    private long applyStartNanos;
    private int reloadsBeforeApply;
    private boolean localHit;
    private boolean timingLogged;

    private GetFlow(ModCard card, String color) {
        this.card = card;
        this.color = color;
    }

    private static String key(String slug, String color) {
        return color == null ? slug : slug + "|" + color.toLowerCase(Locale.ROOT);
    }

    /** The flow of a pack as it is, created on first use. */
    public static GetFlow of(ModCard card) {
        return of(card, null);
    }

    /**
     * The flow of a pack in a colour (null for the pack as it is), created on first use. A flow
     * that is not running takes a newer card, so an update found later in the session downloads
     * the new file instead of re-applying the old one.
     */
    public static GetFlow of(ModCard card, String color) {
        String key = key(card.slug, color);
        GetFlow flow = FLOWS.get(key);
        if (flow == null) {
            flow = new GetFlow(card, color);
            FLOWS.put(key, flow);
        } else if (!flow.running() && card != flow.card
                && (card.updated > flow.card.updated || (flow.card.thumb == null && card.thumb != null))) {
            flow.card = card;
        }
        return flow;
    }

    /** True while any Get (any pack, any colour) is running (tests wait on it). */
    public static boolean anyRunning() {
        for (GetFlow f : FLOWS.values()) if (f.running()) return true;
        return false;
    }

    /** The flow of a slug (pack as it is) if one ever started. */
    public static GetFlow peek(String slug) {
        return FLOWS.get(slug);
    }

    /** The flow of a slug in a colour if one ever started. */
    public static GetFlow peek(String slug, String color) {
        return FLOWS.get(key(slug, color));
    }

    public Stage stage() {
        return stage;
    }

    /** Changes with every stage, progress or error change (cheap "did anything change" check). */
    public int version() {
        return version;
    }

    /** Milliseconds in the current stage (the "Starting" label waits a moment so fast answers never flash it). */
    public long stageMillis() {
        return System.currentTimeMillis() - stageSince;
    }

    public float progress() {
        return progress;
    }

    public Integer eta() {
        return eta;
    }

    public Integer position() {
        return position;
    }

    public String errorCode() {
        return errorCode;
    }

    public ApiException apiError() {
        return apiError;
    }

    public boolean running() {
        return stage != Stage.IDLE && stage != Stage.DONE && stage != Stage.ERROR;
    }

    private void set(Stage next) {
        if (stage != next) stageSince = System.currentTimeMillis();
        stage = next;
        version++;
        if (next == Stage.DONE) logSummary(localHit ? "done,cached" : "done");
    }

    // ------------------------------------------------------------------ start

    /** The Get click. */
    public void start() {
        if (running()) return;
        final PacksCore core = PacksClient.coreOrNull();
        if (core == null) return;
        clickNanos = System.nanoTime();
        errorCode = null;
        apiError = null;
        authRetried = false;
        progress = 0;
        eta = null;
        position = null;
        job = null;
        libMs = 0;
        authMs = 0;
        authStartNanos = 0;
        seeThroughMs = 0;
        applyStartNanos = 0;
        reloadsBeforeApply = 0;
        localHit = false;
        timingLogged = false;
        set(Stage.STARTING);
        final int fmt = core.game().packFormat();
        final ModCard wanted = card;
        // Fast path: if the in-memory library has no matching entry for this pack/format/colour,
        // skip the worker round-trip and start installing on this click.
        if (!hasInstalledCandidate(core, wanted.slug, fmt, color, card.updated)) {
            afterLocalCheck(core, null);
            return;
        }
        final File dir = core.game().resourcePacksDir();
        final long libStart = System.nanoTime();
        // An install of this pack (and colour) for this version already on disk: apply it, no network, no cap.
        // Not an install worker: this short look must not wait behind a running download.
        core.executors().decode(gg.texturepacks.mod.core.tasks.PacksExecutors.PRIORITY_API, () -> {
            final Library.Entry entry = core.library().installed(wanted.slug, fmt, color, dir);
            Minecraft.getInstance().execute(() -> {
                libMs = elapsedMs(libStart);
                afterLocalCheck(core, entry);
            });
            return null;
        });
    }

    private static boolean hasInstalledCandidate(PacksCore core, String slug, int fmt, String color, long updated) {
        for (Library.Entry e : core.library().allOf(slug)) {
            if (e.fmt != fmt) continue;
            if (color == null ? e.color != null : !color.equals(e.color)) continue;
            if (updated <= 0 || e.updated >= updated) return true;
        }
        return false;
    }

    private void afterLocalCheck(final PacksCore core, final Library.Entry entry) {
        if (entry != null && (card.updated <= 0 || entry.updated >= card.updated)) {
            localHit = true;
            applyFile(core, entry.file, null, -1L);
        } else if (card.exclusive) {
            // Listed but never handed out: no sign-in, no install call (it would answer 403).
            fail(EXCLUSIVE, null);
        } else if (!core.config().features.install || (color != null && !core.config().features.recolor)) {
            fail(DISABLED, null);
        } else if (InstallPolicy.requiresSignIn(color)) {
            signInThenInstall(core);
        } else {
            install(core);
        }
    }

    private void signInThenInstall(final PacksCore core) {
        authStartNanos = System.nanoTime();
        if (!(core.auth().state().phase == AuthService.Phase.SIGNED_IN && core.auth().hasToken())) set(Stage.SIGNING_IN);
        SignIn.ensure(new SignIn.Result() {
            @Override
            public void signedIn() {
                if (authStartNanos != 0L) {
                    authMs += elapsedMs(authStartNanos);
                    authStartNanos = 0L;
                }
                install(core);
            }

            @Override
            public void resumedAfterLink() {
                // The toast's "applied in" counts from here: the time spent in the browser is not ours.
                clickNanos = System.nanoTime();
                authStartNanos = clickNanos;
                authMs = 0;
            }

            @Override
            public void failed(AuthService.State state) {
                if (authStartNanos != 0L) {
                    authMs += elapsedMs(authStartNanos);
                    authStartNanos = 0L;
                }
                if (state != null && state.phase == AuthService.Phase.OFFLINE_ACCOUNT) {
                    fail(OFFLINE_ACCOUNT, null);
                } else if (state == null || state.phase == AuthService.Phase.SIGNED_OUT) {
                    logSummary("cancelled");
                    set(Stage.IDLE); // the player closed the link screen (or it was replaced)
                } else {
                    fail(state.errorCode == null ? Installer.Failure.FAILED : state.errorCode, null);
                }
            }
        });
    }

    private void install(final PacksCore core) {
        set(Stage.STARTING);
        core.installer().configureSeeThrough(SeeThroughGuard.textureAlpha(), false);
        job = core.installer().install(card.slug, title(), core.game().packFormat(), color, card.updated, this::onJob);
    }

    /** The pack's title, with the colour for a recolor ("Dewier 140k (Red)", "Dewier 140k (#2fd6e0)"). */
    public String title() {
        if (color == null) return card.title;
        return Component.translatable("packs.recolor.titled", card.title, colorName(color)).getString();
    }

    /** A recolor's colour as shown: the site colour's name ("Red") or "#2fd6e0". */
    public static String colorName(String color) {
        if (color == null) return "";
        return color.matches("[0-9a-fA-F]{6}") ? "#" + color.toLowerCase(Locale.ROOT)
                : Component.translatable("packs.color." + color).getString();
    }

    private void onJob(Installer.Job update) {
        if (update != job) return;
        switch (update.phase()) {
            case REQUESTING:
                set(Stage.STARTING);
                break;
            case WAITING_SERVER:
                eta = update.etaSeconds();
                position = update.queuePosition();
                set(Stage.PREPARING);
                break;
            case DOWNLOADING:
                progress = update.progress();
                set(Stage.DOWNLOADING);
                break;
            case VERIFYING:
                progress = 1f;
                set(Stage.APPLYING);
                break;
            case DONE:
                PacksCore core = PacksClient.coreOrNull();
                if (core != null) applyFile(core, update.result().file, update.seeThrough(), update.timings().seeThroughMs);
                break;
            case FAILED:
                Installer.Failure f = update.failure();
                boolean unauthorized = f.api != null && f.api.isUnauthorized();
                PacksCore c = PacksClient.coreOrNull();
                if (unauthorized && !authRetried && c != null
                        && InstallPolicy.shouldRetryAuth(color, c.auth().state().phase)) {
                    // A signed-in token expired/was revoked (or recolor needs sign-in): one fresh handshake, then again.
                    authRetried = true;
                    signInThenInstall(c);
                } else {
                    fail(f.code, f.api);
                }
                break;
            case CANCELLED:
                logSummary("cancelled");
                set(Stage.IDLE);
                break;
            default:
                break;
        }
    }

    /**
     * Applies the file with one reload (a full pack replaces the other full packs, an overlay goes
     * on top). Older files of the same pack, format and colour swap
     * out (and are deleted unless Keep Old Versions is on); installs made for other game versions
     * (a shared .minecraft) and other colours are never touched.
     */
    private void applyFile(final PacksCore core, final String file, final SeeThrough.Report precomputed, final long precomputedMs) {
        set(Stage.APPLYING);
        progress = 1f;
        final long stStart = System.nanoTime();
        // Packs that make solid blocks see-through are asked about once (some servers ban them).
        SeeThroughGuard.beforeApply(core, file, title(), precomputed, precomputedMs, ok -> {
            seeThroughMs = precomputed != null ? precomputedMs : elapsedMs(stStart);
            if (ok) {
                applyStartNanos = System.nanoTime();
                reloadsBeforeApply = PackApplier.get().reloads();
                applyChecked(core, file);
            } else {
                logSummary("declined-seethrough");
                set(Stage.IDLE); // installed, not applied: the button offers Apply
            }
        });
    }

    private void applyChecked(PacksCore core, final String file) {
        keepCard(core, card);
        int fmt = core.game().packFormat();
        List<String> older = new ArrayList<String>();
        for (Library.Entry e : core.library().allOf(card.slug)) {
            if (e.file.equalsIgnoreCase(file) || e.fmt != fmt) continue;
            if (color == null ? e.color != null : !color.equalsIgnoreCase(String.valueOf(e.color))) continue;
            older.add(e.file);
        }
        boolean deleteOld = !core.settings().keepOldVersions;
        final String title = title();
        boolean ok = PackApplier.get().apply(file, title, older, deleteOld, clickNanos, (changed, ms) -> {
            if (!PackApplier.get().isSelected(file)) {
                // The reload's own folder scan did not take the file as a pack.
                Log.warn("the game did not accept " + file + " as a resource pack");
                fail(NOT_A_PACK, null);
                return;
            }
            set(Stage.DONE);
            Snackbar.show(card.slug, Component.translatable("packs.snackbar.applied", title), true);
        });
        if (!ok) {
            Log.warn("the game did not accept " + file + " as a resource pack");
            fail(NOT_A_PACK, null);
        }
    }

    /**
     * The card goes into the Library with the install: the Downloads row paints offline, and the
     * overlay tag (recolors share the pack's card) is there when the apply checks it on the same
     * thread right after.
     */
    private static void keepCard(final PacksCore core, final ModCard card) {
        core.executors().io(() -> {
            try {
                core.library().remember(card);
                core.downloads().refresh(core);
            } catch (java.io.IOException e) {
                Log.debug("could not keep the card: " + e);
            }
        });
    }

    private void fail(String code, ApiException api) {
        logSummary("failed:" + code);
        errorCode = code;
        apiError = api;
        set(Stage.ERROR);
    }

    /** One diagnostic line per Get with the milliseconds spent in every stage. */
    private void logSummary(String outcome) {
        if (timingLogged || clickNanos == 0L) return;
        timingLogged = true;
        long totalMs = elapsedMs(clickNanos);
        Installer.Timings t = job == null ? null : job.timings();
        long apiMs = t == null ? 0L : t.installApiMs;
        int apiCalls = t == null ? 0 : t.installCalls;
        long dlMs = t == null ? 0L : t.downloadMs;
        long dlBytes = t == null ? 0L : t.downloadBytes;
        long verifyMs = t == null ? 0L : t.verifyMs;
        long stMs = seeThroughMs > 0L ? seeThroughMs : (t == null ? 0L : t.seeThroughMs);
        long moveMs = t == null ? 0L : t.finalizeMs;
        long reloadMs = 0L;
        long queueMs = 0L;
        if (applyStartNanos != 0L) {
            long applyTotalMs = elapsedMs(applyStartNanos);
            if (PackApplier.get().reloads() > reloadsBeforeApply) {
                reloadMs = Math.max(0L, PackApplier.get().lastReloadMs());
            }
            queueMs = Math.max(0L, applyTotalMs - reloadMs);
        }
        String label = color == null ? card.slug : card.slug + ":" + color;
        Log.info("Packs: get " + Log.safe(label) + " (" + outcome + ") total=" + totalMs + "ms"
                + " lib=" + libMs + "ms auth=" + authMs + "ms"
                + " api=" + apiMs + "ms(" + apiCalls + ")"
                + " dl=" + dlMs + "ms(" + dlBytes + "B)"
                + " verify=" + verifyMs + "ms st=" + stMs + "ms move=" + moveMs + "ms"
                + " queue=" + queueMs + "ms reload=" + reloadMs + "ms");
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    /** Back to the plain Get button (after the player read an error, or for a new try). */
    public void reset() {
        if (running()) return;
        errorCode = null;
        apiError = null;
        set(Stage.IDLE);
    }

    public void cancel() {
        if (job != null) job.cancel();
    }
}
