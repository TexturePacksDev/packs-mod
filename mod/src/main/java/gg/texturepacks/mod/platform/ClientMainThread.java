package gg.texturepacks.mod.platform;

import gg.texturepacks.mod.core.platform.MainThread;
import net.minecraft.client.Minecraft;

/** Runs core callbacks on the client thread. */
public final class ClientMainThread implements MainThread {
    @Override
    public void execute(Runnable task) {
        Minecraft.getInstance().execute(task);
    }
}
