package gg.texturepacks.mod.core.install;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Checks a downloaded pack before it goes into resourcepacks/: zip magic, a readable central
 * directory, entry names that cannot escape a folder (zip-slip), bounded entry count and
 * uncompressed size (zip bombs), and a root {@code pack.mcmeta}.
 */
public final class ZipCheck {
    public static final int MAX_ENTRIES = 200_000;
    public static final long MAX_UNCOMPRESSED = 4L * 1024 * 1024 * 1024;
    public static final long MAX_RATIO = 250;

    /** Optional observer invoked for every non-directory entry during a single-pass zip check. */
    interface EntrySink {
        void accept(ZipEntry entry);
    }

    public static final class Report {
        public final int entries;
        public final long uncompressedBytes;
        public final boolean hasPackMeta;

        Report(int entries, long uncompressedBytes, boolean hasPackMeta) {
            this.entries = entries;
            this.uncompressedBytes = uncompressedBytes;
            this.hasPackMeta = hasPackMeta;
        }
    }

    /** Thrown when a file is not an acceptable pack. */
    public static final class Rejected extends IOException {
        private static final long serialVersionUID = 1L;

        public Rejected(String reason) {
            super(reason);
        }
    }

    private ZipCheck() {
    }

    /** True when the bytes start with a local file header ({@code PK\3\4}) or an empty-zip marker. */
    public static boolean hasZipMagic(byte[] head, int length) {
        if (length < 4) return false;
        return head[0] == 'P' && head[1] == 'K'
                && ((head[2] == 3 && head[3] == 4) || (head[2] == 5 && head[3] == 6));
    }

    public static boolean hasZipMagic(File file) throws IOException {
        InputStream in = new FileInputStream(file);
        try {
            byte[] head = new byte[4];
            int n = 0;
            while (n < 4) {
                int r = in.read(head, n, 4 - n);
                if (r < 0) break;
                n += r;
            }
            return hasZipMagic(head, n);
        } finally {
            in.close();
        }
    }

    /** Validates a pack zip, throwing {@link Rejected} with a short reason. */
    public static Report check(File file) throws IOException {
        if (!hasZipMagic(file)) throw new Rejected("not a zip file");
        ZipFile zip;
        try {
            zip = new ZipFile(file);
        } catch (IOException e) {
            throw new Rejected("broken zip: " + e.getMessage());
        }
        try {
            return check(zip, null);
        } finally {
            zip.close();
        }
    }

    /** Validates an already-open pack zip, optionally feeding every non-directory entry to {@code sink}. */
    static Report check(ZipFile zip, EntrySink sink) throws IOException {
        int count = 0;
        long total = 0;
        boolean packMeta = false;
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry e = entries.nextElement();
            if (++count > MAX_ENTRIES) throw new Rejected("too many files");
            String name = e.getName();
            if (!safeName(name)) throw new Rejected("unsafe path in zip");
            long size = e.getSize();
            long compressed = e.getCompressedSize();
            total = addEntrySize(total, size);
            if (size > 0 && compressed > 0 && size > 16L * 1024 * 1024 && size / compressed > MAX_RATIO) {
                throw new Rejected("suspicious compression");
            }
            if (!e.isDirectory()) {
                if (name.equals("pack.mcmeta")) packMeta = true;
                if (sink != null) sink.accept(e);
            }
        }
        if (!packMeta) throw new Rejected("no pack.mcmeta at the root");
        return new Report(count, total, true);
    }

    /** Adds an entry's reported uncompressed size without signed overflow. */
    static long addEntrySize(long total, long size) throws Rejected {
        if (size < -1) throw new Rejected("invalid entry size");
        if (size > 0) {
            if (size > MAX_UNCOMPRESSED - total) throw new Rejected("unpacks too large");
            return total + size;
        }
        return total;
    }

    /** Relative, no parent segments, no drive letters, no NUL. */
    static boolean safeName(String name) {
        int len = name.length();
        if (len == 0) return false;
        char c0 = name.charAt(0);
        if (c0 == '/' || c0 == '\\' || c0 == '\0') return false;
        if (len > 1 && name.charAt(1) == ':') return false;
        int segStart = 0;
        for (int i = 0; i < len; i++) {
            char c = name.charAt(i);
            if (c == '\0') return false;
            if (c == '/' || c == '\\') {
                if (i - segStart == 2 && name.charAt(segStart) == '.' && name.charAt(segStart + 1) == '.') return false;
                segStart = i + 1;
            }
        }
        return !(len - segStart == 2 && name.charAt(segStart) == '.' && name.charAt(segStart + 1) == '.');
    }
}
