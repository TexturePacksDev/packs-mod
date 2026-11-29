package gg.texturepacks.mod.core.qr;

import java.nio.charset.Charset;

/**
 * A small QR Code encoder (ISO/IEC 18004, model 2) written for the link screen: byte mode only,
 * versions 1 to 10 (up to 271 bytes at level L, 213 at M), every error correction level, the
 * mask with the lowest penalty. The result is a square bit matrix; the caller draws it (no image
 * library involved) and adds the 4 module quiet zone around it.
 */
public final class QrCode {
    /** Error correction level; {@code bits} is the level's value in the format information. */
    public enum Level {
        L(1), M(0), Q(3), H(2);

        final int bits;

        Level(int bits) {
            this.bits = bits;
        }
    }

    public static final int MAX_VERSION = 10;
    private static final Charset UTF8 = Charset.forName("UTF-8");

    // Per version 1..10 (index 0 unused), per level in the order L, M, Q, H.
    private static final int[][] ECC_PER_BLOCK = {
            {0, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18},
            {0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26},
            {0, 13, 22, 18, 26, 18, 24, 18, 22, 20, 24},
            {0, 17, 28, 22, 16, 22, 28, 26, 26, 24, 28},
    };
    private static final int[][] BLOCKS = {
            {0, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4},
            {0, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5},
            {0, 1, 1, 2, 2, 4, 4, 6, 6, 8, 8},
            {0, 1, 1, 2, 4, 4, 4, 5, 6, 8, 8},
    };
    /** Alignment pattern centre coordinates for versions 2..10. */
    private static final int[][] ALIGN = {
            {}, {}, {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34}, {6, 22, 38}, {6, 24, 42}, {6, 26, 46}, {6, 28, 50},
    };

    public final int version;
    public final int size;
    public final Level level;
    public final int mask;
    private final boolean[][] dark;
    private final boolean[][] function;

    private QrCode(int version, Level level, byte[] codewords, int forcedMask) {
        this.version = version;
        this.size = version * 4 + 17;
        this.level = level;
        this.dark = new boolean[size][size];
        this.function = new boolean[size][size];
        drawFunctionPatterns();
        placeCodewords(codewords);
        int chosen = forcedMask;
        if (chosen < 0) {
            int best = Integer.MAX_VALUE;
            for (int m = 0; m < 8; m++) {
                applyMask(m);
                drawFormat(m);
                int p = penalty();
                if (p < best) {
                    best = p;
                    chosen = m;
                }
                applyMask(m); // XOR again: undone
            }
        }
        this.mask = chosen;
        applyMask(chosen);
        drawFormat(chosen);
    }

    /** Encodes UTF-8 text with the smallest version that fits at {@code level}. */
    public static QrCode encode(String text, Level level) {
        return encode(text.getBytes(UTF8), level, -1);
    }

    /**
     * Encodes bytes. {@code mask} 0..7 forces a mask (tests); -1 picks the best one.
     *
     * @throws IllegalArgumentException when the data does not fit in version {@value #MAX_VERSION}
     */
    public static QrCode encode(byte[] data, Level level, int mask) {
        if (mask < -1 || mask > 7) throw new IllegalArgumentException("mask");
        for (int v = 1; v <= MAX_VERSION; v++) {
            int capacityBits = dataCodewords(v, level) * 8;
            int countBits = v <= 9 ? 8 : 16;
            int needed = 4 + countBits + data.length * 8;
            if (needed <= capacityBits) {
                return new QrCode(v, level, withErrorCorrection(v, level, dataBits(data, countBits, capacityBits)), mask);
            }
        }
        throw new IllegalArgumentException("too long for a QR code up to version " + MAX_VERSION);
    }

    /** True for a dark module; x is the column, y the row, both 0..size-1. */
    public boolean isDark(int x, int y) {
        return x >= 0 && y >= 0 && x < size && y < size && dark[y][x];
    }

    // ------------------------------------------------------------------ data

    /** Total codeword capacity of a version (data plus error correction), in 8 bit codewords. */
    static int rawCodewords(int version) {
        int modules = (16 * version + 128) * version + 64;
        if (version >= 2) {
            int n = version / 7 + 2;
            modules -= (25 * n - 10) * n - 55;
            if (version >= 7) modules -= 36;
        }
        return modules / 8;
    }

    static int dataCodewords(int version, Level level) {
        int l = level.ordinal();
        return rawCodewords(version) - ECC_PER_BLOCK[l][version] * BLOCKS[l][version];
    }

    /** Mode, count, data, terminator, byte padding and the 0xEC 0x11 pad codewords. */
    private static byte[] dataBits(byte[] data, int countBits, int capacityBits) {
        BitWriter w = new BitWriter(capacityBits / 8);
        w.put(0x4, 4); // byte mode
        w.put(data.length, countBits);
        for (byte b : data) w.put(b & 0xFF, 8);
        w.put(0, Math.min(4, capacityBits - w.length));
        w.put(0, (8 - w.length % 8) % 8);
        for (int pad = 0xEC; w.length < capacityBits; pad ^= 0xEC ^ 0x11) w.put(pad, 8);
        return w.bytes;
    }

    /** Splits the data into blocks, adds Reed-Solomon codewords to each and interleaves them. */
    private static byte[] withErrorCorrection(int version, Level level, byte[] data) {
        int l = level.ordinal();
        int blocks = BLOCKS[l][version];
        int eccLen = ECC_PER_BLOCK[l][version];
        int raw = rawCodewords(version);
        int shortBlocks = blocks - raw % blocks;
        int shortDataLen = raw / blocks - eccLen;
        byte[] generator = ReedSolomon.generator(eccLen);

        byte[][] dataBlocks = new byte[blocks][];
        byte[][] eccBlocks = new byte[blocks][];
        int offset = 0;
        for (int i = 0; i < blocks; i++) {
            int len = shortDataLen + (i < shortBlocks ? 0 : 1);
            dataBlocks[i] = new byte[len];
            System.arraycopy(data, offset, dataBlocks[i], 0, len);
            offset += len;
            eccBlocks[i] = ReedSolomon.remainder(dataBlocks[i], generator);
        }
        byte[] out = new byte[raw];
        int k = 0;
        for (int i = 0; i <= shortDataLen; i++) {
            for (int b = 0; b < blocks; b++) {
                if (i < dataBlocks[b].length) out[k++] = dataBlocks[b][i];
            }
        }
        for (int i = 0; i < eccLen; i++) {
            for (int b = 0; b < blocks; b++) out[k++] = eccBlocks[b][i];
        }
        return out;
    }

    // ------------------------------------------------------------------ drawing

    private void set(int x, int y, boolean isDark) {
        dark[y][x] = isDark;
        function[y][x] = true;
    }

    private void drawFunctionPatterns() {
        for (int i = 0; i < size; i++) {
            set(6, i, i % 2 == 0);
            set(i, 6, i % 2 == 0);
        }
        finder(3, 3);
        finder(size - 4, 3);
        finder(3, size - 4);
        int[] centres = ALIGN[version];
        for (int i = 0; i < centres.length; i++) {
            for (int j = 0; j < centres.length; j++) {
                boolean onFinder = (i == 0 && j == 0) || (i == 0 && j == centres.length - 1) || (i == centres.length - 1 && j == 0);
                if (!onFinder) alignment(centres[i], centres[j]);
            }
        }
        drawFormat(0); // reserves the format areas; redrawn with the real mask
        drawVersion();
    }

    /** A 7x7 finder pattern with its light separator, centred on (cx, cy). */
    private void finder(int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int x = cx + dx;
                int y = cy + dy;
                if (x < 0 || y < 0 || x >= size || y >= size) continue;
                int ring = Math.max(Math.abs(dx), Math.abs(dy));
                set(x, y, ring != 2 && ring != 4);
            }
        }
    }

    private void alignment(int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                set(cx + dx, cy + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
            }
        }
    }

    /** The 15 bit format information (level and mask, BCH protected), in both copies. */
    private void drawFormat(int maskId) {
        int bits = formatBits(level, maskId);
        for (int i = 0; i <= 5; i++) set(8, i, bit(bits, i));
        set(8, 7, bit(bits, 6));
        set(8, 8, bit(bits, 7));
        set(7, 8, bit(bits, 8));
        for (int i = 9; i < 15; i++) set(14 - i, 8, bit(bits, i));
        for (int i = 0; i < 8; i++) set(size - 1 - i, 8, bit(bits, i));
        for (int i = 8; i < 15; i++) set(8, size - 15 + i, bit(bits, i));
        set(8, size - 8, true); // the module that is always dark
    }

    static int formatBits(Level level, int maskId) {
        int data = level.bits << 3 | maskId;
        int rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        return (data << 10 | rem) ^ 0x5412;
    }

    /** The 18 bit version information of versions 7 and up, in both corners. */
    private void drawVersion() {
        if (version < 7) return;
        int rem = version;
        for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
        int bits = version << 12 | rem;
        for (int i = 0; i < 18; i++) {
            boolean b = bit(bits, i);
            int a = size - 11 + i % 3;
            int c = i / 3;
            set(a, c, b);
            set(c, a, b);
        }
    }

    /** Fills the non-function modules column pair by column pair in the zigzag order. */
    private void placeCodewords(byte[] codewords) {
        int bitIndex = 0;
        int totalBits = codewords.length * 8;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5; // skip the vertical timing column
            boolean upward = ((right + 1) & 2) == 0;
            for (int step = 0; step < size; step++) {
                int y = upward ? size - 1 - step : step;
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    if (function[y][x]) continue;
                    if (bitIndex < totalBits) {
                        dark[y][x] = bit(codewords[bitIndex >>> 3] & 0xFF, 7 - (bitIndex & 7));
                        bitIndex++;
                    }
                    // Remainder bits stay light.
                }
            }
        }
    }

    private void applyMask(int maskId) {
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (function[y][x]) continue;
                if (maskHit(maskId, x, y)) dark[y][x] = !dark[y][x];
            }
        }
    }

    static boolean maskHit(int maskId, int x, int y) {
        switch (maskId) {
            case 0: return (x + y) % 2 == 0;
            case 1: return y % 2 == 0;
            case 2: return x % 3 == 0;
            case 3: return (x + y) % 3 == 0;
            case 4: return (x / 3 + y / 2) % 2 == 0;
            case 5: return x * y % 2 + x * y % 3 == 0;
            case 6: return (x * y % 2 + x * y % 3) % 2 == 0;
            case 7: return ((x + y) % 2 + x * y % 3) % 2 == 0;
            default: throw new IllegalArgumentException("mask");
        }
    }

    // ------------------------------------------------------------------ mask penalty

    /** The four penalty rules of the standard; lower is easier to scan. */
    int penalty() {
        int score = 0;
        for (int line = 0; line < size; line++) {
            score += runs(line, true) + runs(line, false);
            score += finderLike(line, true) + finderLike(line, false);
        }
        for (int y = 0; y < size - 1; y++) {
            for (int x = 0; x < size - 1; x++) {
                boolean c = dark[y][x];
                if (c == dark[y][x + 1] && c == dark[y + 1][x] && c == dark[y + 1][x + 1]) score += 3;
            }
        }
        int darkCount = 0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) if (dark[y][x]) darkCount++;
        }
        int total = size * size;
        // 10 points for every full 5% the dark share is away from 50%.
        int deviation = Math.abs(darkCount * 20 - total * 10);
        score += (deviation / total) * 10;
        return score;
    }

    private boolean at(int line, int i, boolean row) {
        return row ? dark[line][i] : dark[i][line];
    }

    /** Rule 1: five or more equal modules in a row cost 3, plus 1 per extra module. */
    private int runs(int line, boolean row) {
        int score = 0;
        int run = 1;
        for (int i = 1; i <= size; i++) {
            if (i < size && at(line, i, row) == at(line, i - 1, row)) {
                run++;
            } else {
                if (run >= 5) score += 3 + (run - 5);
                run = 1;
            }
        }
        return score;
    }

    private static final boolean[] FINDER_AFTER = {true, false, true, true, true, false, true, false, false, false, false};
    private static final boolean[] FINDER_BEFORE = {false, false, false, false, true, false, true, true, true, false, true};

    /** Rule 3: 1:1:3:1:1 finder look-alikes with four light modules on one side cost 40 each. */
    private int finderLike(int line, boolean row) {
        int score = 0;
        for (int start = -FINDER_AFTER.length + 1; start < size; start++) {
            if (matches(line, start, row, FINDER_AFTER)) score += 40;
            if (matches(line, start, row, FINDER_BEFORE)) score += 40;
        }
        return score;
    }

    private boolean matches(int line, int start, boolean row, boolean[] pattern) {
        boolean sawInside = false;
        for (int k = 0; k < pattern.length; k++) {
            int i = start + k;
            boolean v = i >= 0 && i < size && at(line, i, row); // outside the symbol counts as light
            if (v != pattern[k]) return false;
            if (i >= 0 && i < size && pattern[k]) sawInside = true;
        }
        return sawInside;
    }

    private static boolean bit(int value, int i) {
        return ((value >>> i) & 1) != 0;
    }

    // ------------------------------------------------------------------ helpers

    private static final class BitWriter {
        final byte[] bytes;
        int length;

        BitWriter(int capacityBytes) {
            bytes = new byte[capacityBytes];
        }

        void put(int value, int count) {
            for (int i = count - 1; i >= 0; i--) {
                if (((value >>> i) & 1) != 0) bytes[length >>> 3] |= (byte) (0x80 >>> (length & 7));
                length++;
            }
        }
    }

    /** Reed-Solomon over GF(256) with the QR polynomial x^8 + x^4 + x^3 + x^2 + 1. */
    static final class ReedSolomon {
        private ReedSolomon() {
        }

        static int multiply(int a, int b) {
            int product = 0;
            for (int i = 7; i >= 0; i--) {
                product = (product << 1) ^ ((product >>> 7) * 0x11D);
                if (((b >>> i) & 1) != 0) product ^= a;
            }
            return product & 0xFF;
        }

        /**
         * Coefficients of the generator polynomial (x - a^0)(x - a^1)...(x - a^(degree-1)),
         * highest power first and the leading 1 left out.
         */
        static byte[] generator(int degree) {
            int[] poly = new int[degree];
            poly[degree - 1] = 1;
            int root = 1;
            for (int i = 0; i < degree; i++) {
                for (int j = 0; j < degree; j++) {
                    poly[j] = multiply(poly[j], root);
                    if (j + 1 < degree) poly[j] ^= poly[j + 1];
                }
                root = multiply(root, 2);
            }
            byte[] out = new byte[degree];
            for (int i = 0; i < degree; i++) out[i] = (byte) poly[i];
            return out;
        }

        /** The error correction codewords: the remainder of data * x^n divided by the generator. */
        static byte[] remainder(byte[] data, byte[] generator) {
            int n = generator.length;
            int[] rem = new int[n];
            for (byte d : data) {
                int factor = (d & 0xFF) ^ rem[0];
                System.arraycopy(rem, 1, rem, 0, n - 1);
                rem[n - 1] = 0;
                for (int i = 0; i < n; i++) rem[i] ^= multiply(generator[i] & 0xFF, factor);
            }
            byte[] out = new byte[n];
            for (int i = 0; i < n; i++) out[i] = (byte) rem[i];
            return out;
        }
    }
}
