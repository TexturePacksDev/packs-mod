package gg.texturepacks.mod.core.state;

import gg.texturepacks.mod.core.util.Io;
import gg.texturepacks.mod.core.util.Json;
import gg.texturepacks.mod.core.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A small JSON state file: read once on a worker (the core is built off the render thread), written
 * atomically on a background executor. Several changes in a row collapse into one write.
 * <p>
 * Thread rule: whoever changes the value does it inside {@code synchronized (jsonFile)}; the write
 * serializes under the same lock, so a change can never race the serializer (no lost writes, no
 * ConcurrentModificationException on the IO thread). Only the JSON text is built under the lock;
 * the disk write happens outside it.
 */
public final class JsonFile<T> {
    private final File file;
    private final Class<T> type;
    private final Executor io;
    private final AtomicBoolean writeQueued = new AtomicBoolean();
    private volatile T value;

    public JsonFile(File file, Class<T> type, Executor io) {
        this.file = file;
        this.type = type;
        this.io = io;
    }

    /** Reads the file, or creates a default instance when it is missing or broken. Worker threads only. */
    public synchronized T load() {
        T loaded = null;
        if (file != null) {
            try {
                String text = Io.readTextOrNull(file, 1024 * 1024);
                if (text != null) loaded = Json.parse(text, type);
            } catch (Exception e) {
                Log.warn(file.getName() + " unreadable, using defaults");
            }
        }
        if (loaded == null) loaded = newDefault();
        value = loaded;
        return loaded;
    }

    /** True once the file was read (or defaulted). */
    public boolean isLoaded() {
        return value != null;
    }

    /** The value; loads it first when nobody did (worker threads only in that case). */
    public T get() {
        T v = value;
        return v != null ? v : load();
    }

    /** Schedules a write of the current value. */
    public void save() {
        if (file == null || !writeQueued.compareAndSet(false, true)) return;
        io.execute(new Runnable() {
            @Override
            public void run() {
                writeQueued.set(false);
                writeNow();
            }
        });
    }

    /** Writes on the calling thread (IO executor, shutdown, tests). */
    public void writeNow() {
        if (file == null) return;
        try {
            String json;
            synchronized (this) {
                json = Json.GSON.toJson(get());
            }
            Io.writeAtomic(file, json.getBytes(Json.UTF8));
        } catch (IOException e) {
            Log.warn("could not save " + file.getName() + ": " + e);
        }
    }

    private T newDefault() {
        try {
            return type.newInstance();
        } catch (Exception e) {
            throw new IllegalStateException("no default constructor: " + type, e);
        }
    }
}
