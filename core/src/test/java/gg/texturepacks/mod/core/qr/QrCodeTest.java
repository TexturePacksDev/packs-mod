package gg.texturepacks.mod.core.qr;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QrCodeTest {
    private static final String LINK = "https://texturepacks.gg/link/KQ7M2XRD";

    @Test
    void reedSolomonMatchesTheStandardsWorkedExample() {
        // ISO/IEC 18004 annex: "01234567" in version 1-M, 16 data codewords, 10 EC codewords.
        int[] data = {0x10, 0x20, 0x0C, 0x56, 0x61, 0x80, 0xEC, 0x11, 0xEC, 0x11, 0xEC, 0x11, 0xEC, 0x11, 0xEC, 0x11};
        int[] expected = {0xA5, 0x24, 0xD4, 0xC1, 0xED, 0x36, 0xC7, 0x87, 0x2C, 0x55};
        byte[] in = new byte[data.length];
        for (int i = 0; i < data.length; i++) in[i] = (byte) data[i];
        byte[] ecc = QrCode.ReedSolomon.remainder(in, QrCode.ReedSolomon.generator(10));
        int[] got = new int[ecc.length];
        for (int i = 0; i < ecc.length; i++) got[i] = ecc[i] & 0xFF;
        assertArrayEquals(expected, got);
    }

    @Test
    void formatAndVersionBitsMatchTheTables() {
        assertEquals(0x5412, QrCode.formatBits(QrCode.Level.M, 0));
        assertEquals(0x77C4, QrCode.formatBits(QrCode.Level.L, 0)); // 111011111000100
        assertEquals(26, QrCode.rawCodewords(1));
        assertEquals(16, QrCode.dataCodewords(1, QrCode.Level.M));
        assertEquals(44, QrCode.rawCodewords(2));
        assertEquals(196, QrCode.rawCodewords(7));
        assertEquals(346, QrCode.rawCodewords(10));
    }

    @Test
    void theLinkFitsAVersion3SymbolWithFindersTimingAndFormat() {
        QrCode qr = QrCode.encode(LINK, QrCode.Level.M);
        assertEquals(3, qr.version);
        assertEquals(29, qr.size);
        // Finder corners: dark outer ring, light ring, dark 3x3 core.
        for (int[] corner : new int[][]{{0, 0}, {qr.size - 7, 0}, {0, qr.size - 7}}) {
            for (int i = 0; i < 7; i++) {
                assertTrue(qr.isDark(corner[0] + i, corner[1]));
                assertTrue(qr.isDark(corner[0], corner[1] + i));
            }
            assertFalse(qr.isDark(corner[0] + 1, corner[1] + 1));
            assertTrue(qr.isDark(corner[0] + 3, corner[1] + 3));
        }
        // Timing pattern between the finders alternates.
        for (int i = 8; i < qr.size - 8; i++) assertEquals(i % 2 == 0, qr.isDark(i, 6));
        // The always-dark module.
        assertTrue(qr.isDark(8, qr.size - 8));
        // Format bits read back (first copy) decode to level M and the chosen mask.
        int bits = 0;
        for (int i = 0; i <= 5; i++) if (qr.isDark(8, i)) bits |= 1 << i;
        if (qr.isDark(8, 7)) bits |= 1 << 6;
        if (qr.isDark(8, 8)) bits |= 1 << 7;
        if (qr.isDark(7, 8)) bits |= 1 << 8;
        for (int i = 9; i < 15; i++) if (qr.isDark(14 - i, 8)) bits |= 1 << i;
        assertEquals(QrCode.formatBits(QrCode.Level.M, qr.mask), bits);
    }

    @Test
    void largerTextPicksALargerVersionWithVersionInformation() {
        StringBuilder sb = new StringBuilder("https://texturepacks.gg/link/");
        while (sb.length() < 150) sb.append('A');
        QrCode qr = QrCode.encode(sb.toString(), QrCode.Level.M);
        assertTrue(qr.version >= 7, "version " + qr.version);
        assertThrows(IllegalArgumentException.class, () -> QrCode.encode(new String(new char[400]).replace('\0', 'x'), QrCode.Level.H));
    }

    @Test
    void everyMaskEncodesAndTheChosenOneHasTheLowestPenalty() throws Exception {
        byte[] data = LINK.getBytes("UTF-8");
        int best = Integer.MAX_VALUE;
        for (int m = 0; m < 8; m++) best = Math.min(best, QrCode.encode(data, QrCode.Level.M, m).penalty());
        assertEquals(best, QrCode.encode(LINK, QrCode.Level.M).penalty());
    }

    /**
     * Writes PNGs to build/qr-check/ for an independent decode (scripts/check_qr.py decodes them
     * with OpenCV and compares the text). The file name carries the expected text's index.
     */
    @Test
    void writesSamplesForAnIndependentDecoder() throws Exception {
        String[] samples = {LINK, "https://texturepacks.gg/link/ABCDEFGH", "Packs", "https://texturepacks.gg/link/"
                + "ZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZ"};
        File dir = new File("build/qr-check");
        dir.mkdirs();
        StringBuilder index = new StringBuilder();
        for (int s = 0; s < samples.length; s++) {
            for (QrCode.Level level : QrCode.Level.values()) {
                QrCode qr;
                try {
                    qr = QrCode.encode(samples[s], level);
                } catch (IllegalArgumentException tooLong) {
                    continue;
                }
                int scale = 8;
                int quiet = 4;
                int px = (qr.size + 2 * quiet) * scale;
                BufferedImage img = new BufferedImage(px, px, BufferedImage.TYPE_INT_RGB);
                for (int y = 0; y < px; y++) {
                    for (int x = 0; x < px; x++) {
                        boolean dark = qr.isDark(x / scale - quiet, y / scale - quiet);
                        img.setRGB(x, y, dark ? 0x000000 : 0xFFFFFF);
                    }
                }
                String name = "qr-" + s + "-" + level + "-v" + qr.version + "-m" + qr.mask + ".png";
                ImageIO.write(img, "png", new File(dir, name));
                index.append(name).append('\t').append(samples[s]).append('\n');
            }
        }
        java.nio.file.Files.write(new File(dir, "index.tsv").toPath(), index.toString().getBytes("UTF-8"));
    }
}
