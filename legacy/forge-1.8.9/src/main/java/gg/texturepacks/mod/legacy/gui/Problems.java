package gg.texturepacks.mod.legacy.gui;

import gg.texturepacks.mod.core.api.ApiException;
import gg.texturepacks.mod.core.auth.Iso;
import gg.texturepacks.mod.legacy.get.GetFlow;
import net.minecraft.client.gui.GuiScreen;

import java.util.ArrayList;
import java.util.List;

/** What a Get error means for the player: a red line, quiet details, at most one action (as on modern). */
public final class Problems {
    private Problems() {
    }

    public static final class Problem {
        public final String message;
        public final int color;
        public final List<String> details = new ArrayList<String>(2);
        public String action;
        String kind = "";
        long resetsAt;
        /** The line under the message that counts down to {@link #resetsAt} ("Resets in 6 h"). */
        String resetsKey = "packs.limits.resets";
        private long resetsMinute = -1;
        private String resetsLine;

        Problem(String message, int color) {
            this.message = message;
            this.color = color;
        }

        /** "Resets in 6 h", rebuilt when the minute changes; null when this is not a cap. */
        public String resetsLine() {
            if (resetsAt <= 0) return null;
            long now = System.currentTimeMillis();
            long minute = now / 60000L;
            if (minute != resetsMinute || resetsLine == null) {
                resetsMinute = minute;
                resetsLine = Ui.tr(resetsKey, duration(resetsAt - now));
            }
            return resetsLine;
        }

        public Runnable run(final GuiScreen screen, final GetFlow flow) {
            if ("enthusiasts".equals(kind)) {
                return new Runnable() {
                    @Override
                    public void run() {
                        Links.confirm(screen, Ui.enthusiastsLink());
                    }
                };
            }
            if ("unlock".equals(kind)) {
                // Members unlock a private pack with their weekly pick on the pack's page.
                return new Runnable() {
                    @Override
                    public void run() {
                        Links.confirm(screen, Ui.packPage(flow.card.slug));
                    }
                };
            }
            if ("browser".equals(kind)) {
                return new Runnable() {
                    @Override
                    public void run() {
                        Links.confirm(screen, Ui.packPage(flow.card.slug));
                    }
                };
            }
            if ("retry".equals(kind)) {
                return new Runnable() {
                    @Override
                    public void run() {
                        flow.reset();
                        flow.start();
                    }
                };
            }
            return null;
        }
    }

    /** "6 h" or "12 min". */
    public static String duration(long ms) {
        long minutes = Math.max(1, ms / 60000L);
        if (minutes >= 48 * 60) return Ui.tr("packs.time.days", (minutes + 12 * 60) / (24 * 60));
        if (minutes >= 60) return Ui.tr("packs.time.hours", (minutes + 30) / 60);
        return Ui.tr("packs.time.minutes", minutes);
    }

    private static Problem error(String key, Object... args) {
        return new Problem(Ui.tr(key, args), Ui.RED);
    }

    public static Problem of(String code, ApiException api) {
        String c = code == null ? "" : code;
        Problem p;
        if (GetFlow.OFFLINE_ACCOUNT.equals(c)) {
            p = new Problem(Ui.tr("packs.get.offline_account"), Ui.GREY);
        } else if ("daily-packs".equals(c) || "daily-recolors".equals(c) || "custom-colors".equals(c)) {
            int limit = api == null ? 0 : api.intField("limit", 0);
            p = error(c.equals("daily-packs") ? "packs.get.cap.packs" : "packs.get.cap.recolors", limit);
            p.resetsAt = api == null ? 0 : Iso.parseMillis(api.stringField("resetsAt"), 0);
            p.kind = "quota";
            boolean member = flag(api, "member");
            int memberLimit = api == null ? 0 : api.intField("memberLimit", 0);
            if (!member && memberLimit > 0) {
                p.details.add(Ui.tr(c.equals("daily-packs") ? "packs.get.cap.members" : "packs.get.cap.members_recolors", memberLimit));
                p.action = Ui.tr("packs.enthusiasts.get");
                p.kind = "enthusiasts";
            }
        } else if ("enthusiasts-only".equals(c)) {
            if (flag(api, "member")) {
                // A Pack Enthusiast who has not unlocked this private pack: never "Get Pack
                // Enthusiasts". With a pick free, unlock it on the pack's page; else when the next
                // weekly pick opens (nextPickAt), counting down like a cap's reset.
                long nextPick = api == null ? 0 : Iso.parseMillis(api.stringField("nextPickAt"), 0);
                if (flag(api, "unlockable") || nextPick <= System.currentTimeMillis()) {
                    p = new Problem(Ui.tr("packs.get.enthusiasts_unlock"), Ui.GOLD);
                    p.action = Ui.tr("packs.action.unlock");
                    p.kind = "unlock";
                } else {
                    p = new Problem(Ui.tr("packs.get.enthusiasts_only"), Ui.GOLD);
                    p.resetsAt = nextPick;
                    p.resetsKey = "packs.get.enthusiasts_next_pick";
                    p.kind = "pick-wait";
                }
            } else {
                p = error("packs.get.enthusiasts_only");
                p.action = Ui.tr("packs.enthusiasts.get");
                p.kind = "enthusiasts";
            }
        } else if ("exclusive".equals(c)) {
            p = error("packs.get.exclusive");
        } else if ("not-found".equals(c)) {
            p = error("packs.get.not_found");
        } else if ("being-checked".equals(c)) {
            p = error("packs.get.being_checked");
        } else if (GetFlow.DISABLED.equals(c) || "disabled".equals(c)) {
            p = error("packs.get.disabled");
        } else if ("sign-in-required".equals(c)) {
            p = error("packs.get.sign_in_needed");
        } else if (GetFlow.TEXTURES_FAILED.equals(c)) {
            p = error("packs.get.textures_failed");
        } else if ("convert-failed".equals(c) || GetFlow.NOT_A_PACK.equals(c) || "cloudflare-challenge".equals(c)) {
            p = error("convert-failed".equals(c) ? "packs.get.convert_failed" : GetFlow.NOT_A_PACK.equals(c) ? "packs.get.not_a_pack" : "packs.error.cloudflare");
            p.action = Ui.tr("packs.action.open_browser");
            p.kind = "browser";
        } else if ("offline".equals(c)) {
            p = error("packs.error.offline");
        } else if ("rate-limited".equals(c) || "busy".equals(c) || "unavailable".equals(c)) {
            p = error("packs.error.rate_limited");
        } else if ("not-verified".equals(c) || "mojang-join-failed".equals(c)) {
            p = error("packs.get.not_verified");
        } else if ("mojang-unavailable".equals(c)) {
            p = error("packs.get.mojang_down");
        } else if ("link-expired".equals(c)) {
            p = error("packs.link.expired");
        } else if ("link-denied".equals(c)) {
            p = error("packs.link.denied");
        } else if ("verify-failed".equals(c)) {
            p = error("packs.get.damaged");
        } else if ("disk".equals(c)) {
            p = error("packs.get.disk");
        } else if ("timeout".equals(c)) {
            p = error("packs.get.timeout");
        } else {
            p = error("packs.error.generic");
        }
        if (p.action == null && !"quota".equals(p.kind) && !"pick-wait".equals(p.kind) && !GetFlow.OFFLINE_ACCOUNT.equals(c) && !"exclusive".equals(c)
                && !"not-found".equals(c) && !"being-checked".equals(c) && !GetFlow.DISABLED.equals(c) && !"disabled".equals(c)) {
            p.action = Ui.tr("packs.action.retry");
            p.kind = "retry";
        }
        return p;
    }

    /** A true/false field of the error body (false when missing or not a boolean). */
    private static boolean flag(ApiException api, String key) {
        if (api == null || api.body == null || !api.body.has(key) || !api.body.get(key).isJsonPrimitive()) return false;
        try {
            return api.body.get(key).getAsBoolean();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** One line for a failed list load. */
    public static String list(ApiException e) {
        if (e.isOffline()) return Ui.tr("packs.error.offline");
        if (e.isCloudflare()) return Ui.tr("packs.error.cloudflare");
        if (e.isRateLimited()) return Ui.tr("packs.error.rate_limited");
        return Ui.tr("packs.error.generic");
    }
}
