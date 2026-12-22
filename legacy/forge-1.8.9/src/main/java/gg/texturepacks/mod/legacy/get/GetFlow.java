package gg.texturepacks.mod.legacy.get;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.install.Installer;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.install.SeeThrough;
import gg.texturepacks.mod.core.ui.InstallPolicy;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.legacy.LegacyClient;
import gg.texturepacks.mod.legacy.apply.LegacyApplier;
import gg.texturepacks.mod.legacy.apply.SeeThroughGuard;
import gg.texturepacks.mod.legacy.gui.Snackbar;
import gg.texturepacks.mod.legacy.gui.Ui;
import net.minecraft.client.Minecraft;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One pack's Get on 1.8.9, from the click to the pack being live (the same states as the modern
 * GetFlow): IDLE, SIGNING_IN (silent handshake, LinkScreen when needed), STARTING, PREPARING
 * (server converting, its eta), DOWNLOADING (bytes, %), APPLYING (one Applying frame, then the
 * synchronous reload), DONE; any step can end in ERROR. Flows live for the game session per pack
 * and colour. Client thread only.
 */
public final class GetFlow {
    public enum Stage { IDLE, SIGNING_IN, STARTING, PREPARING, DOWNLOADING, APPLYING, DONE, ERROR }

    public static final String OFFLINE_ACCOUNT = "offline-account";
    public static final String NOT_A_PACK = "not-a-pack";
    /** The game could not load the textures and turned every pack off (Packs put the others back). */
    public static final String TEXTURES_FAILED = "textures-failed";
    public static final String DISABLED = "install-disabled";
    public static final String EXCLUSIVE = "exclusive";

    private static final Map<String, GetFlow> FLOWS = new HashMap<String, GetFlow>();

    public ModCard card;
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

    public static GetFlow of(ModCard card) {
        return of(card, null);
    }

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

    public static GetFlow peek(String slug) {
        return FLOWS.get(slug);
    }

    /** The flow of a pack in a colour (null colour: the pack as it is), or null. */
    public static GetFlow peek(String slug, String color) {
        return FLOWS.get(key(slug, color));
    }

    public Stage stage() {
        return stage;
    }

    public int version() {
        return version;
    }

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

    private static int starts;

    /** How many Gets were started (smoke checks). */
    public static int starts() {
        return starts;
    }

    /** The Get click. */
    public void start() {
        if (running()) return;
        final PacksCore core = LegacyClient.coreOrNull();
        if (core == null) return;
        starts++;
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
        if (!hasInstalledCandidate(core, wanted.slug, fmt, color, card.updated)) {
            afterLocalCheck(core, null);
            return;
        }
        final File dir = core.game().resourcePacksDir();
        final long libStart = System.nanoTime();
        // An install of this pack for this version already on disk: apply it, no network, no cap.
        // Not an install worker: this short look must not wait behind a running download.
        core.executors().decode(gg.texturepacks.mod.core.tasks.PacksExecutors.PRIORITY_API, new java.util.concurrent.Callable<Void>() {
            @Override
            public Void call() {
                final Library.Entry entry = core.library().installed(wanted.slug, fmt, color, dir);
                Minecraft.getMinecraft().addScheduledTask(new Runnable() {
                    @Override
                    public void run() {
                        libMs = elapsedMs(libStart);
                        afterLocalCheck(core, entry);
                    }
                });
                return null;
            }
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
                    set(Stage.IDLE);
                } else {
                    fail(state.errorCode == null ? Installer.Failure.FAILED : state.errorCode, null);
                }
            }
        });
    }

    private void install(final PacksCore core) {
        set(Stage.STARTING);
        core.installer().configureSeeThrough(SeeThroughGuard.TEXTURE_ALPHA, SeeThroughGuard.LEGACY_MODELS);
        job = core.installer().install(card.slug, title(), core.game().packFormat(), color, card.updated, new Installer.Listener() {
            @Override
            public void onUpdate(Installer.Job update) {
                onJob(update);
            }
        });
    }

    /** The pack's title, with the colour for a recolor. */
    public String title() {
        if (color == null) return card.title;
        return Ui.tr("packs.recolor.titled", card.title, colorName(color));
    }

    /** A recolor's colour as shown: the site colour's name ("Red") or "#2fd6e0". */
    public static String colorName(String color) {
        if (color == null) return "";
        return color.matches("[0-9a-fA-F]{6}") ? "#" + color.toLowerCase(Locale.ROOT) : Ui.tr("packs.color." + color);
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
                PacksCore core = LegacyClient.coreOrNull();
                if (core != null) applyFile(core, update.result().file, update.seeThrough(), update.timings().seeThroughMs);
                break;
            case FAILED:
                Installer.Failure f = update.failure();
                boolean unauthorized = f.api != null && f.api.isUnauthorized();
                PacksCore c = LegacyClient.coreOrNull();
                if (unauthorized && !authRetried && c != null && InstallPolicy.shouldRetryAuth(color, c.auth().state().phase)) {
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
     * Applies the file with one reload; older files of this pack, format and colour swap out.
     * A pack that makes solid blocks see-through is asked about first (SeeThroughGuard); when the
     * player says no, the file stays installed and the button offers Apply.
     */
    private void applyFile(final PacksCore core, final String file, final SeeThrough.Report precomputed, final long precomputedMs) {
        set(Stage.APPLYING);
        progress = 1f;
        final long stStart = System.nanoTime();
        SeeThroughGuard.beforeApply(core, file, title(), precomputed, precomputedMs, new SeeThroughGuard.Then() {
            @Override
            public void decided(boolean apply) {
                seeThroughMs = precomputed != null ? precomputedMs : elapsedMs(stStart);
                if (apply) {
                    applyStartNanos = System.nanoTime();
                    reloadsBeforeApply = LegacyApplier.get().reloads();
                    applyChecked(core, file);
                } else {
                    logSummary("declined-seethrough");
                    set(Stage.IDLE);
                }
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
        boolean ok = LegacyApplier.get().apply(file, title, older, deleteOld, clickNanos, new LegacyApplier.Done() {
            @Override
            public void onDone(boolean changed, long reloadMs) {
                if (!LegacyApplier.get().isSelected(file)) {
                    if (LegacyApplier.get().lastReloadRolledBack()) {
                        Log.warn("the game could not load the textures of " + file);
                        fail(TEXTURES_FAILED, null);
                        return;
                    }
                    Log.warn("the game did not accept " + file + " as a resource pack");
                    fail(NOT_A_PACK, null);
                    return;
                }
                set(Stage.DONE);
                Snackbar.show(card.slug, Ui.tr("packs.snackbar.applied", title), true);
            }
        });
        if (!ok) {
            Log.warn("the game did not accept " + file + " as a resource pack");
            fail(NOT_A_PACK, null);
        }
    }

    /** The card goes into the Library with the install (Downloads row, overlay tag), before the apply reads it. */
    private static void keepCard(final PacksCore core, final ModCard card) {
        core.executors().io(new Runnable() {
            @Override
            public void run() {
                try {
                    core.library().remember(card);
                    core.downloads().refresh(core);
                } catch (java.io.IOException e) {
                    Log.debug("could not keep the card: " + e);
                }
            }
        });
    }

    private void fail(String code, ApiException api) {
        logSummary("failed:" + code);
        errorCode = code;
        apiError = api;
        set(Stage.ERROR);
    }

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
            if (LegacyApplier.get().reloads() > reloadsBeforeApply) {
                reloadMs = Math.max(0L, LegacyApplier.get().lastReloadMs());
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
        return Math.max(0L, (System.nanoTime() - startNanos) / 1000000L);
    }

    public void reset() {
        if (running()) return;
        errorCode = null;
        apiError = null;
        set(Stage.IDLE);
    }

    public void cancel() {
        if (job != null) job.cancel();
    }

    /** Smoke walk: shows an error as if the server had answered it (no network). */
    public void failForSmoke(String code, ApiException api) {
        if (running()) return;
        fail(code, api);
    }
}
