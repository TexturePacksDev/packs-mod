package gg.texturepacks.mod.legacy.platform;

import gg.texturepacks.mod.core.platform.MainThread;
import net.minecraft.client.Minecraft;

/** Runs core callbacks on the client thread (at the start of the next frame from a worker). */
public final class LegacyMainThread implements MainThread {
    @Override
    public void execute(Runnable task) {
        Minecraft.getMinecraft().addScheduledTask(task);
    }
}
