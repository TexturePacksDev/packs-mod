package gg.texturepacks.mod.gui.tex;

import gg.texturepacks.mod.PacksClient;
import gg.texturepacks.mod.core.PacksCore;
import gg.texturepacks.mod.core.api.ApiClient;
import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.api.dto.Catalog;
import gg.texturepacks.mod.core.api.dto.ModCard;
import gg.texturepacks.mod.core.cache.JsonCache;
import gg.texturepacks.mod.core.tasks.PacksExecutors;
import gg.texturepacks.mod.gui.Ui;
import gg.texturepacks.mod.gui.compat.Gfx;
import net.minecraft.client.Minecraft;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Sharp card pictures. A card's {@code thumb} is a 320x180 file, blurry once a card is drawn
 * wider than that on screen. The same picture is the pack's first screenshot, which the pack
 * details offer at 480, 960 and 1280 px. A visible card draws its thumb at once, asks for its
 * details (disk cache first, a few requests at a time), then draws the 480 px screenshot (960 px
 * when the card is wider than 480 real pixels) as soon as it is uploaded. The details are the
 * same the pack page needs, so opening a pack from a card is instant too.
 */
public final class CardArt {
    /** Pictures do not change: a stored copy of the details is good enough for a day. */
    private static final long MAX_AGE_MS = 24L * 60L * 60L * 1000L;
    /** Detail loads at the same time, so the home and search requests never wait behind them. */
    private static final int MAX_IN_FLIGHT = 2;

    private static final Map<String, String> PATHS = new HashMap<String, String>();
    private static final Set<String> REQUESTED = new HashSet<String>();
    private static int inFlight;
    private static int pathFormat = Integer.MIN_VALUE;

    private CardArt() {
    }

    /** Draws a card picture into the box: sharp screenshot when ready, else the thumb (or its placeholders). */
    public static void draw(Gfx g, ModCard card, int x, int y, int w, int h, long nowMs) {
        String sharp = sharpUrl(card, w);
        if (sharp == null) {
            want(card);
        } else {
            Textures.Tex tex = Textures.get().get(sharp, PacksExecutors.PRIORITY_VISIBLE, true);
            if (tex != null && tex.ready()) {
                // Fade the sharp copy in over the thumb, so nothing blinks.
                if (tex.alpha(nowMs, Ui.reduceMotion()) < 1f) {
                    Ui.picture(g, card.thumb, card.icon, PacksExecutors.PRIORITY_VISIBLE, x, y, w, h, nowMs);
                }
                Ui.cover(g, tex, x, y, w, h, nowMs);
                return;
            }
        }
        Ui.picture(g, card.thumb, card.icon, PacksExecutors.PRIORITY_VISIBLE, x, y, w, h, nowMs);
    }

    /** The first screenshot's URL sized for a box {@code w} GUI px wide, or null while the details are unknown. */
    public static String sharpUrl(ModCard card, int w) {
        PacksCore core = PacksClient.coreOrNull();
        if (core == null || card == null || card.thumb == null) return null;
        String path = path(core, card);
        if (path == null) return null;
        Catalog.Detail detail = core.json().peek(path, Catalog.Detail.class);
        if (detail == null || detail.screenshots.isEmpty()) return null;
        Catalog.Screenshot shot = detail.screenshots.get(0);
        if (shot == null) return null;
        double px = w * guiScale();
        if (px > 480 && shot.w960 != null) return shot.w960;
        return shot.small();
    }

    /** Asks for a card's details once per session, at most {@link #MAX_IN_FLIGHT} at a time. */
    public static void want(ModCard card) {
        if (card == null || card.thumb == null || inFlight >= MAX_IN_FLIGHT) return;
        final PacksCore core = PacksClient.coreOrNull();
        if (core == null) return;
        String path = path(core, card);
        if (path == null || !REQUESTED.add(card.slug)) return;
        if (core.json().peek(path, Catalog.Detail.class) != null) return;
        inFlight++;
        core.json().load(path, Catalog.Detail.class, MAX_AGE_MS, new JsonCache.Listener<Catalog.Detail>() {
            private boolean done;

            @Override
            public void onData(Catalog.Detail data, boolean fresh) {
                finish();
            }

            @Override
            public void onError(ApiException error, boolean hasData) {
                finish();
            }

            private void finish() {
                if (done) return;
                done = true;
                Minecraft.getInstance().execute(() -> inFlight = Math.max(0, inFlight - 1));
            }
        });
    }

    private static String path(PacksCore core, ModCard card) {
        if (card.slug == null || !ModCard.isValidSlug(card.slug)) return null;
        int fmt = core.game().packFormat();
        if (fmt != pathFormat) {
            PATHS.clear();
            pathFormat = fmt;
        }
        String path = PATHS.get(card.slug);
        if (path == null) {
            path = ApiClient.packPath(card.slug, fmt);
            PATHS.put(card.slug, path);
        }
        return path;
    }

    private static double guiScale() {
        Minecraft mc = Minecraft.getInstance();
        return mc == null ? 2.0 : Math.max(1.0, mc.getWindow().getGuiScale());
    }
}
