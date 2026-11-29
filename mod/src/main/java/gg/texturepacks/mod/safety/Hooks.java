package gg.texturepacks.mod.safety;

/**
 * Evidence that each optional mixin really runs: every handler counts its calls here (a merged
 * handler method proves nothing when a {@code require = 0} injector matched no target). The dev
 * smoke walk and the gametests report these counts.
 */
public final class Hooks {
    public static volatile long nameTagCalls;
    public static volatile long tabListCalls;
    public static volatile long repositoryCalls;

    private Hooks() {
    }

    /** True when the optional hooks must do nothing this session (safe mode). */
    public static boolean off() {
        return SafeMode.on();
    }

    public static String report() {
        return "name tag " + nameTagCalls + ", tab list " + tabListCalls + ", pack repository " + repositoryCalls
                + ", seamless apply " + gg.texturepacks.mod.apply.SeamlessReload.frames + " frames / " + gg.texturepacks.mod.apply.SeamlessReload.finished + " reloads"
                + (off() ? " (safe mode)" : "");
    }
}
