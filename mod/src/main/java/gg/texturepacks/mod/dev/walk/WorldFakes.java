package gg.texturepacks.mod.dev.walk;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.Entity;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * The fixture players of {@code fixtures/presence.json} in front of the local player and in the tab
 * list (the Players tab lists them). Development only.
 */
final class WorldFakes {
    private static final UUID ENTHUSIAST = UUID.fromString("0a1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f11");
    private static final UUID MEMBER = UUID.fromString("0b1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f12");
    private static final UUID QUIET = UUID.fromString("0c1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f13");
    private static final UUID STRANGER = UUID.fromString("0d1d6a52-6a9b-4c43-9a1e-1c9b2d7e8f14");

    private WorldFakes() {
    }

    static void addPlayers(Minecraft mc) {
        var me = mc.player;
        double x = Math.floor(me.getX()) + 0.5;
        double y = me.getY();
        double z = Math.floor(me.getZ()) + 0.5;
        snap(me, x, y, z, 0f, 0f);
        Object[][] fakes = {
                {QUIET, "Kofi", -3.0},
                {MEMBER, "Mirela", -1.5},
                {ENTHUSIAST, "Tenzing", 0.0},
                {STRANGER, "Inge", 1.5},
        };
        ClientPacketListener connection = mc.getConnection();
        int id = 920_000;
        for (Object[] f : fakes) {
            GameProfile profile = new GameProfile((UUID) f[0], (String) f[1]);
            RemotePlayer p = new RemotePlayer(mc.level, profile);
            p.setId(id++);
            snap(p, x - (double) f[2], y, z + 8.0, 180f, 0f);
            p.setYHeadRot(180f);
            mc.level.addEntity(p);
            addTabEntry(connection, profile, (UUID) f[0]);
        }
    }

    private static void snap(Entity e, double x, double y, double z, float yRot, float xRot) {
        //? if >=1.21.5 {
        e.snapTo(x, y, z, yRot, xRot);
        //?} else {
        /*e.moveTo(x, y, z, yRot, xRot);
        *///?}
    }

    @SuppressWarnings("unchecked")
    private static void addTabEntry(ClientPacketListener connection, GameProfile profile, UUID id) {
        try {
            PlayerInfo info = new PlayerInfo(profile, false);
            Field map = ClientPacketListener.class.getDeclaredField("playerInfoMap");
            map.setAccessible(true);
            ((Map<UUID, PlayerInfo>) map.get(connection)).put(id, info);
            Field listed = ClientPacketListener.class.getDeclaredField("listedPlayers");
            listed.setAccessible(true);
            ((Collection<PlayerInfo>) listed.get(connection)).add(info);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("could not add a tab list entry", e);
        }
    }
}
