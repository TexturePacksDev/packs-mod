package gg.texturepacks.mod.ornithe.platform;

import com.mojang.authlib.GameProfile;
import gg.texturepacks.mod.core.platform.MinecraftSession;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Session;

import java.util.UUID;

/**
 * The game's signed-in account. {@link #joinServer} goes through the game's own session service
 * so the access token never leaves Mojang's code path.
 */
public final class OrnitheSession implements MinecraftSession {
    @Override
    public UUID profileId() {
        Session s = Minecraft.getInstance().getSession();
        if (s == null) return null;
        GameProfile p = s.getProfile();
        return p == null ? null : p.getId();
    }

    @Override
    public String name() {
        Session s = Minecraft.getInstance().getSession();
        return s == null ? "" : s.getUsername();
    }

    @Override
    public boolean isOnlineAccount() {
        Session s = Minecraft.getInstance().getSession();
        if (s == null) return false;
        UUID id = profileId();
        if (id == null || id.version() != 4) return false;
        String token = s.getAccessToken();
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
        Session s = mc.getSession();
        mc.getSessionService().joinServer(s.getProfile(), s.getAccessToken(), serverId);
    }
}
