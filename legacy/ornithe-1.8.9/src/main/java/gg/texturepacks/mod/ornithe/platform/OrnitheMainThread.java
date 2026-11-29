package gg.texturepacks.mod.ornithe.platform;

import gg.texturepacks.mod.core.platform.MainThread;
import net.minecraft.client.Minecraft;

/** Posts tasks to Minecraft 1.8.9's client thread. */
public final class OrnitheMainThread implements MainThread {
    @Override
    public void execute(Runnable task) {
        Minecraft.getInstance().executeTask(task);
    }
}
