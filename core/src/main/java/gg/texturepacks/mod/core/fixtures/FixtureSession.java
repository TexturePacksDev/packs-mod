package gg.texturepacks.mod.core.fixtures;

import gg.texturepacks.mod.core.platform.MinecraftSession;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * The Minecraft account in fixture mode. The dev client's session is offline, so a real Mojang
 * join can never succeed there; this session takes the player's name and id from the game and
 * pretends to be online when {@code -Dpacks.fixtures.account} names a fixture account
 * ({@code member}, {@code free}, {@code capped}, {@code link}, {@code refused},
 * {@code multiplayer-off}, {@code banned}). Without the
 * property, or with {@code offline}, it is offline like the dev session, which shows the
 * browse-only path. {@code joinServer} never touches the network.
 */
public final class FixtureSession implements MinecraftSession {
    public static final String ACCOUNT_PROPERTY = "packs.fixtures.account";

    private final MinecraftSession game;
    private final List<String> joins = Collections.synchronizedList(new ArrayList<String>());

    public FixtureSession(MinecraftSession game) {
        this.game = game;
    }

    /** The fixture account in use right now ("offline" when none). Read on every call, so tests can switch. */
    public static String account() {
        String a = System.getProperty(ACCOUNT_PROPERTY);
        return a == null || a.trim().isEmpty() ? "offline" : a.trim();
    }

    @Override
    public UUID profileId() {
        UUID id = game == null ? null : game.profileId();
        return id != null ? id : UUID.fromString("5f1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f00");
    }

    @Override
    public String name() {
        String n = game == null ? null : game.name();
        return n == null || n.isEmpty() ? "PacksDev" : n;
    }

    @Override
    public boolean isOnlineAccount() {
        return !"offline".equals(account());
    }

    @Override
    public void joinServer(String serverId) throws Exception {
        if ("refused".equals(account())) throw new Exception("InvalidCredentials (fixture)");
        // Named like authlib's own refusals (the core matches them by class name).
        if ("multiplayer-off".equals(account())) throw new InsufficientPrivilegesException();
        if ("banned".equals(account())) throw new UserBannedException();
        joins.add(serverId);
    }

    /** Stands in for authlib's refusal when multiplayer is off in the Xbox settings. */
    static final class InsufficientPrivilegesException extends Exception {
        private static final long serialVersionUID = 1L;

        InsufficientPrivilegesException() {
            super("Multiplayer is disabled (fixture)");
        }
    }

    /** Stands in for authlib's refusal for an account banned from online play. */
    static final class UserBannedException extends Exception {
        private static final long serialVersionUID = 1L;

        UserBannedException() {
            super("Banned from online play (fixture)");
        }
    }

    /** Join ids this session was asked to join (tests). */
    public List<String> joins() {
        return new ArrayList<String>(joins);
    }
}
