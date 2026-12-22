package gg.texturepacks.mod.get;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.InstallDtos;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.util.Log;
import net.minecraft.client.Minecraft;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Asks the server to have a file ready before the player clicks Get ({@code POST /prepare}, never
 * costs the cap): when a pack page opens, after a 300 ms rest on Get, and in the Recolor popup
 * once a colour has been on screen for 300 ms. Debounced, because the server allows 30 a minute
 * and 100 a day: the same pack and colour is asked at most once a minute and never again once
 * the server said ready, and this game asks at most {@link #PER_MINUTE} times a minute in all.
 * Main thread.
 */
public final class Prepare {
    static final long AGAIN_MS = 60_000L;
    static final int PER_MINUTE = 12;

    /** Last ask per pack and colour, the 256 used last. */
    private static final Map<String, Long> ASKED = new java.util.LinkedHashMap<String, Long>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > 256;
        }
    };
    /** Packs and colours the server said are ready, the 256 used last. */
    private static final Set<String> READY = java.util.Collections.newSetFromMap(new java.util.LinkedHashMap<String, Boolean>(16, 0.75f, true) {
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

    /** True once the server said this pack (and colour) is ready for our version. */
    public static boolean isReady(String slug, String color) {
        return READY.contains(key(slug, color));
    }

    /** Records that the server already reported this pack (and colour) ready (for example from pack detail). */
    public static void markReady(String slug, String color) {
        if (ModCard.isValidSlug(slug)) READY.add(key(slug, color));
    }

    /** Requests sent this session (tests). */
    public static int sent() {
        return sent;
    }

    /** Asks for the file of a pack (and colour, or null) in this game's format, unless debounced. */
    public static void ask(String slug, final String color) {
        final PacksCore core = PacksClient.coreOrNull();
        if (core == null || !ModCard.isValidSlug(slug)) return;
        if (!core.config().features.install) return;
        if (color != null && !core.config().features.recolor) return;
        final String key = key(slug, color);
        if (READY.contains(key)) return;
        long now = System.currentTimeMillis();
        Long last = ASKED.get(key);
        if (last != null && now - last < AGAIN_MS) return;
        while (!RECENT.isEmpty() && now - RECENT.peekFirst() > 60_000L) RECENT.removeFirst();
        if (RECENT.size() >= PER_MINUTE) return;
        RECENT.addLast(now);
        ASKED.put(key, now);
        sent++;
        final String packSlug = slug;
        final int fmt = core.game().packFormat();
        core.executors().api(() -> {
            try {
                InstallDtos.Prepare answer = core.api().prepare(packSlug, fmt, color);
                if ("ready".equals(answer.state)) Minecraft.getInstance().execute(() -> READY.add(key));
            } catch (ApiException e) {
                Log.debug("prepare failed: " + e.code);
            }
            return null;
        });
    }
}
