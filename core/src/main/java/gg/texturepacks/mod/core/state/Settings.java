package gg.texturepacks.mod.core.state;

import java.util.UUID;

/**
 * Player settings ({@code <gameDir>/packs/settings.json}). Public fields for Gson; defaults
 * apply to fields missing from older files. Reading fields from any thread is fine; change them
 * only through {@code PacksCore.editSettings(..)}, which locks against the background write.
 */
public class Settings {
    /** Random id of this install, sent as X-Packs-Install. Not tied to the player. */
    public String installId = UUID.randomUUID().toString();
    /** Show Packs icons on other players' name tags and in the tab list. */
    public boolean showIconsOnOthers = true;
    /** Share the pack I use with players who look at me. */
    public boolean sharePack = true;
    /** Show my Packs icon to others. */
    public boolean showMyIcon = true;
    /** The look-at card under the crosshair. */
    public boolean lookAtCard = true;
    public boolean reduceMotion = false;
    /** Hide link codes and account names on screen. */
    public boolean streamerMode = false;
    /** Keep older versions of a pack when updating (false replaces them after the reload). */
    public boolean keepOldVersions = false;
    /** Disk cache cap for images and lists, in MB. */
    public int cacheSizeMb = 256;
    /** Show the key hint on screens. */
    public boolean keybindHint = true;
    /** Joining a server with a saved pack profile switches to its packs (one reload). */
    public boolean autoSwitchProfiles = true;
    /**
     * Packs' own reloads keep the screen on show with a slim progress bar instead of vanilla's
     * loading screen (needs the optional hook; off in safe mode).
     */
    public boolean seamlessApply = true;
    /** The first start's key check ran (the Packs key is left unbound when another mod uses B). */
    public boolean keyChecked = false;
    /**
     * Pack files the player chose to apply although they make normally solid blocks see-through
     * (the warning is asked once per file).
     */
    public java.util.List<String> seeThroughAllowed = new java.util.ArrayList<String>();
    /** Latest mod version the player chose to skip being reminded about (empty when none). */
    public String skippedUpdateVersion = "";

    /** Fixes values a hand-edited file may have broken. */
    public Settings normalized() {
        normalize();
        return this;
    }

    /** Fixes broken values; returns true when something changed (the file must then be saved). */
    public boolean normalize() {
        boolean changed = false;
        if (!showMyIcon) {
            showMyIcon = true;
            changed = true;
        }
        if (installId == null || installId.length() < 8 || installId.length() > 64) {
            installId = UUID.randomUUID().toString();
            changed = true;
        }
        if (cacheSizeMb < 16) {
            cacheSizeMb = 16;
            changed = true;
        }
        if (cacheSizeMb > 4096) {
            cacheSizeMb = 4096;
            changed = true;
        }
        if (seeThroughAllowed == null) {
            seeThroughAllowed = new java.util.ArrayList<String>();
            changed = true;
        }
        while (seeThroughAllowed.size() > 200) {
            seeThroughAllowed.remove(0);
            changed = true;
        }
        if (skippedUpdateVersion == null || skippedUpdateVersion.length() > 64) {
            skippedUpdateVersion = "";
            changed = true;
        }
        return changed;
    }
}
