package gg.texturepacks.mod.platform;

import gg.texturepacks.mod.core.platform.MinecraftSession;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;

import java.util.UUID;

/**
 * The game's signed-in account. {@link #joinServer} goes through the game's own session service,
 * the same call vanilla makes when joining an online-mode server, so the access token never
 * leaves Mojang's code path.
 */
public final class GameSession implements MinecraftSession {
    @Override
    public UUID profileId() {
        User user = Minecraft.getInstance().getUser();
        return user == null ? null : user.getProfileId();
    }

    @Override
    public String name() {
        User user = Minecraft.getInstance().getUser();
        return user == null ? "" : user.getName();
    }

    @Override
    public boolean isOnlineAccount() {
        User user = Minecraft.getInstance().getUser();
        if (user == null || user.getProfileId() == null || user.getProfileId().version() != 4) return false;
        String token = user.getAccessToken();
        // Microsoft sessions carry a JWT; offline and dev sessions carry a placeholder.
        if (token == null || token.length() < 40) return false;
        int dots = 0;
        for (int i = 0; i < token.length(); i++) {
            if (token.charAt(i) == '.') dots++;
        }
        return dots == 2;
    }

    @Override
    public void joinServer(String serverId) throws Exception {
        Minecraft mc = Minecraft.getInstance();
        User user = mc.getUser();
        //? if >=1.21.9 {
        mc.services().sessionService().joinServer(user.getProfileId(), user.getAccessToken(), serverId);
        //?} else {
        /*mc.getMinecraftSessionService().joinServer(user.getProfileId(), user.getAccessToken(), serverId);
        *///?}
    }
}
