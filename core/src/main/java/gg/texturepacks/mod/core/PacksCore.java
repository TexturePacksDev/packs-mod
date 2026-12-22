package gg.texturepacks.mod.core;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.PackQuery;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.api.dto.ModConfig;
import gg.texturepacks.mod.core.auth.AuthService;
import gg.texturepacks.mod.core.auth.TokenStore;
import gg.texturepacks.mod.core.cache.DiskCache;
import gg.texturepacks.mod.core.cache.DiskEtagStore;
import gg.texturepacks.mod.core.cache.JsonCache;
import gg.texturepacks.mod.core.http.Http;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.http.UrlConnectionHttp;
import gg.texturepacks.mod.core.images.ImageDecoder;
import gg.texturepacks.mod.core.images.ImageIoDecoder;
import gg.texturepacks.mod.core.images.ImageService;
import gg.texturepacks.mod.core.install.ApplyHistory;
import gg.texturepacks.mod.core.install.Installer;
import gg.texturepacks.mod.core.install.Library;
import gg.texturepacks.mod.core.install.LibraryScan;
import gg.texturepacks.mod.core.install.PackKinds;
import gg.texturepacks.mod.core.platform.GameInfo;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.platform.MinecraftSession;
import gg.texturepacks.mod.core.presence.PresenceService;
import gg.texturepacks.mod.core.state.Likes;
import gg.texturepacks.mod.core.state.JsonFile;
import gg.texturepacks.mod.core.state.Profiles;
import gg.texturepacks.mod.core.state.Recents;
import gg.texturepacks.mod.core.state.Settings;
import gg.texturepacks.mod.core.tasks.Clock;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.core.ui.DiscoverSections;
import gg.texturepacks.mod.core.ui.Downloads;
import gg.texturepacks.mod.core.update.UpdateChecker;
import gg.texturepacks.mod.core.util.Log;

import java.io.File;
import java.util.Collections;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The embeddable Packs client: everything except drawing and applying packs in the game. A
 * launcher or another client can drive the catalog, sign-in, installs and presence through this
 * class alone.
 * <p>
 * Construction reads the small state files (settings, likes, recents, library manifest) and
 * nothing else: no request. Build it on a worker thread, never on the render thread; afterwards
 * every getter a screen calls is memory only, and every write goes to the IO executor.
 */
public final class PacksCore {
    /** Home and lists are considered fresh for this long; older copies are shown and revalidated. */
    public static final long LIST_MAX_AGE_MS = 60_000L;
    public static final long CONFIG_MAX_AGE_MS = 5 * 60_000L;
    private static final int PREWARM_THUMBNAILS = 24;

    private final GameInfo game;
    private final ApiTarget target;
    private final Clock clock;
    private final MainThread main;
    private final PacksExecutors executors;
    private final JsonFile<Settings> settingsFile;
    private final Likes likes;
    private final Recents recents;
    private final Profiles profiles;
    private final DiskCache jsonDisk;
    private final DiskCache imageDisk;
    private final HttpPipeline http;
    private final ApiClient api;
    private final JsonCache json;
    private final ImageService images;
    private final Library library;
    private final Installer installer;
    private final Downloads downloads;
    private final PackKinds packKinds = new PackKinds();
    private final LibraryScan libraryScan;
    private final ApplyHistory history = new ApplyHistory();
    private final AuthService auth;
    private final PresenceService presence;
    private final UpdateChecker updates;
    private final AtomicBoolean prewarmed = new AtomicBoolean();
    /** A config request is on its way. */
    private final AtomicBoolean configLoading = new AtomicBoolean();
    /** When the config was last fetched successfully, and when it was last tried (clock ms). */
    private volatile long configFreshAt = Long.MIN_VALUE / 2;
    private volatile long configTriedAt = Long.MIN_VALUE / 2;
    /** A failed config request is tried again after this long at the earliest. */
    static final long CONFIG_RETRY_MS = 30_000L;
    private volatile ModConfig config = ModConfig.defaults();

    /** Changes settings under the lock the background write uses. */
    public interface SettingsEditor {
        void edit(Settings settings);
    }

    /**
     * @param network the HTTP transport for this Java version ({@code null} for {@link UrlConnectionHttp})
     * @param decoder image decoder ({@code null} for {@link ImageIoDecoder})
     */
    public PacksCore(GameInfo game, MinecraftSession session, MainThread main, Http network, ImageDecoder decoder) {
        this(game, session, main, network, decoder, ApiTarget.fromSystemProperties(), Clock.SYSTEM);
    }

    public PacksCore(GameInfo game, MinecraftSession session, MainThread main, Http network, ImageDecoder decoder,
                     ApiTarget target, Clock clock) {
        this.game = game;
        // Diagnostics show the game folder as <game> and the home folder as ~ (the OS account name).
        Log.setGameDir(game.gameDir());
        this.target = target;
        this.clock = clock;
        this.main = main;
        this.executors = new PacksExecutors();
        File dir = game.packsDir();

        final Executor io = new Executor() {
            @Override
            public void execute(Runnable command) {
                executors.io(command);
            }
        };
        this.settingsFile = new JsonFile<Settings>(new File(dir, "settings.json"), Settings.class, io);
        Settings settings;
        boolean repaired;
        synchronized (settingsFile) {
            settings = settingsFile.load();
            repaired = settings.normalize();
        }
        // A new file, or one whose install id or limits had to be repaired, is saved at once so the
        // repaired install id stays the same on the next launch.
        if (repaired || !new File(dir, "settings.json").isFile()) settingsFile.save();
        this.recents = new Recents(new JsonFile<Recents.Data>(new File(dir, "recents.json"), Recents.Data.class, io));
        this.profiles = new Profiles(new JsonFile<Profiles.Data>(new File(dir, "profiles.json"), Profiles.Data.class, io));
        recents.preload();
        profiles.preload();

        long cacheBytes = settings.cacheSizeMb * 1024L * 1024L;
        String cacheFolder = target.isFixtures() ? "cache-fixtures" : "cache";
        this.jsonDisk = new DiskCache(new File(dir, cacheFolder + "/json"), Math.max(8L << 20, cacheBytes / 16));
        this.imageDisk = new DiskCache(new File(dir, cacheFolder + "/img"), cacheBytes);
        DiskEtagStore etags = new DiskEtagStore(jsonDisk, clock);

        Http transport = target.transport(network != null ? network : new UrlConnectionHttp());
        this.http = new HttpPipeline(transport, userAgent(game), Collections.singleton(target.identityHost), etags, clock);
        this.api = new ApiClient(target.base, http, etags, settings.installId);
        this.likes = new Likes(new JsonFile<Likes.Data>(new File(dir, "likes.json"), Likes.Data.class, io), api, executors, main,
                new File(dir, "favorites.json"));
        likes.preload();
        this.json = new JsonCache(api, executors, main, clock);
        this.images = new ImageService(http, imageDisk, decoder != null ? decoder : new ImageIoDecoder(), executors, main, clock, 48L << 20);
        this.library = new Library(new File(dir, "library.json"));
        library.load();
        this.installer = new Installer(api, http, library, game.resourcePacksDir(), executors, main, clock);
        this.downloads = new Downloads(library, recents, game.resourcePacksDir());
        downloads.read(Long.MIN_VALUE / 2); // the first Discover paints the Downloads row at once
        this.libraryScan = new LibraryScan(game.resourcePacksDir(), library, api, new File(dir, "hashes.json"));
        this.updates = new UpdateChecker(game, http, executors, !target.isFixtures());

        // Sign-in has its own threads: a link long poll (up to 10 minutes) or a slow handshake never
        // holds up an install, the Library or /me.
        Executor background = new Executor() {
            @Override
            public void execute(final Runnable command) {
                executors.auth(command);
            }
        };
        this.auth = new AuthService(api, session, game, settings.installId, target.isFixtures() ? new TokenStore(new File(dir, "auth-fixtures.json")) : TokenStore.forInstance(new File(dir, "auth.json")),
                background, main, clock);
        api.setTokenProvider(auth);
        Executor apiExecutor = new Executor() {
            @Override
            public void execute(final Runnable command) {
                executors.api(new Callable<Void>() {
                    @Override
                    public Void call() {
                        command.run();
                        return null;
                    }
                });
            }
        };
        this.presence = new PresenceService(api, executors, apiExecutor, main, clock, new PresenceService.Preferences() {
            @Override
            public boolean showIconsOnOthers() {
                return settings().showIconsOnOthers;
            }

            @Override
            public boolean sharePack() {
                return settings().sharePack;
            }

            @Override
            public boolean signedIn() {
                return auth.state().phase == AuthService.Phase.SIGNED_IN && auth.hasToken();
            }

            @Override
            public boolean showMyIcon() {
                return true;
            }
        });
        // A sign-in that arrives while in a world (the silent world-join renewal, or a Get) announces
        // us at once when a heartbeat had to skip for want of it.
        auth.addListener(new AuthService.Listener() {
            @Override
            public void onAuthState(AuthService.State state) {
                if (state.phase == AuthService.Phase.SIGNED_IN && auth.hasToken()) presence.onSignedIn();
                // A renewal or sign-in in progress (WORKING) keeps the list on screen.
                if (state.phase != AuthService.Phase.WORKING) likes.setAccount(likesAccount(state));
            }
        });
        likes.setAccount(likesAccount(auth.state()));
        // The last server config from disk (no request): kill switches and limits a previous session
        // learned apply from the start, not the built-in defaults.
        ApiClient.Stored<ModConfig> stored = api.stored(ApiClient.configPath(), ModConfig.class);
        if (stored != null && stored.value != null) {
            this.config = stored.value.normalized();
            presence.setConfig(config);
        }
    }

    /** The Minecraft uuid whose likes are shown: the signed-in account, null otherwise. */
    private static String likesAccount(AuthService.State state) {
        if (state.phase != AuthService.Phase.SIGNED_IN || state.me == null || state.me.minecraft == null
                || state.me.minecraft.uuid == null) {
            return null;
        }
        return state.me.minecraft.uuid.toLowerCase(java.util.Locale.ROOT);
    }

    /** {@code PacksMod/<mod> (Minecraft <mc>; <loader>; +https://texturepacks.gg)}. */
    public static String userAgent(GameInfo game) {
        return "PacksMod/" + game.modVersion() + " (Minecraft " + game.mcVersion() + "; " + game.loader() + "; +https://texturepacks.gg)";
    }

    // ------------------------------------------------------------------ accessors

    public GameInfo game() {
        return game;
    }

    public ApiTarget target() {
        return target;
    }

    public PacksExecutors executors() {
        return executors;
    }

    public MainThread mainThread() {
        return main;
    }

    public Clock clock() {
        return clock;
    }

    public HttpPipeline http() {
        return http;
    }

    public ApiClient api() {
        return api;
    }

    public JsonCache json() {
        return json;
    }

    public ImageService images() {
        return images;
    }

    public Library library() {
        return library;
    }

    public Installer installer() {
        return installer;
    }

    /** The Downloads row: the packs the mod downloaded into this install. */
    public Downloads downloads() {
        return downloads;
    }

    /** What the selected packs are (full or overlay), asked before an apply. */
    public PackKinds packKinds() {
        return packKinds;
    }

    public AuthService auth() {
        return auth;
    }

    /** Undo for pack stack changes made through Packs (game session, main thread). */
    public ApplyHistory history() {
        return history;
    }

    /** Called on the main thread: first the plain listing ({@code done} false), then the full result. */
    public interface ScanListener {
        /**
         * @param items the files, or null when the scan failed (keep what is shown)
         * @param done  false for the quick listing, true for the final result (always delivered)
         */
        void onScan(java.util.List<LibraryScan.Item> items, boolean done);
    }

    /**
     * Lists resourcepacks/ for the Library tab on the low priority scan thread: the plain listing
     * goes to the main thread at once, then new zips are hashed and the server is asked what they
     * are, and the final list follows. The listener always hears {@code done}, even on a failure.
     */
    public void scanLibrary(final boolean online, final ScanListener listener) {
        executors.scan(new Runnable() {
            @Override
            public void run() {
                java.util.List<LibraryScan.Item> items = null;
                try {
                    items = libraryScan.scan(online, clock.now(), new LibraryScan.Progress() {
                        @Override
                        public void onListed(final java.util.List<LibraryScan.Item> listed) {
                            main.execute(new Runnable() {
                                @Override
                                public void run() {
                                    listener.onScan(listed, false);
                                }
                            });
                        }
                    });
                } catch (RuntimeException e) {
                    Log.warn("library scan failed", e);
                } finally {
                    final java.util.List<LibraryScan.Item> result = items;
                    main.execute(new Runnable() {
                        @Override
                        public void run() {
                            listener.onScan(result, true);
                        }
                    });
                }
            }
        });
    }

    public PresenceService presence() {
        return presence;
    }

    /** Modrinth update checker for the running Minecraft version and loader. */
    public UpdateChecker updates() {
        return updates;
    }

    public Settings settings() {
        return settingsFile.get();
    }

    /**
     * Changes settings and saves them in the background. Safe on the render thread: the edit is a
     * few field writes under the file's lock; the cache cap and the file write run on the IO thread.
     */
    public void editSettings(SettingsEditor editor) {
        synchronized (settingsFile) {
            editor.edit(settingsFile.get());
            settingsFile.get().normalize();
        }
        saveSettings();
    }

    /** Writes settings in the background and applies the cache cap there (the trim scans the cache). */
    public void saveSettings() {
        final long cap = settings().cacheSizeMb * 1024L * 1024L;
        executors.io(new Runnable() {
            @Override
            public void run() {
                imageDisk.setMaxBytes(cap);
            }
        });
        settingsFile.save();
    }

    /** Gets a number on the main thread. */
    public interface LongListener {
        void onValue(long value);
    }

    /** Bytes the disk caches (images and lists) use, measured on the IO thread. */
    public void cacheSize(final LongListener listener) {
        executors.io(new Runnable() {
            @Override
            public void run() {
                final long bytes = imageDisk.sizeBytes() + jsonDisk.sizeBytes();
                main.execute(new Runnable() {
                    @Override
                    public void run() {
                        listener.onValue(bytes);
                    }
                });
            }
        });
    }

    /**
     * Empties the image and list caches on disk (Settings, Clear cache). Installed packs, the
     * library, sign-in and settings stay. Lists already in memory keep showing until refreshed.
     */
    public void clearCache(final LongListener done) {
        executors.io(new Runnable() {
            @Override
            public void run() {
                imageDisk.clear();
                jsonDisk.clear();
                final long bytes = imageDisk.sizeBytes() + jsonDisk.sizeBytes();
                main.execute(new Runnable() {
                    @Override
                    public void run() {
                        images.clearMemory();
                        if (done != null) done.onValue(bytes);
                    }
                });
            }
        });
    }

    /**
     * The signed-in account's liked packs (the heart, Library "Liked", the quick switcher). The
     * account follows the sign-in state, so a caller that just signed in sees its list.
     */
    public Likes likes() {
        AuthService.State state = auth.state();
        if (state.phase == AuthService.Phase.SIGNED_IN && !likes.signedIn()) likes.setAccount(likesAccount(state));
        return likes;
    }

    public Recents recents() {
        return recents;
    }

    /** Per-server pack stacks (local only). */
    public Profiles profiles() {
        return profiles;
    }

    /** The last known server config (defaults until the first answer). */
    public ModConfig config() {
        return config;
    }

    // ------------------------------------------------------------------ lifecycle

    /**
     * The one start-up task, run after the title screen has been idle: config, the home lists,
     * filters, top category rows and the first thumbnails into the caches, all in the background.
     * Runs once.
     */
    public void prewarm() {
        if (!prewarmed.compareAndSet(false, true)) return;
        updates.checkAsync();
        executors.api(new Callable<Void>() {
            @Override
            public Void call() {
                if (configLoading.compareAndSet(false, true)) {
                    try {
                        refreshConfigNow();
                    } finally {
                        configLoading.set(false);
                    }
                }
                try {
                    Catalog.Home home = json.loadNow(ApiClient.homePath(game.packFormat()), Catalog.Home.class, LIST_MAX_AGE_MS);
                    // The first thumbnails and icons of each row: fetched and decoded into memory, so
                    // the first open of the Packs screen only has to upload them.
                    int count = 0;
                    int sectionCount = Math.max(1, home.sections.size());
                    int perSection = Math.max(1, (PREWARM_THUMBNAILS + sectionCount - 1) / sectionCount);
                    for (Catalog.Section section : home.sections) {
                        int n = 0;
                        for (ModCard card : section.items) {
                            if (n++ >= perSection || count >= PREWARM_THUMBNAILS) break;
                            count++;
                            images.warm(card.thumb);
                            images.warm(card.icon);
                        }
                    }
                } catch (ApiException e) {
                    Log.debug("prewarm home failed: " + e.code);
                }
                try {
                    json.loadNow(ApiClient.filtersPath(), Catalog.Filters.class, CONFIG_MAX_AGE_MS);
                } catch (ApiException e) {
                    Log.debug("prewarm filters failed: " + e.code);
                }
                int categoryLimit = game.packFormat() <= 1 ? 12 : 16;
                for (String tag : DiscoverSections.CATEGORY_TAGS) {
                    PackQuery query = PackQuery.popular()
                            .withTags(Collections.singletonList(tag))
                            .withLimit(categoryLimit);
                    try {
                        json.loadNow(ApiClient.packsPath(query), Catalog.Page.class, LIST_MAX_AGE_MS);
                    } catch (ApiException e) {
                        Log.debug("prewarm category " + tag + " failed: " + e.code);
                    }
                }
                return null;
            }
        });
    }

    /**
     * Fetches the server config when the copy we have is older than its cache time (five minutes,
     * the server's s-maxage), on the API executor: on world join and when a Packs screen opens, so
     * a kill switch reaches a game that has been running for hours (an unchanged config costs a
     * 304). A failed attempt is tried again 30 s later at the earliest. Safe on the render thread.
     */
    public void refreshConfigIfStale() {
        long now = clock.now();
        if (now - configFreshAt < CONFIG_MAX_AGE_MS || now - configTriedAt < CONFIG_RETRY_MS) return;
        if (!configLoading.compareAndSet(false, true)) return;
        configTriedAt = now;
        executors.api(new Callable<Void>() {
            @Override
            public Void call() {
                try {
                    refreshConfigNow();
                } finally {
                    configLoading.set(false);
                }
                return null;
            }
        });
    }

    /** Loads the config (cache first) on the calling worker thread. */
    public ModConfig refreshConfigNow() {
        try {
            configTriedAt = clock.now();
            ModConfig fresh = json.loadNow(ApiClient.configPath(), ModConfig.class, CONFIG_MAX_AGE_MS).normalized();
            config = fresh;
            presence.setConfig(fresh);
            // Fresh only when the server answered (200 or 304): a saved copy served while offline
            // keeps its old time, so the next try comes after the 30 s retry, not 5 minutes later.
            configFreshAt = json.confirmedAt(ApiClient.configPath());
        } catch (ApiException e) {
            Log.debug("config failed: " + e.code);
        }
        return config;
    }

    /** Stops worker threads and flushes state files. */
    public void shutdown() {
        settingsFile.writeNow();
        recents.flush();
        profiles.flush();
        likes.flush();
        executors.shutdown();
    }
}
