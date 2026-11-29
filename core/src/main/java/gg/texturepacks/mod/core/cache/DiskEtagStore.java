package gg.texturepacks.mod.core.cache;

import gg.texturepacks.mod.core.http.EtagStore;
import gg.texturepacks.mod.core.tasks.Clock;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * {@link EtagStore} on a {@link DiskCache} with a small memory layer. Entry format:
 * {@code "PKE1", storedAt, etag, contentType, body}.
 */
public final class DiskEtagStore implements EtagStore {
    private static final int MAGIC = 0x504b4531; // "PKE1"

    private final DiskCache disk;
    private final Clock clock;
    private final LruCache<String, Entry> memory = new LruCache<String, Entry>(64, 4L * 1024 * 1024, new LruCache.Weigher<Entry>() {
        @Override
        public long weigh(Entry value) {
            return value.body.length + 128;
        }
    });

    public DiskEtagStore(DiskCache disk, Clock clock) {
        this.disk = disk;
        this.clock = clock;
    }

    @Override
    public Entry get(String url) {
        Entry e = memory.get(url);
        if (e != null) return e;
        byte[] data = disk.get(url);
        if (data == null) return null;
        e = decode(data);
        if (e != null) memory.put(url, e);
        return e;
    }

    @Override
    public void put(String url, String etag, byte[] body, String contentType) {
        Entry e = new Entry(etag, body, contentType, clock.now());
        memory.put(url, e);
        disk.put(url, encode(e));
    }

    /**
     * A 304 confirmed the stored body: only its {@code storedAt} changes. The memory copy is
     * replaced and on disk just the 8 byte stamp after the magic is rewritten, not the body.
     */
    @Override
    public void touch(String url) {
        Entry old = get(url);
        if (old == null) return;
        long now = clock.now();
        memory.put(url, new Entry(old.etag, old.body, old.contentType, now));
        byte[] stamp = new byte[8];
        for (int i = 0; i < 8; i++) stamp[i] = (byte) (now >>> (56 - 8 * i));
        if (!disk.overwrite(url, 4, stamp)) disk.put(url, encode(new Entry(old.etag, old.body, old.contentType, now)));
    }

    static byte[] encode(Entry e) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(e.body.length + 128);
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeInt(MAGIC);
            out.writeLong(e.storedAt);
            out.writeUTF(e.etag == null ? "" : e.etag);
            out.writeUTF(e.contentType == null ? "" : e.contentType);
            out.writeInt(e.body.length);
            out.write(e.body);
            out.flush();
            return bytes.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    static Entry decode(byte[] data) {
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
            if (in.readInt() != MAGIC) return null;
            long storedAt = in.readLong();
            String etag = in.readUTF();
            String type = in.readUTF();
            int length = in.readInt();
            if (length < 0 || length > data.length) return null;
            byte[] body = new byte[length];
            in.readFully(body);
            return new Entry(etag.isEmpty() ? null : etag, body, type.isEmpty() ? null : type, storedAt);
        } catch (IOException e) {
            return null;
        }
    }
}
