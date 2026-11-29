package gg.texturepacks.mod.core.auth;

/**
 * ISO 8601 UTC timestamps as the API sends them ({@code 2026-11-08T12:00:00Z}, optional fraction,
 * {@code Z} or a {@code +hh:mm} offset). A hand parser: no formatter objects, no exceptions for
 * the shapes it does not know, so it is cheap enough to call anywhere.
 */
public final class Iso {
    private Iso() {
    }

    public static long parseMillis(String text, long fallback) {
        if (text == null) return fallback;
        int n = text.length();
        int i = 0;
        while (i < n && text.charAt(i) == ' ') i++;
        while (n > i && text.charAt(n - 1) == ' ') n--;
        // yyyy-MM-ddTHH:mm:ss
        if (n - i < 19) return fallback;
        int year = digits(text, i, 4);
        int month = digits(text, i + 5, 2);
        int day = digits(text, i + 8, 2);
        int hour = digits(text, i + 11, 2);
        int minute = digits(text, i + 14, 2);
        int second = digits(text, i + 17, 2);
        char t = text.charAt(i + 10);
        if (year < 0 || month < 1 || month > 12 || day < 1 || day > 31 || hour < 0 || hour > 23 || minute < 0
                || minute > 59 || second < 0 || second > 60 || text.charAt(i + 4) != '-' || text.charAt(i + 7) != '-'
                || (t != 'T' && t != 't' && t != ' ') || text.charAt(i + 13) != ':' || text.charAt(i + 16) != ':') {
            return fallback;
        }
        int p = i + 19;
        int millis = 0;
        if (p < n && text.charAt(p) == '.') {
            p++;
            int scale = 100;
            int start = p;
            while (p < n && text.charAt(p) >= '0' && text.charAt(p) <= '9') {
                if (scale > 0) millis += (text.charAt(p) - '0') * scale;
                scale /= 10;
                p++;
            }
            if (p == start) return fallback;
        }
        long offsetMinutes;
        if (p < n && (text.charAt(p) == 'Z' || text.charAt(p) == 'z') && p + 1 == n) {
            offsetMinutes = 0;
        } else if (p < n && (text.charAt(p) == '+' || text.charAt(p) == '-')) {
            int sign = text.charAt(p) == '-' ? -1 : 1;
            int oh = digits(text, p + 1, 2);
            int om;
            if (p + 6 == n && text.charAt(p + 3) == ':') om = digits(text, p + 4, 2);
            else if (p + 5 == n) om = digits(text, p + 3, 2);
            else if (p + 3 == n) om = 0;
            else return fallback;
            if (oh < 0 || om < 0 || oh > 18 || om > 59) return fallback;
            offsetMinutes = sign * (oh * 60L + om);
        } else {
            return fallback;
        }
        long days = daysFromCivil(year, month, day);
        long seconds = days * 86_400L + hour * 3600L + minute * 60L + second - offsetMinutes * 60L;
        return seconds * 1000L + millis;
    }

    /** Value of {@code count} ASCII digits at {@code at}, or -1. */
    private static int digits(String s, int at, int count) {
        if (at < 0 || at + count > s.length()) return -1;
        int v = 0;
        for (int k = 0; k < count; k++) {
            char c = s.charAt(at + k);
            if (c < '0' || c > '9') return -1;
            v = v * 10 + (c - '0');
        }
        return v;
    }

    /** Days since 1970-01-01 of a proleptic Gregorian date (Howard Hinnant's algorithm). */
    static long daysFromCivil(int y, int m, int d) {
        y -= m <= 2 ? 1 : 0;
        long era = (y >= 0 ? y : y - 399) / 400;
        long yoe = y - era * 400;
        long doy = (153L * (m + (m > 2 ? -3 : 9)) + 2) / 5 + d - 1;
        long doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
        return era * 146097 + doe - 719468;
    }
}
