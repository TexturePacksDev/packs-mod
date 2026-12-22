package gg.texturepacks.mod.ornithe.get;

import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.InstallDtos;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.util.Log;
import gg.texturepacks.mod.ornithe.OrnitheClient;
import net.minecraft.client.Minecraft;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

/** Pre-warms pack conversion/recolor files on the server before Get is clicked. */
public final class Prepare {
    static final long AGAIN_MS = 60000L;
    static final int PER_MINUTE = 12;

    private static final Map<String, Long> ASKED = new LinkedHashMap<String, Long>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > 256;
        }
    };
    private static final Set<String> READY = Collections.newSetFromMap(new LinkedHashMap<String, Boolean>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > 256;
        }
    });
    private static final ArrayDeque<Long> RECENT = new ArrayDeque<Long>();
    private static int sent;

    private Prepare() {
    }

    private static String key(String slug, String color) {
        return color == null ? slug : slug + "|" + color.toLowerCase(Locale.ROOT);
    }

    public static int sent() {
        return sent;
    }

    public static void markReady(String slug, String color) {
        if (ModCard.isValidSlug(slug)) READY.add(key(slug, color));
    }

    public static void ask(String slug, final String color) {
        final PacksCore core = OrnitheClient.coreOrNull();
        if (core == null || !ModCard.isValidSlug(slug)) return;
        if (!core.config().features.install) return;
        if (color != null && !core.config().features.recolor) return;
        final String key = key(slug, color);
        if (READY.contains(key)) return;
        long now = System.currentTimeMillis();
        Long last = ASKED.get(key);
        if (last != null && now - last < AGAIN_MS) return;
        while (!RECENT.isEmpty() && now - RECENT.peekFirst() > 60000L) RECENT.removeFirst();
        if (RECENT.size() >= PER_MINUTE) return;
        RECENT.addLast(now);
        ASKED.put(key, now);
        sent++;
        final String packSlug = slug;
        final int fmt = core.game().packFormat();
        core.executors().api(new Callable<Void>() {
            @Override
            public Void call() {
                try {
                    InstallDtos.Prepare answer = core.api().prepare(packSlug, fmt, color);
                    if ("ready".equals(answer.state)) {
                        Minecraft.getInstance().executeTask(new Runnable() {
                            @Override
                            public void run() {
                                READY.add(key);
                            }
                        });
                    }
                } catch (ApiException e) {
                    Log.debug("prepare failed: " + e.code);
                }
                return null;
            }
        });
    }
}
