package gg.texturepacks.mod.core.util;

/**
 * Minimal logging facade so core needs no logging library. The game side installs a sink that
 * forwards to the game's logger. Everything that might contain server or file text goes through
 * {@link #safe(String)} first: 1.8.9 ships log4j 2.0-beta9, which expands lookups in messages.
 */
public final class Log {
    /** Receives log lines. */
    public interface Sink {
        void log(Level level, String message, Throwable error);
    }

    public enum Level { DEBUG, INFO, WARN, ERROR }

    private static volatile Sink sink = new Sink() {
        @Override
        public void log(Level level, String message, Throwable error) {
            if (level == Level.DEBUG) return;
            System.err.println("[Packs/" + level + "] " + message);
            if (error != null && level == Level.ERROR) error.printStackTrace();
        }
    };

    /** The last warnings and errors, for Copy diagnostics (memory only, redacted). */
    private static final int RECENT_MAX = 20;
    private static final java.util.ArrayDeque<String> RECENT = new java.util.ArrayDeque<String>(RECENT_MAX);
    private static final java.util.regex.Pattern SECRET = java.util.regex.Pattern.compile(
            "(?i)(bearer\\s+)\\S+|eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]*|((?:token|pollToken|code)[\"']?\\s*[:=]\\s*[\"']?)[A-Za-z0-9._~+/=-]{6,}");

    /**
     * A folder shown as a placeholder in diagnostics: one pattern for the folder with either slash,
     * case-insensitive, compiled once when the folder is set (not on every redact call).
     */
    private static final class PathRule {
        final java.util.regex.Pattern pattern;
        final String replacement;

        PathRule(String path, String placeholder) {
            java.util.Set<String> variants = new java.util.LinkedHashSet<String>();
            variants.add(path);
            variants.add(path.replace('\\', '/'));
            variants.add(path.replace('/', '\\'));
            StringBuilder regex = new StringBuilder();
            for (String v : variants) {
                if (regex.length() > 0) regex.append('|');
                regex.append(java.util.regex.Pattern.quote(v));
            }
            pattern = java.util.regex.Pattern.compile(regex.toString(), java.util.regex.Pattern.CASE_INSENSITIVE);
            replacement = java.util.regex.Matcher.quoteReplacement(placeholder);
        }
    }

    private static volatile PathRule[] privatePaths = homeOnly();

    private Log() {
    }

    private static PathRule[] homeOnly() {
        String home = System.getProperty("user.home");
        return home == null || home.length() < 3 ? new PathRule[0] : new PathRule[]{new PathRule(home, "~")};
    }

    /**
     * The game folder, shown as {@code <game>} in diagnostics (and the home folder as {@code ~}):
     * both carry the OS account name.
     */
    public static void setGameDir(java.io.File gameDir) {
        String home = System.getProperty("user.home");
        java.util.List<PathRule> out = new java.util.ArrayList<PathRule>();
        if (gameDir != null) {
            String path;
            try {
                path = gameDir.getCanonicalPath();
            } catch (java.io.IOException e) {
                path = gameDir.getAbsolutePath();
            }
            if (!path.isEmpty()) out.add(new PathRule(path, "<game>"));
        }
        if (home != null && home.length() >= 3) out.add(new PathRule(home, "~"));
        privatePaths = out.toArray(new PathRule[0]);
    }

    public static void setSink(Sink newSink) {
        if (newSink != null) sink = newSink;
    }

    public static void debug(String message) {
        sink.log(Level.DEBUG, message, null);
    }

    public static void info(String message) {
        sink.log(Level.INFO, message, null);
    }

    public static void warn(String message) {
        remember(Level.WARN, message, null);
        sink.log(Level.WARN, message, null);
    }

    public static void warn(String message, Throwable error) {
        remember(Level.WARN, message, error);
        sink.log(Level.WARN, message, error);
    }

    public static void error(String message, Throwable error) {
        remember(Level.ERROR, message, error);
        sink.log(Level.ERROR, message, error);
    }

    private static void remember(Level level, String message, Throwable error) {
        String line = level + " " + redact(safe(message) + (error != null ? ": " + error.getClass().getSimpleName() : ""));
        synchronized (RECENT) {
            if (RECENT.size() >= RECENT_MAX) RECENT.removeFirst();
            RECENT.addLast(new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(new java.util.Date()) + " " + line);
        }
    }

    /** The last {@value #RECENT_MAX} warnings and errors, oldest first, with tokens and codes removed. */
    public static java.util.List<String> recentProblems() {
        synchronized (RECENT) {
            return new java.util.ArrayList<String>(RECENT);
        }
    }

    /** Removes anything that looks like a token, a bearer header or a link code. */
    public static String redact(String text) {
        if (text == null) return "";
        for (PathRule rule : privatePaths) text = rule.pattern.matcher(text).replaceAll(rule.replacement);
        java.util.regex.Matcher m = SECRET.matcher(text);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String keep = m.group(1) != null ? m.group(1) : (m.group(2) != null ? m.group(2) : "");
            m.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(keep + "<hidden>"));
        }
        m.appendTail(out);
        return out.toString();
    }

    /**
     * Makes untrusted text safe to log: breaks lookup syntax, removes control characters and
     * truncates to 300 characters.
     */
    public static String safe(String text) {
        if (text == null) return "null";
        StringBuilder out = new StringBuilder(Math.min(text.length(), 300) + 8);
        for (int i = 0; i < text.length() && out.length() < 300; i++) {
            char c = text.charAt(i);
            if (c == '$' && i + 1 < text.length() && text.charAt(i + 1) == '{') {
                out.append("$_");
            } else if (c < 0x20 || c == 0x7f) {
                out.append(' ');
            } else {
                out.append(c);
            }
        }
        if (text.length() > 300) out.append("...");
        return out.toString();
    }
}
