package gg.texturepacks.mod.core.util;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ThreadLocalRandom;

/** Small Java 8 IO helpers. */
public final class Io {
    private Io() {
    }

    /** Reads a stream fully, failing when it holds more than {@code maxBytes}. */
    public static byte[] readAll(InputStream in, long maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
        byte[] buffer = new byte[16 * 1024];
        long total = 0;
        int n;
        while ((n = in.read(buffer)) > 0) {
            total += n;
            if (total > maxBytes) throw new IOException("response larger than " + maxBytes + " bytes");
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    /** Writes bytes to a temp file next to the target, then moves it into place atomically. */
    public static void writeAtomic(File target, byte[] data) throws IOException {
        File dir = target.getAbsoluteFile().getParentFile();
        if (dir != null) mkdirs(dir);
        File tmp = new File(dir, target.getName() + ".tmp" + Long.toHexString(ThreadLocalRandom.current().nextLong() & Long.MAX_VALUE));
        boolean ok = false;
        try {
            FileOutputStream out = new FileOutputStream(tmp);
            boolean written = false;
            try {
                out.write(data);
                written = true;
            } finally {
                if (written) out.close();
                else closeQuietly(out);
            }
            moveAtomic(tmp, target);
            ok = true;
        } finally {
            if (!ok) tmp.delete();
        }
    }

    /** Moves a file, atomically where the file system allows it, replacing the target. */
    public static void moveAtomic(File from, File to) throws IOException {
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Skips exactly {@code n} bytes (or fails at the end of the stream). */
    public static void skipFully(InputStream in, long n) throws IOException {
        byte[] scratch = null;
        while (n > 0) {
            long skipped = in.skip(n);
            if (skipped > 0) {
                n -= skipped;
                continue;
            }
            if (scratch == null) scratch = new byte[8192];
            int read = in.read(scratch, 0, (int) Math.min(scratch.length, n));
            if (read < 0) throw new java.io.EOFException("stream ended while skipping");
            n -= read;
        }
    }

    public static void closeQuietly(Closeable closeable) {
        if (closeable == null) return;
        try {
            closeable.close();
        } catch (IOException ignored) {
            // nothing useful to do
        }
    }

    public static void mkdirs(File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) throw new IOException("cannot create " + dir);
    }

    /** Reads a whole small file as UTF-8, or returns null when it does not exist. */
    public static String readTextOrNull(File file, long maxBytes) throws IOException {
        if (!file.isFile()) return null;
        InputStream in = new java.io.FileInputStream(file);
        try {
            return new String(readAll(in, maxBytes), Json.UTF8);
        } finally {
            in.close();
        }
    }
}
