package gg.texturepacks.mod.core.install;

import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.InstallDtos;
import gg.texturepacks.mod.core.http.HttpPipeline;
import gg.texturepacks.mod.core.http.HttpRequest;
import gg.texturepacks.mod.core.http.HttpResponse;
import gg.texturepacks.mod.core.platform.MainThread;
import gg.texturepacks.mod.core.tasks.CancelToken;
import gg.texturepacks.mod.core.tasks.Cancellable;
import gg.texturepacks.mod.core.tasks.Clock;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.core.util.Hashing;
import gg.texturepacks.mod.core.util.Io;
import gg.texturepacks.mod.core.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipFile;

/**
 * Gets a pack file for the player's format into resourcepacks/:
 * <ol>
 *   <li>{@code POST /install}, long-polling while the server prepares the file;</li>
 *   <li>streams the presigned URL to {@code <name>.part}, hashing SHA-256 while streaming, never
 *       accepting more bytes than announced; a dropped connection resumes with {@code Range} from
 *       where it stopped (a few tries inside one Get, and again on the next Get of the same file,
 *       also after a restart), and an expired link is replaced by a fresh install answer (the
 *       server charges the cap once per file per day);</li>
 *   <li>verifies size, hash, zip magic and the zip structure ({@link ZipCheck});</li>
 *   <li>moves it atomically to a unique file name and records it in the {@link Library}.</li>
 * </ol>
 * Applying the pack (selection and reload) is the game side's job.
 */
public final class Installer {
    private static final long MAX_TOTAL_MILLIS = 10 * 60_000L;
    private static final int LONG_POLL_SECONDS = 20;
    private static final long PROGRESS_INTERVAL_MS = 100;

    /**
     * REQUESTING: the first install call is out (usually answered at once, the page prepared the
     * file). WAITING_SERVER: the server said queued or processing, with a position and an eta.
     */
    public enum Phase { REQUESTING, WAITING_SERVER, DOWNLOADING, VERIFYING, DONE, FAILED, CANCELLED }

    /** Called on the main thread on every phase change and on download progress. */
    public interface Listener {
        void onUpdate(Job job);
    }

    /** What went wrong, with a stable code for the UI (API.md codes plus client codes). */
    public static final class Failure {
        public static final String VERIFY = "verify-failed";
        public static final String DISK = "disk";
        public static final String TIMEOUT = "timeout";
        public static final String FAILED = "failed";

        public final String code;
        public final String message;
        /** The API error when there was one (limits, resetsAt, unlockable ...). */
        public final ApiException api;

        Failure(String code, String message, ApiException api) {
            this.code = code;
            this.message = message;
            this.api = api;
        }

        @Override
        public String toString() {
            return code + ": " + message;
        }
    }

    /** Stage timings recorded during one install job (milliseconds), for Get diagnostics. */
    public static final class Timings {
        public volatile long installApiMs;
        public volatile int installCalls;
        public volatile long downloadMs;
        public volatile long downloadBytes;
        public volatile long verifyMs;
        public volatile long seeThroughMs;
        public volatile long finalizeMs;
    }

    /** A running install. Fields are written by the worker and read by the UI. */
    public final class Job implements Cancellable {
        public final String slug;
        public final int fmt;
        public final String color;
        private final CancelToken token = new CancelToken();
        private final Timings timings = new Timings();
        private volatile Phase phase = Phase.REQUESTING;
        private volatile long bytes;
        private volatile long total;
        private volatile Integer queuePosition;
        private volatile Integer etaSeconds;
        private volatile Library.Entry result;
        private volatile SeeThrough.Report seeThrough;
        private volatile Failure failure;

        Job(String slug, int fmt, String color) {
            this.slug = slug;
            this.fmt = fmt;
            this.color = color;
        }

        public Phase phase() {
            return phase;
        }

        public long bytes() {
            return bytes;
        }

        public long total() {
            return total;
        }

        /** 0..1 while downloading, else 0 or 1. */
        public float progress() {
            if (phase == Phase.DONE) return 1f;
            long t = total;
            return t <= 0 ? 0f : Math.min(1f, bytes / (float) t);
        }

        public Integer queuePosition() {
            return queuePosition;
        }

        public Integer etaSeconds() {
            return etaSeconds;
        }

        public Library.Entry result() {
            return result;
        }

        /** See-through report computed during zip verification, or null when not configured. */
        public SeeThrough.Report seeThrough() {
            return seeThrough;
        }

        /** Per-stage timings for this install job. */
        public Timings timings() {
            return timings;
        }

        public Failure failure() {
            return failure;
        }

        public boolean isFinished() {
            return phase == Phase.DONE || phase == Phase.FAILED || phase == Phase.CANCELLED;
        }

        @Override
        public void cancel() {
            token.cancel();
        }

        @Override
        public boolean isCancelled() {
            return token.isCancelled();
        }
    }

    /** A kept partial download older than this is deleted (it would never be resumed). */
    static final long PART_MAX_AGE_MS = 3L * 24 * 3600_000L;
    /** Download attempts inside one Get (resumed from the last byte); two in a row without progress end it. */
    static final int MAX_ATTEMPTS = 6;
    /** Fresh links asked for inside one Get when the presigned one expired. */
    static final int MAX_FRESH_LINKS = 2;
    private static final String PART_PREFIX = ".packs-";
    private static final String PART_SUFFIX = ".zip.part";
    private static final java.util.regex.Pattern SHA256 = java.util.regex.Pattern.compile("[0-9a-fA-F]{64}");

    /**
     * The SHA-256 state of partial downloads of this session, by part file name, so a resume does
     * not read the bytes again (after a restart they are read again from the file).
     */
    private final java.util.Map<String, Partial> partials = new java.util.concurrent.ConcurrentHashMap<String, Partial>();
    /** Part files a running install writes (a second Get of the same file uses its own name). */
    private final java.util.Set<String> partsInUse = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String, Boolean>());
    /** Download requests sent (tests). */
    final java.util.concurrent.atomic.AtomicInteger downloadRequests = new java.util.concurrent.atomic.AtomicInteger();
    /** First pause before a resume (doubles up to 8 s); tests shorten it. */
    long retryBaseMs = 1000L;

    private static final class Partial {
        final long length;
        final MessageDigest digest;

        Partial(long length, MessageDigest digest) {
            this.length = length;
            this.digest = digest;
        }
    }

    private static final long STALE_CLEANUP_INTERVAL_MS = 60L * 60_000L;
    private final AtomicLong lastPartCleanupMs = new AtomicLong(Long.MIN_VALUE / 2);
    private volatile boolean seeThroughEnabled;
    private volatile boolean seeThroughTextureAlpha;
    private volatile boolean seeThroughLegacyModels;

    private final ApiClient api;
    private final HttpPipeline http;
    private final Library library;
    private final File resourcePacks;
    private final PacksExecutors executors;
    private final MainThread main;
    private final Clock clock;

    public Installer(ApiClient api, HttpPipeline http, Library library, File resourcePacks,
                     PacksExecutors executors, MainThread main, Clock clock) {
        this.api = api;
        this.http = http;
        this.library = library;
        this.resourcePacks = resourcePacks;
        this.executors = executors;
        this.main = main;
        this.clock = clock;
    }

    /**
     * Enables inline see-through checking during zip verification so a freshly downloaded pack
     * is opened and scanned only once (no second ZipFile open or extra worker round-trip).
     */
    public void configureSeeThrough(boolean textureAlpha, boolean legacyModels) {
        this.seeThroughTextureAlpha = textureAlpha;
        this.seeThroughLegacyModels = legacyModels;
        this.seeThroughEnabled = true;
    }

    /**
     * Starts an install on a background thread.
     *
     * @param title   pack title, the fallback file name
     * @param updated the catalog's {@code updated} stamp, stored for update detection
     */
    public Job install(String slug, final String title, int fmt, String color, final long updated, final Listener listener) {
        final Job job = new Job(slug, fmt, color);
        executors.install(new Callable<Void>() {
            @Override
            public Void call() {
                run(job, title, updated, listener);
                return null;
            }
        });
        return job;
    }

    /** Runs an install on the calling thread (worker threads and tests). */
    public Job installNow(String slug, String title, int fmt, String color, long updated, Listener listener) {
        Job job = new Job(slug, fmt, color);
        run(job, title, updated, listener);
        return job;
    }

    private void run(Job job, String title, long updated, Listener listener) {
        File part = null;
        boolean keepPart = false;
        try {
            InstallDtos.Install ready = awaitReady(job, listener);
            job.total = ready.size;
            job.phase = Phase.DOWNLOADING;
            notify(job, listener);
            Io.mkdirs(resourcePacks);
            scheduleStalePartsCleanup();
            boolean resumable = ready.size > 0 && ready.sha256 != null && SHA256.matcher(ready.sha256).matches();
            part = resumable ? new File(resourcePacks, partName(ready)) : null;
            if (part == null || !partsInUse.add(part.getName())) {
                // No size and hash to tie the bytes to one file, or the same file is downloading already.
                resumable = false;
                part = new File(resourcePacks, "packs-" + Long.toHexString(ThreadLocalRandom.current().nextLong() & Long.MAX_VALUE) + PART_SUFFIX);
                partsInUse.add(part.getName());
            }
            long dlStart = System.nanoTime();
            Fetched fetched;
            try {
                fetched = downloadWithResume(job, ready, part, listener, resumable);
            } catch (InstallFailure e) {
                throw e;
            } catch (ApiException e) {
                // Offline keeps the bytes for the next Get of the same file; other answers do not.
                keepPart = resumable && e.isOffline();
                throw e;
            } catch (IOException e) {
                keepPart = resumable;
                throw e;
            } catch (CancellationException e) {
                keepPart = resumable;
                throw e;
            } finally {
                job.timings.downloadMs = elapsedMs(dlStart);
                job.timings.downloadBytes = job.bytes;
            }
            ready = fetched.ready;
            String sha = fetched.sha256;

            job.phase = Phase.VERIFYING;
            notify(job, listener);
            long verifyStart = System.nanoTime();
            if (ready.size > 0 && part.length() != ready.size) {
                throw new InstallFailure(Failure.VERIFY, "size mismatch", null);
            }
            if (ready.sha256 != null && !ready.sha256.equalsIgnoreCase(sha)) {
                throw new InstallFailure(Failure.VERIFY, "checksum mismatch", null);
            }
            boolean runSeeThrough = seeThroughEnabled;
            boolean stAlpha = seeThroughTextureAlpha;
            boolean stLegacy = seeThroughLegacyModels;
            SeeThrough.Report stReport = null;
            try {
                if (!ZipCheck.hasZipMagic(part)) throw new ZipCheck.Rejected("not a zip file");
                ZipFile zip;
                try {
                    zip = new ZipFile(part);
                } catch (IOException e) {
                    throw new ZipCheck.Rejected("broken zip: " + e.getMessage());
                }
                try {
                    SeeThrough.ZipCollector collector = runSeeThrough ? new SeeThrough.ZipCollector(stAlpha) : null;
                    ZipCheck.check(zip, collector);
                    job.timings.verifyMs = elapsedMs(verifyStart);
                    if (runSeeThrough) {
                        long stStart = System.nanoTime();
                        stReport = SeeThrough.check(zip, collector, stAlpha, stLegacy);
                        job.timings.seeThroughMs = elapsedMs(stStart);
                    }
                } finally {
                    zip.close();
                }
            } catch (ZipCheck.Rejected e) {
                job.timings.verifyMs = elapsedMs(verifyStart);
                throw new InstallFailure(Failure.VERIFY, e.getMessage(), null);
            }
            job.token.throwIfCancelled();

            long finalizeStart = System.nanoTime();
            // Reserve the name (an empty file we created) and move the download over our own
            // placeholder: a file that appears meanwhile can never be replaced.
            File target = FileNames.reserve(resourcePacks, FileNames.sanitize(ready.fileName, title != null ? title : job.slug));
            try {
                Io.moveAtomic(part, target);
            } catch (IOException e) {
                if (target.isFile() && target.length() == 0) target.delete();
                throw e;
            }
            partials.remove(part.getName());
            partsInUse.remove(part.getName());
            part = null;
            if (stReport != null) SeeThrough.cache(target, stAlpha, stLegacy, stReport);

            Library.Entry entry = new Library.Entry();
            entry.slug = job.slug;
            entry.title = title;
            entry.file = target.getName();
            entry.sha256 = sha;
            entry.size = target.length();
            // The format the install was for, which is what "installed" is checked against. The
            // server may serve an older conversion when it has none for a new game version yet.
            entry.fmt = job.fmt != 0 ? job.fmt : ready.fmt;
            entry.kind = ready.kind;
            entry.color = job.color;
            entry.installedAt = clock.now();
            entry.updated = updated;
            library.add(entry);
            job.timings.finalizeMs = elapsedMs(finalizeStart);
            job.seeThrough = stReport;
            job.result = entry;
            job.phase = Phase.DONE;
        } catch (CancellationException e) {
            job.phase = Phase.CANCELLED;
        } catch (InstallFailure f) {
            job.failure = f.failure;
            job.phase = Phase.FAILED;
        } catch (ApiException e) {
            job.failure = new Failure(e.code, e.getMessage(), e);
            job.phase = Phase.FAILED;
        } catch (IOException e) {
            String msg = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
            boolean disk = msg.contains("space") || msg.contains("denied") || msg.contains("used by another process");
            if (disk) keepPart = false;
            job.failure = new Failure(disk ? Failure.DISK : ApiException.OFFLINE, e.getMessage(), null);
            job.phase = Phase.FAILED;
        } catch (RuntimeException e) {
            Log.warn("install crashed", e);
            keepPart = false;
            job.failure = new Failure(Failure.FAILED, "Unexpected error", null);
            job.phase = Phase.FAILED;
        } finally {
            if (part != null) {
                partsInUse.remove(part.getName());
                if (!keepPart) {
                    partials.remove(part.getName());
                    if (part.exists() && !part.delete()) part.deleteOnExit();
                } else {
                    Log.info("download stopped at " + part.length() + " bytes, kept to resume");
                }
            }
        }
        if (job.isCancelled() && job.phase != Phase.DONE) job.phase = Phase.CANCELLED;
        notify(job, listener);
    }

    /** The kept partial file of one exact file (its hash and size), in resourcepacks/ (vanilla lists only .zip files and folders). */
    static String partName(InstallDtos.Install ready) {
        return PART_PREFIX + ready.sha256.substring(0, 16).toLowerCase(Locale.ROOT) + "-" + ready.size + PART_SUFFIX;
    }

    /** Runs stale-part cleanup off the critical download path (once per hour) when executors exist. */
    private void scheduleStalePartsCleanup() {
        if (executors == null) {
            deleteStaleParts();
            return;
        }
        long now = clock.now();
        long prev = lastPartCleanupMs.get();
        if (now - prev < STALE_CLEANUP_INTERVAL_MS) return;
        if (!lastPartCleanupMs.compareAndSet(prev, now)) return;
        executors.io(new Runnable() {
            @Override
            public void run() {
                deleteStaleParts();
            }
        });
    }

    /** Partial downloads nobody resumed for three days, and leftovers of crashed installs older than a day. */
    private void deleteStaleParts() {
        File[] files = resourcePacks.listFiles();
        if (files == null) return;
        long now = System.currentTimeMillis();
        for (File f : files) {
            String n = f.getName();
            if (!n.endsWith(PART_SUFFIX) || partsInUse.contains(n)) continue;
            long age = now - f.lastModified();
            boolean stale = n.startsWith(PART_PREFIX) ? age > PART_MAX_AGE_MS : n.startsWith("packs-") && age > 24 * 3600_000L;
            if (stale && f.delete()) partials.remove(n);
        }
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    /** The finished download: the install answer it came from (a fresh link may replace the first) and its SHA-256. */
    private static final class Fetched {
        final InstallDtos.Install ready;
        final String sha256;

        Fetched(InstallDtos.Install ready, String sha256) {
            this.ready = ready;
            this.sha256 = sha256;
        }
    }

    /** The presigned link was refused (expired after 300 s, or the object moved): ask for a fresh one. */
    private static final class LinkRefused extends IOException {
        private static final long serialVersionUID = 1L;

        LinkRefused(int status) {
            super("download link refused (HTTP " + status + ")");
        }
    }

    /**
     * Downloads with resume: after a dropped connection the next attempt asks for the rest with
     * {@code Range} (a few attempts, backing off; two in a row without new bytes end the Get and the
     * bytes stay for the next one); a refused link is replaced by a fresh install answer for the
     * same file.
     */
    private Fetched downloadWithResume(Job job, InstallDtos.Install ready, File part, Listener listener, boolean resumable) throws IOException {
        int attempts = 0;
        int freshLinks = 0;
        int stalled = 0;
        while (true) {
            job.token.throwIfCancelled();
            long before = part.isFile() ? part.length() : 0;
            try {
                return new Fetched(ready, download(job, ready, part, listener, resumable));
            } catch (LinkRefused e) {
                if (freshLinks >= MAX_FRESH_LINKS) throw new InstallFailure(Failure.FAILED, e.getMessage(), null);
                freshLinks++;
                Log.info("download link refused, asking for a fresh one");
                InstallDtos.Install fresh = awaitReady(job, null);
                job.phase = Phase.DOWNLOADING;
                notify(job, listener);
                if (resumable && (fresh.sha256 == null || !fresh.sha256.equalsIgnoreCase(ready.sha256) || fresh.size != ready.size)) {
                    // The server hands out another file now (the pack changed): these bytes are not part of it.
                    throw new InstallFailure(Failure.FAILED, "the file changed while downloading", null);
                }
                ready = fresh;
            } catch (InstallFailure e) {
                throw e;
            } catch (ApiException e) {
                if (!e.isOffline()) throw e;
                stalled = afterBreak(job, e, part, before, ++attempts, resumable, stalled);
            } catch (IOException e) {
                stalled = afterBreak(job, e, part, before, ++attempts, resumable, stalled);
            }
        }
    }

    /** A broken download: waits and returns the count of attempts in a row without new bytes, or gives up. */
    private int afterBreak(Job job, IOException e, File part, long before, int attempts, boolean resumable, int stalled) throws IOException {
        long now = part.isFile() ? part.length() : 0;
        int stalledNow = now > before ? 0 : stalled + 1;
        if (!resumable || attempts >= MAX_ATTEMPTS || stalledNow >= 2) throw e;
        long pause = Math.min(8L * retryBaseMs, retryBaseMs << Math.min(3, attempts - 1));
        Log.info("download broke off at " + now + " bytes (" + Log.safe(e.getClass().getSimpleName()) + "), resuming in " + pause + " ms");
        if (!job.token.sleep(pause)) throw new CancellationException();
        return stalledNow;
    }

    /** The hash of the first {@code length} bytes of a kept part: this session's state, else read from the file. */
    private MessageDigest digestOf(File part, long length) throws IOException {
        Partial p = partials.get(part.getName());
        if (p != null && p.length == length) {
            try {
                return (MessageDigest) p.digest.clone();
            } catch (CloneNotSupportedException ignored) {
                // read the file below
            }
        }
        MessageDigest digest = Hashing.sha256();
        InputStream in = new java.io.FileInputStream(part);
        try {
            byte[] buffer = new byte[64 * 1024];
            long left = length;
            while (left > 0) {
                int n = in.read(buffer, 0, (int) Math.min(buffer.length, left));
                if (n < 0) throw new java.io.EOFException("part file shorter than expected");
                digest.update(buffer, 0, n);
                left -= n;
            }
        } finally {
            in.close();
        }
        return digest;
    }

    /**
     * Asks for the download link, long-polling immediately on the very first call so a conversion
     * in progress returns as soon as it finishes without a second round-trip or a retryAfterMs
     * sleep. If the server still answers pending after holding the long poll, the next poll goes
     * out immediately; an instant pending answer (proxy or fast server reply) still paces by
     * retryAfterMs to avoid spinning.
     */
    private InstallDtos.Install awaitReady(Job job, Listener listener) throws IOException {
        long start = System.nanoTime();
        long deadline = clock.now() + MAX_TOTAL_MILLIS;
        notify(job, listener);
        try {
            while (true) {
                job.token.throwIfCancelled();
                long reqStart = System.nanoTime();
                job.timings.installCalls++;
                InstallDtos.Install answer;
                try {
                    answer = api.install(job.slug, job.fmt, job.color, LONG_POLL_SECONDS);
                } catch (ApiException e) {
                    boolean transientBusy = (e.status == 503 && "busy".equals(e.code))
                            || (e.code.equals(ApiException.RATE_LIMITED) && e.retryAfterSeconds <= 30);
                    if (transientBusy && clock.now() < deadline) {
                        if (!job.token.sleep(Math.max(1, Math.min(30, e.retryAfterSeconds)) * 1000L)) throw new CancellationException();
                        continue;
                    }
                    throw e;
                }
                if (answer.isReady()) {
                    if (answer.url == null) throw new InstallFailure(Failure.FAILED, "no download link", null);
                    return answer;
                }
                if (answer.isFailed()) {
                    throw new InstallFailure(answer.error != null ? answer.error : Failure.FAILED,
                            answer.message != null ? answer.message : "The server could not prepare this pack", null);
                }
                if (!answer.isPending()) throw new InstallFailure(Failure.FAILED, "unexpected state", null);
                job.queuePosition = answer.position;
                job.etaSeconds = answer.etaSeconds;
                job.phase = Phase.WAITING_SERVER;
                notify(job, listener);
                job.token.throwIfCancelled();
                if (clock.now() >= deadline) throw new InstallFailure(Failure.TIMEOUT, "still preparing", null);
                long elapsedMs = elapsedMs(reqStart);
                long pause = answer.retryAfterMs == null ? 1000 : Math.max(250, Math.min(5000, answer.retryAfterMs));
                long remaining = pause - elapsedMs;
                if (remaining > 0 && !job.token.sleep(remaining)) throw new CancellationException();
            }
        } finally {
            job.timings.installApiMs += elapsedMs(start);
        }
    }

    private String download(Job job, InstallDtos.Install ready, File part, Listener listener, boolean resumable) throws IOException {
        long offset = resumable && part.isFile() ? part.length() : 0;
        if (offset > ready.size) {
            // Not a prefix of this file: start over.
            truncate(part);
            offset = 0;
        }
        MessageDigest digest = offset > 0 ? digestOf(part, offset) : Hashing.sha256();
        if (offset > 0 && offset == ready.size) {
            // Everything arrived before the connection dropped: nothing left to fetch.
            job.bytes = offset;
            return Hashing.hex(digest.digest());
        }
        HttpRequest.Builder builder = HttpRequest.get(ready.url).stream(true).timeouts(15_000, 30_000);
        if (offset > 0) builder.header("Range", "bytes=" + offset + "-");
        downloadRequests.incrementAndGet();
        HttpResponse response = http.execute(builder.build());
        try {
            int status = response.status;
            if (status == 400 || status == 401 || status == 403 || status == 404 || status == 410) {
                // An expired presigned link (300 s) or one the storage no longer serves.
                throw new LinkRefused(status);
            }
            if (offset > 0 && status == 416) {
                truncate(part);
                partials.remove(part.getName());
                throw new IOException("range not satisfiable, starting over");
            }
            if (offset > 0 && status == 206 && !rangeStartsAt(response.header("content-range"), offset)) {
                truncate(part);
                partials.remove(part.getName());
                throw new IOException("unexpected range answer, starting over");
            }
            boolean append = offset > 0 && status == 206;
            if (!append) {
                if (status != 200) throw new InstallFailure(Failure.FAILED, "download HTTP " + status, null);
                // A fresh download, or the server ignored the range and sends the whole file.
                offset = 0;
                digest = Hashing.sha256();
            }
            if (job.total <= 0) {
                try {
                    job.total = Long.parseLong(String.valueOf(response.header("content-length")).trim());
                } catch (NumberFormatException ignored) {
                    job.total = 0;
                }
            }
            if (response.stream == null) throw new InstallFailure(Failure.FAILED, "download without a body", null);
            InputStream in = response.stream;
            OutputStream out = new FileOutputStream(part, append);
            long limit = ready.size > 0 ? ready.size : ZipCheck.MAX_UNCOMPRESSED;
            job.bytes = offset;
            boolean clean = false;
            try {
                byte[] buffer = new byte[64 * 1024];
                byte[] head = new byte[4];
                // A resumed file's first bytes were checked when they arrived.
                int headLength = append ? 4 : 0;
                long lastNotify = 0;
                int n;
                while ((n = in.read(buffer)) > 0) {
                    job.token.throwIfCancelled();
                    if (headLength < 4) {
                        int take = Math.min(4 - headLength, n);
                        System.arraycopy(buffer, 0, head, headLength, take);
                        headLength += take;
                        if (headLength == 4 && !ZipCheck.hasZipMagic(head, 4)) {
                            throw new InstallFailure(Failure.VERIFY, "not a zip file", null);
                        }
                    }
                    if (job.bytes + n > limit) throw new InstallFailure(Failure.VERIFY, "larger than announced", null);
                    digest.update(buffer, 0, n);
                    out.write(buffer, 0, n);
                    job.bytes += n;
                    long now = System.nanoTime() / 1_000_000L;
                    if (now - lastNotify >= PROGRESS_INTERVAL_MS) {
                        lastNotify = now;
                        notify(job, listener);
                    }
                }
                clean = true;
            } finally {
                out.close();
                if (!clean && resumable) remember(part, job.bytes, digest);
            }
            if (resumable && job.bytes < ready.size) {
                long body = -1;
                try {
                    body = Long.parseLong(String.valueOf(response.header("content-length")).trim());
                } catch (NumberFormatException ignored) {
                    // unknown length
                }
                // The whole answer arrived and is still short: the file is not what was announced.
                if (body >= 0 && job.bytes - offset >= body) throw new InstallFailure(Failure.VERIFY, "size mismatch", null);
                // The stream ended early without an error: the next attempt asks for the rest.
                remember(part, job.bytes, digest);
                throw new java.io.EOFException("download ended at " + job.bytes + " of " + ready.size + " bytes");
            }
            return Hashing.hex(digest.digest());
        } finally {
            response.close();
        }
    }

    /** Keeps the hash state of the bytes written so far (a resume then does not read them again). */
    private void remember(File part, long length, MessageDigest digest) {
        try {
            if (part.length() == length) partials.put(part.getName(), new Partial(length, (MessageDigest) digest.clone()));
        } catch (CloneNotSupportedException ignored) {
            partials.remove(part.getName());
        }
    }

    private static boolean rangeStartsAt(String contentRange, long offset) {
        if (contentRange == null) return false;
        return contentRange.trim().toLowerCase(Locale.ROOT).startsWith("bytes " + offset + "-");
    }

    private static void truncate(File part) throws IOException {
        new FileOutputStream(part, false).close();
    }

    private void notify(final Job job, final Listener listener) {
        if (listener == null) return;
        main.execute(new Runnable() {
            @Override
            public void run() {
                listener.onUpdate(job);
            }
        });
    }

    private static final class InstallFailure extends IOException {
        private static final long serialVersionUID = 1L;
        final Failure failure;

        InstallFailure(String code, String message, ApiException api) {
            super(message);
            this.failure = new Failure(code, message, api);
        }
    }
}
