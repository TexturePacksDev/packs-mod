package gg.texturepacks.mod.core.auth;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.AuthDtos;
import gg.texturepacks.mod.core.platform.GameInfo;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.platform.MinecraftSession;
import gg.texturepacks.mod.core.tasks.CancelToken;
import gg.texturepacks.mod.core.tasks.Clock;
import gg.texturepacks.mod.core.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/**
 * Sign-in state machine (API.md "Sign-in"):
 * <pre>
 * SIGNED_OUT --signIn--> WORKING --challenge, Mojang join, verify--> SIGNED_IN
 *                                                               \--> LINK_REQUIRED --long poll--> SIGNED_IN
 *                                                                                              \--> ERROR (expired, denied)
 *            offline/cracked account ------------------------------> OFFLINE_ACCOUNT (browse only)
 * SIGNED_IN --401 or token expiry--> SIGNED_OUT (next signIn re-runs the handshake, no browser)
 * </pre>
 * The Minecraft access token stays inside {@link MinecraftSession#joinServer}. The Packs token is
 * kept per Minecraft account in the {@link TokenStore}; there is no refresh token, the handshake
 * is re-run when the token is within an hour of expiry.
 */
public final class AuthService implements ApiClient.TokenProvider {
    public static final long REFRESH_WINDOW_MS = 60 * 60_000L;
    public static final String ERR_JOIN = "mojang-join-failed";
    /** Mojang refused the join because multiplayer is off for this Microsoft account (Xbox privacy settings, child accounts). */
    public static final String ERR_MULTIPLAYER_OFF = "mojang-multiplayer-off";
    /** Mojang refused the join because the account is banned from online play. */
    public static final String ERR_BANNED = "mojang-banned";
    /** Mojang's session server did not answer the join (same code as the API's 503). */
    public static final String ERR_MOJANG_UNAVAILABLE = "mojang-unavailable";
    public static final String ERR_LINK_EXPIRED = "link-expired";
    public static final String ERR_LINK_DENIED = "link-denied";
    public static final String ERR_NO_ACCOUNT = "no-account";
    /** The API's code for a disabled Packs account (API.md, sign-in errors). */
    public static final String ACCOUNT_UNAVAILABLE = "account-unavailable";
    /** Domain separation prefix of the Mojang join id (API.md "Sign-in", step 2). */
    public static final String SERVER_ID_PREFIX = "texturepacks.gg/mod:";
    /** A link poll never starts sooner than this after the previous one started. */
    static final long MIN_POLL_INTERVAL_MS = 2_000L;
    private static final java.util.regex.Pattern CHALLENGE_ID = java.util.regex.Pattern.compile("[A-Za-z0-9._~-]{8,256}");

    public enum Phase { SIGNED_OUT, OFFLINE_ACCOUNT, WORKING, LINK_REQUIRED, SIGNED_IN, ERROR }

    /** Immutable snapshot, safe to read from the render thread. */
    public static final class State {
        public final Phase phase;
        public final AuthDtos.Me me;
        public final AuthDtos.Link link;
        public final String errorCode;
        public final String errorMessage;
        public final int retryAfterSeconds;

        State(Phase phase, AuthDtos.Me me, AuthDtos.Link link, String errorCode, String errorMessage, int retryAfterSeconds) {
            this.phase = phase;
            this.me = me;
            this.link = link;
            this.errorCode = errorCode;
            this.errorMessage = errorMessage;
            this.retryAfterSeconds = retryAfterSeconds;
        }

        static State of(Phase phase) {
            return new State(phase, null, null, null, null, 0);
        }

        static State error(String code, String message, int retryAfter) {
            return new State(Phase.ERROR, null, null, code, message, retryAfter);
        }

        public boolean isTerminal() {
            return phase != Phase.WORKING && phase != Phase.LINK_REQUIRED;
        }

        @Override
        public String toString() {
            return phase + (errorCode != null ? "(" + errorCode + ")" : "");
        }
    }

    /** Called on the main thread. */
    public interface Listener {
        void onAuthState(State state);
    }

    private final ApiClient api;
    private final MinecraftSession session;
    private final GameInfo game;
    private final String installId;
    private final TokenStore store;
    private final Executor background;
    private final MainThread main;
    private final Clock clock;
    private final List<Listener> listeners = new CopyOnWriteArrayList<Listener>();
    private final Object lock = new Object();

    private volatile State state = State.of(Phase.SIGNED_OUT);
    private volatile TokenStore.Saved current;
    private volatile String currentUuid;
    private long authGeneration;
    private CompletableFuture<State> inFlight;
    private final List<CompletableFuture<State>> waiters = new ArrayList<CompletableFuture<State>>();
    private CancelToken linkPoll;
    /**
     * The silent world-join renewal while it runs. Sign-in, restore and the token refresh wait for
     * it instead of starting a second challenge and Mojang join next to it.
     */
    private CompletableFuture<State> renewal;
    private volatile long minPollIntervalMs = MIN_POLL_INTERVAL_MS;
    private volatile long unknownStateBackoffMs = MIN_POLL_INTERVAL_MS;

    public AuthService(ApiClient api, MinecraftSession session, GameInfo game, String installId, TokenStore store,
                       Executor background, MainThread main, Clock clock) {
        this.api = api;
        this.session = session;
        this.game = game;
        this.installId = installId;
        this.store = store;
        this.background = background;
        this.main = main;
        this.clock = clock;
    }

    public State state() {
        return state;
    }

    /** True while a usable token is held (a gated call can go out without a handshake). */
    public boolean hasToken() {
        TokenStore.Saved saved = current;
        return saved != null && saved.expiresAt > clock.now();
    }

    /** Tests: shorter link poll pacing (the defaults are 2 s). */
    void setPollPacing(long minIntervalMs, long unknownBackoffMs) {
        this.minPollIntervalMs = minIntervalMs;
        this.unknownStateBackoffMs = unknownBackoffMs;
    }

    public void addListener(Listener listener) {
        listeners.add(listener);
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /**
     * Signs in with a stored token or the Mojang handshake. Completes with SIGNED_IN,
     * LINK_REQUIRED (the long poll keeps running), OFFLINE_ACCOUNT or ERROR. Concurrent calls
     * share one attempt.
     */
    public CompletableFuture<State> signIn() {
        synchronized (lock) {
            if (inFlight != null && !inFlight.isDone()) return inFlight;
            if (state.phase == Phase.LINK_REQUIRED) return CompletableFuture.completedFuture(state);
            final long gen = authGeneration;
            final CompletableFuture<State> future = new CompletableFuture<State>();
            inFlight = future;
            final Runnable work = new Runnable() {
                @Override
                public void run() {
                    State result;
                    try {
                        result = handshake(false, false, gen);
                    } catch (RuntimeException e) {
                        Log.warn("sign-in crashed", e);
                        synchronized (lock) {
                            if (gen != authGeneration) {
                                future.complete(state);
                                return;
                            }
                        }
                        result = setState(State.error(ApiException.HTTP, "Sign-in failed", 0));
                    }
                    future.complete(result);
                }
            };
            CompletableFuture<State> before = renewalLocked();
            if (before == null) {
                background.execute(work);
            } else {
                // A silent renewal is running: wait for it (its fresh token is then taken from the
                // store without a second Mojang join), then sign in as the player asked.
                before.whenComplete((done, error) -> background.execute(work));
            }
            return future;
        }
    }

    /** The silent renewal while it runs, else null. Hold {@code lock}. */
    private CompletableFuture<State> renewalLocked() {
        return renewal != null && !renewal.isDone() ? renewal : null;
    }

    /**
     * Signs in from the stored token only: no Mojang join and no browser. Used when a screen just
     * wants to show the account; stays SIGNED_OUT when there is no usable token, and marks
     * offline accounts at once.
     */
    public CompletableFuture<State> restore() {
        final long gen;
        synchronized (lock) {
            if (inFlight != null && !inFlight.isDone()) return inFlight;
            CompletableFuture<State> running = renewalLocked();
            if (running != null) return running;
            if (state.phase != Phase.SIGNED_OUT) return CompletableFuture.completedFuture(state);
            gen = authGeneration;
        }
        final CompletableFuture<State> future = new CompletableFuture<State>();
        background.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    UUID profile = session.profileId();
                    if (profile == null) {
                        future.complete(state);
                        return;
                    }
                    String uuid = profile.toString();
                    currentUuid = uuid;
                    if (!session.isOnlineAccount()) {
                        future.complete(setState(State.of(Phase.OFFLINE_ACCOUNT)));
                        return;
                    }
                    TokenStore.Saved saved = store.get(uuid);
                    if (saved != null && saved.token != null && saved.expiresAt - clock.now() > REFRESH_WINDOW_MS) {
                        final State signedIn;
                        final List<CompletableFuture<State>> done = new ArrayList<CompletableFuture<State>>();
                        synchronized (lock) {
                            if (gen != authGeneration || state.phase != Phase.SIGNED_OUT) {
                                future.complete(state);
                                return;
                            }
                            current = saved;
                            // The last /me paints at once; refreshMe swaps in the fresh one.
                            signedIn = new State(Phase.SIGNED_IN, state.me != null ? state.me : saved.me, null, null, null, 0);
                            state = signedIn;
                            done.addAll(waiters);
                            waiters.clear();
                        }
                        finishStateChange(signedIn, done);
                        refreshMe();
                        future.complete(signedIn);
                        return;
                    }
                    future.complete(state);
                } catch (RuntimeException e) {
                    Log.warn("restoring the sign-in failed", e);
                    future.complete(state);
                }
            }
        });
        return future;
    }

    /**
     * World join: like {@link #restore()}, and when this Minecraft account has a saved Packs
     * sign-in whose token is near or past its expiry, the handshake runs silently in the
     * background (Mojang join and verify, never the browser), so other players keep seeing our
     * icon days after the last time Packs was opened. An account that was never signed in here is
     * left alone. A link that is no longer valid, or any error, ends SIGNED_OUT quietly; the
     * link screen only ever opens from a Get or Like.
     */
    public CompletableFuture<State> restoreOrRenew() {
        final CompletableFuture<State> future;
        final long gen;
        synchronized (lock) {
            if (inFlight != null && !inFlight.isDone()) return inFlight;
            CompletableFuture<State> running = renewalLocked();
            if (running != null) return running;
            if (state.phase == Phase.LINK_REQUIRED || state.phase == Phase.OFFLINE_ACCOUNT
                    || (state.phase == Phase.SIGNED_IN && current != null && current.expiresAt - clock.now() > REFRESH_WINDOW_MS)) {
                return CompletableFuture.completedFuture(state);
            }
            gen = authGeneration;
            future = new CompletableFuture<State>();
            renewal = future;
        }
        background.execute(new Runnable() {
            @Override
            public void run() {
                State result = state;
                try {
                    result = renew(gen);
                } catch (RuntimeException e) {
                    Log.warn("renewing the sign-in failed", e);
                } finally {
                    future.complete(result);
                }
            }
        });
        return future;
    }

    private State renew(long gen) {
        UUID profile = session.profileId();
        if (profile == null) return state;
        String uuid = profile.toString();
        currentUuid = uuid;
        if (!session.isOnlineAccount()) return setState(State.of(Phase.OFFLINE_ACCOUNT));
        TokenStore.Saved saved = store.get(uuid);
        if (saved == null || saved.token == null) return state; // never signed in here: no Mojang call
        long left = saved.expiresAt - clock.now();
        if (left > 0) {
            State signedIn = null;
            List<CompletableFuture<State>> done = new ArrayList<CompletableFuture<State>>();
            synchronized (lock) {
                if (gen != authGeneration) return state;
                if (state.phase != Phase.SIGNED_IN) {
                    current = saved;
                    signedIn = new State(Phase.SIGNED_IN, state.me != null ? state.me : saved.me, null, null, null, 0);
                    state = signedIn;
                    done.addAll(waiters);
                    waiters.clear();
                }
            }
            if (signedIn != null) finishStateChange(signedIn, done);
        }
        if (left > REFRESH_WINDOW_MS) {
            refreshMe();
            return state;
        }
        // Near or past expiry: a fresh token without the browser (the old one keeps working meanwhile).
        return handshake(left > 0, true, gen);
    }

    /** Completes when the state reaches SIGNED_IN, ERROR, OFFLINE_ACCOUNT or SIGNED_OUT. */
    public CompletableFuture<State> awaitTerminal() {
        synchronized (lock) {
            if (state.isTerminal()) return CompletableFuture.completedFuture(state);
            CompletableFuture<State> f = new CompletableFuture<State>();
            waiters.add(f);
            return f;
        }
    }

    /** Stops waiting for the browser link. */
    public void cancelLink() {
        synchronized (lock) {
            if (linkPoll != null) linkPoll.cancel();
            linkPoll = null;
        }
        if (state.phase == Phase.LINK_REQUIRED) setState(State.of(Phase.SIGNED_OUT));
    }

    /** Revokes the session on the server and forgets the token. */
    public CompletableFuture<Void> signOut() {
        final TokenStore.Saved saved;
        final String uuid;
        synchronized (lock) {
            authGeneration++;
            saved = current;
            uuid = currentUuid;
            current = null;
            if (linkPoll != null) linkPoll.cancel();
            linkPoll = null;
        }
        setState(State.of(Phase.SIGNED_OUT));
        final CompletableFuture<Void> done = new CompletableFuture<Void>();
        // auth.json is written on the background executor, never on the caller's (render) thread.
        background.execute(new Runnable() {
            @Override
            public void run() {
                if (uuid != null) store.clear(uuid);
                try {
                    if (saved != null) api.authLogout(saved.token);
                } catch (ApiException e) {
                    Log.debug("logout failed: " + e.code);
                }
                done.complete(null);
            }
        });
        return done;
    }

    /** Fetches /me in the background and publishes it with the SIGNED_IN state. */
    public void refreshMe() {
        final long gen;
        synchronized (lock) {
            if (state.phase != Phase.SIGNED_IN) return;
            gen = authGeneration;
        }
        background.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    AuthDtos.Me me = api.me();
                    final String uuid;
                    final State next = new State(Phase.SIGNED_IN, me, null, null, null, 0);
                    final List<CompletableFuture<State>> done = new ArrayList<CompletableFuture<State>>();
                    synchronized (lock) {
                        if (gen != authGeneration || state.phase != Phase.SIGNED_IN || current == null) return;
                        uuid = currentUuid;
                        state = next;
                        done.addAll(waiters);
                        waiters.clear();
                    }
                    finishStateChange(next, done);
                    boolean stillCurrent;
                    synchronized (lock) {
                        stillCurrent = gen == authGeneration;
                    }
                    if (stillCurrent && uuid != null) store.putMe(uuid, me);
                } catch (ApiException e) {
                    Log.debug("me failed: " + e.code);
                }
            }
        });
    }

    // ------------------------------------------------------------------ TokenProvider

    @Override
    public String token() {
        TokenStore.Saved saved = current;
        if (saved == null) return null;
        long left = saved.expiresAt - clock.now();
        if (left <= 0) {
            current = null;
            return null;
        }
        if (left < REFRESH_WINDOW_MS) {
            // Re-handshake in the background; the current token still works meanwhile.
            synchronized (lock) {
                if ((inFlight == null || inFlight.isDone()) && renewalLocked() == null) {
                    final long gen = authGeneration;
                    final CompletableFuture<State> future = new CompletableFuture<State>();
                    inFlight = future;
                    background.execute(new Runnable() {
                        @Override
                        public void run() {
                            future.complete(handshake(true, false, gen));
                        }
                    });
                }
            }
        }
        return saved.token;
    }

    @Override
    public void onUnauthorized(String token) {
        final String uuid;
        synchronized (lock) {
            TokenStore.Saved saved = current;
            if (saved == null || !saved.token.equals(token)) return;
            authGeneration++;
            current = null;
            uuid = currentUuid;
        }
        if (uuid != null) {
            background.execute(new Runnable() {
                @Override
                public void run() {
                    store.clear(uuid);
                }
            });
        }
        setState(State.of(Phase.SIGNED_OUT));
    }

    // ------------------------------------------------------------------ handshake

    /**
     * @param forceNew a fresh token although a usable one is held (errors then keep the old one)
     * @param silent   in the background without the player asking: a needed link is not started
     *                 and failures end SIGNED_OUT instead of showing an error
     */
    private State handshake(boolean forceNew, boolean silent, long gen) {
        UUID profile = session.profileId();
        if (profile == null) return setState(State.error(ERR_NO_ACCOUNT, "No Minecraft account", 0));
        String uuid = profile.toString();
        currentUuid = uuid;
        if (!session.isOnlineAccount()) {
            current = null;
            return setState(State.of(Phase.OFFLINE_ACCOUNT));
        }
        if (!forceNew) {
            TokenStore.Saved saved = store.get(uuid);
            if (saved != null && saved.token != null && saved.expiresAt - clock.now() > REFRESH_WINDOW_MS) {
                final State signedIn;
                final List<CompletableFuture<State>> done = new ArrayList<CompletableFuture<State>>();
                synchronized (lock) {
                    if (gen != authGeneration) return state;
                    current = saved;
                    signedIn = new State(Phase.SIGNED_IN, state.me != null ? state.me : saved.me, null, null, null, 0);
                    state = signedIn;
                    done.addAll(waiters);
                    waiters.clear();
                }
                finishStateChange(signedIn, done);
                refreshMe();
                return signedIn;
            }
        }
        if (!forceNew && !silent) {
            synchronized (lock) {
                if (gen != authGeneration) return state;
            }
            setState(State.of(Phase.WORKING));
        }
        try {
            AuthDtos.ChallengeRequest request = new AuthDtos.ChallengeRequest();
            request.uuid = uuid;
            request.name = session.name();
            request.installId = installId;
            request.client = new AuthDtos.Client();
            request.client.mc = game.mcVersion();
            request.client.loader = game.loader();
            request.client.loaderVersion = game.loaderVersion();
            request.client.mod = game.modVersion();
            request.client.os = game.os();
            AuthDtos.Challenge challenge = api.authChallenge(request);
            if (challenge.challengeId == null || !CHALLENGE_ID.matcher(challenge.challengeId).matches()) {
                if (forceNew && current != null) return state;
                return silent ? quietlySignedOut() : setState(State.error(ApiException.BAD_RESPONSE, "Unexpected sign-in answer", 0));
            }
            // The join id is derived here from the challenge, never taken from the server's answer:
            // a server (or a packs.api override) cannot make us join someone else's server login.
            String serverId = serverIdFor(challenge.challengeId);
            if (challenge.serverId != null && !challenge.serverId.equals(serverId)) {
                Log.warn("sign-in: the server's join id does not match the contract (API.md), using our own");
            }
            try {
                session.joinServer(serverId);
            } catch (Exception e) {
                String code = joinRefusal(e);
                Log.info("Mojang join refused: " + Log.safe(e.getClass().getSimpleName()) + " (" + code + ")");
                synchronized (lock) {
                    if (gen != authGeneration) return state;
                }
                if (forceNew && current != null) return state; // keep the still valid token
                return silent ? quietlySignedOut() : setState(State.error(code, "Minecraft could not confirm your account", 0));
            }
            AuthDtos.Result result = api.authVerify(challenge.challengeId);
            if (silent && !result.isSignedIn()) {
                synchronized (lock) {
                    if (gen != authGeneration) return state;
                }
                // The account is no longer linked (the player unlinked it on the website): forget the
                // saved sign-in, so later world joins stop identifying this install. The browser step
                // waits until the player asks for it.
                forget(uuid);
                return quietlySignedOut();
            }
            return apply(uuid, result, gen);
        } catch (ApiException e) {
            synchronized (lock) {
                if (gen != authGeneration) return state;
            }
            if (silent && ACCOUNT_UNAVAILABLE.equals(e.code) && !e.isCloudflare()) {
                // The Packs account is disabled (account-unavailable): the saved sign-in is of no use.
                // Matched by the API's code, never by the status: a Cloudflare challenge or block page
                // is a 403 too and says nothing about the account.
                forget(uuid);
                return quietlySignedOut();
            }
            if (forceNew && current != null) return state; // keep the still valid token
            return silent ? quietlySignedOut() : setState(State.error(e.code, e.getMessage(), e.retryAfterSeconds));
        }
    }

    /**
     * What a refused Mojang join means, from the session library's exception (authlib's
     * {@code InsufficientPrivilegesException}, {@code UserBannedException},
     * {@code AuthenticationUnavailableException}). Matched by class name along the class and cause
     * chains: the core never links against authlib, and versions without these classes fall back
     * to {@link #ERR_JOIN}.
     */
    public static String joinRefusal(Throwable error) {
        int depth = 0;
        for (Throwable t = error; t != null && depth < 8; t = t.getCause(), depth++) {
            for (Class<?> c = t.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                String name = c.getSimpleName();
                if ("InsufficientPrivilegesException".equals(name)) return ERR_MULTIPLAYER_OFF;
                if ("UserBannedException".equals(name)) return ERR_BANNED;
                if ("AuthenticationUnavailableException".equals(name)) return ERR_MOJANG_UNAVAILABLE;
            }
            if (t.getCause() == t) break;
        }
        return ERR_JOIN;
    }

    /** Drops this account's saved sign-in (auth.json is written on the background executor). */
    private void forget(final String uuid) {
        current = null;
        background.execute(new Runnable() {
            @Override
            public void run() {
                store.clear(uuid);
            }
        });
    }

    /**
     * A background renewal that did not work: signed out, without an error on any screen. A state
     * only the player starts (WORKING, LINK_REQUIRED) is never overwritten.
     */
    private State quietlySignedOut() {
        synchronized (lock) {
            if (state.phase == Phase.WORKING || state.phase == Phase.LINK_REQUIRED) return state;
        }
        current = null;
        return state.phase == Phase.SIGNED_OUT ? state : setState(State.of(Phase.SIGNED_OUT));
    }

    private State apply(String uuid, AuthDtos.Result result, long gen) {
        if (result.isSignedIn()) {
            TokenStore.Saved saved = new TokenStore.Saved(result.token, Iso.parseMillis(result.expiresAt, clock.now() + 23 * 3600_000L));
            saved.me = result.me;
            final State next = new State(Phase.SIGNED_IN, result.me, null, null, null, 0);
            final List<CompletableFuture<State>> done = new ArrayList<CompletableFuture<State>>();
            synchronized (lock) {
                if (gen != authGeneration) return state;
                current = saved;
                state = next;
                done.addAll(waiters);
                waiters.clear();
            }
            finishStateChange(next, done);
            boolean stillCurrent;
            synchronized (lock) {
                stillCurrent = gen == authGeneration;
            }
            if (stillCurrent) store.put(uuid, saved);
            return next;
        }
        if (AuthDtos.LINK_REQUIRED.equals(result.state) && result.link != null && result.link.pollToken != null) {
            final State linkState = new State(Phase.LINK_REQUIRED, null, result.link, null, null, 0);
            synchronized (lock) {
                if (gen != authGeneration) return state;
                state = linkState;
            }
            finishStateChange(linkState, Collections.<CompletableFuture<State>>emptyList());
            startLinkPoll(uuid, result.link, gen);
            return linkState;
        }
        synchronized (lock) {
            if (gen != authGeneration) return state;
        }
        return setState(State.error(ApiException.BAD_RESPONSE, "Unexpected sign-in answer", 0));
    }

    private void startLinkPoll(final String uuid, final AuthDtos.Link link, final long gen) {
        final CancelToken token = new CancelToken();
        synchronized (lock) {
            if (gen != authGeneration) return;
            if (linkPoll != null) linkPoll.cancel();
            linkPoll = token;
        }
        background.execute(new Runnable() {
            @Override
            public void run() {
                pollLink(uuid, link, token, gen);
            }
        });
    }

    /** The Mojang join id for a challenge: Minecraft digest of {@code "texturepacks.gg/mod:" + challengeId}. */
    public static String serverIdFor(String challengeId) {
        return gg.texturepacks.mod.core.util.Hashing.minecraftDigest(SERVER_ID_PREFIX + challengeId);
    }

    private void pollLink(String uuid, AuthDtos.Link link, CancelToken token, long gen) {
        long expires = Iso.parseMillis(link.expiresAt, clock.now() + 10 * 60_000L);
        long backoff = 2000;
        long unknownBackoff = unknownStateBackoffMs;
        long lastStart = Long.MIN_VALUE / 2;
        while (!token.isCancelled()) {
            if (clock.now() > expires + 30_000L) {
                setState(State.error(ERR_LINK_EXPIRED, "The link code expired", 0));
                return;
            }
            // Pace the long poll: a proxy or server that answers at once must not turn it into a loop.
            long since = System.nanoTime() / 1_000_000L - lastStart;
            if (since < minPollIntervalMs && !token.sleep(minPollIntervalMs - since)) return;
            lastStart = System.nanoTime() / 1_000_000L;
            AuthDtos.Result result;
            try {
                result = api.authLinkPoll(link.pollToken, 25);
                backoff = 2000;
            } catch (ApiException e) {
                if (e.status == 404 || e.status == 410) {
                    setState(State.error(ERR_LINK_EXPIRED, "The link code expired", 0));
                    return;
                }
                long wait = e.retryAfterSeconds > 0 ? e.retryAfterSeconds * 1000L : backoff;
                backoff = Math.min(10_000, backoff * 2);
                if (!token.sleep(wait)) return;
                continue;
            }
            if (token.isCancelled()) return;
            if (result.isSignedIn()) {
                apply(uuid, result, gen);
                return;
            }
            if (AuthDtos.EXPIRED.equals(result.state)) {
                setState(State.error(ERR_LINK_EXPIRED, "The link code expired", 0));
                return;
            }
            if (AuthDtos.DENIED.equals(result.state)) {
                setState(State.error(ERR_LINK_DENIED, "The link was declined", 0));
                return;
            }
            if (AuthDtos.PENDING.equals(result.state)) {
                unknownBackoff = unknownStateBackoffMs;
                continue; // the server held the request up to 25 s; the pacing above covers instant answers
            }
            // An unknown state: back off instead of asking again at once.
            if (!token.sleep(unknownBackoff)) return;
            unknownBackoff = Math.min(30_000L, unknownBackoff * 2);
        }
    }

    private State setState(final State next) {
        final List<CompletableFuture<State>> done = new ArrayList<CompletableFuture<State>>();
        synchronized (lock) {
            state = next;
            if (next.isTerminal()) {
                done.addAll(waiters);
                waiters.clear();
            }
        }
        finishStateChange(next, done);
        return next;
    }

    private void finishStateChange(final State next, List<CompletableFuture<State>> done) {
        for (CompletableFuture<State> f : done) f.complete(next);
        if (!listeners.isEmpty()) {
            main.execute(new Runnable() {
                @Override
                public void run() {
                    for (Listener l : listeners) l.onAuthState(next);
                }
            });
        }
    }
}
