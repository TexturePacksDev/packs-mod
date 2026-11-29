package gg.texturepacks.mod.core.ui;

import gg.texturepacks.mod.core.auth.AuthService;

/**
 * Shared sign-in policy for pack actions across all Minecraft versions and loaders:
 * plain downloads & conversions work signed out; recolors, likes, and presence require sign-in.
 */
public final class InstallPolicy {
    private InstallPolicy() {
    }

    /** True when this install requires sign-in before requesting the file (recolors only). */
    public static boolean requiresSignIn(String color) {
        return color != null;
    }

    /** True when a 401 on an install should trigger a token refresh / sign-in retry. */
    public static boolean shouldRetryAuth(String color, AuthService.Phase phase) {
        return color != null || phase == AuthService.Phase.SIGNED_IN;
    }
}
