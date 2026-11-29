package gg.texturepacks.mod.core.platform;

import java.util.UUID;

/**
 * The signed-in Minecraft account, implemented by each Minecraft version on top of the game's own
 * session service. The access token never leaves this interface: {@link #joinServer} hands it to
 * Mojang's session server exactly like joining an online-mode server does.
 */
public interface MinecraftSession {
    /** Profile UUID of the current account, or null if the game has none. */
    UUID profileId();

    /** Current player name. */
    String name();

    /**
     * True when the account can prove ownership to Mojang (a Microsoft account with a real
     * access token). Offline and cracked sessions return false and stay browse-only.
     */
    boolean isOnlineAccount();

    /**
     * Calls Mojang's {@code join} endpoint with the given server id through the game's own session
     * service. Blocking; never call it on the render thread.
     *
     * @throws Exception when Mojang refuses (expired session, multiplayer disabled, offline)
     */
    void joinServer(String serverId) throws Exception;
}
