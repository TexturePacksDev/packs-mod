package gg.texturepacks.mod.legacy.platform;

import com.mojang.authlib.GameProfile;
import gg.texturepacks.mod.core.platform.MinecraftSession;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Session;

import java.util.UUID;

/**
 * The game's signed-in account. {@link #joinServer} goes through the game's own session service
 * ({@code Minecraft.func_152347_ac()}), the same call 1.7.10 makes when it joins an online-mode
 * server, so the access token never leaves Mojang's code path (API.md, Sign-in step 2). The join
 * id itself is computed by the core from the challenge id, never taken from the server.
 */
public final class LegacySession implements MinecraftSession {
    @Override
    public UUID profileId() {
        Session s = Minecraft.getMinecraft().getSession();
        if (s == null) return null;
        GameProfile p = s.func_148256_e();
        return p == null ? null : p.getId();
    }

    @Override
    public String name() {
        Session s = Minecraft.getMinecraft().getSession();
        return s == null ? "" : s.getUsername();
    }

    @Override
    public boolean isOnlineAccount() {
        Session s = Minecraft.getMinecraft().getSession();
        if (s == null) return false;
        UUID id = profileId();
        if (id == null || id.version() != 4) return false;
        String token = s.getToken();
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
        Minecraft mc = Minecraft.getMinecraft();
        Session s = mc.getSession();
        mc.func_152347_ac().joinServer(s.func_148256_e(), s.getToken(), serverId);
    }
}
