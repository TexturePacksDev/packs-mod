package gg.texturepacks.mod.core.api.dto;

import java.util.ArrayList;
import java.util.List;

/** Sign-in and account responses (API.md "Sign-in" and "Me"). */
public final class AuthDtos {
    public static final String SIGNED_IN = "signed-in";
    public static final String LINK_REQUIRED = "link-required";
    public static final String PENDING = "pending";
    public static final String EXPIRED = "expired";
    public static final String DENIED = "denied";

    private AuthDtos() {
    }

    /** Body of {@code POST /mod/v1/auth/challenge}. */
    public static class ChallengeRequest {
        public String uuid;
        public String name;
        public String installId;
        public Client client;
    }

    public static class Client {
        public String mc;
        public String loader;
        public String loaderVersion;
        public String mod;
        public String os;
    }

    public static class Challenge {
        public String challengeId;
        public String serverId;
        public int expiresIn;
    }

    /** Body of {@code POST /mod/v1/auth/verify}. */
    public static class VerifyRequest {
        public String challengeId;

        public VerifyRequest(String challengeId) {
            this.challengeId = challengeId;
        }
    }

    /** Answer of verify and of the link long poll. */
    public static class Result {
        public String state;
        public String token;
        public String expiresAt;
        public Me me;
        public Link link;

        public boolean isSignedIn() {
            return SIGNED_IN.equals(state) && token != null;
        }
    }

    public static class Link {
        public String code;
        public String url;
        public String expiresAt;
        public String pollToken;
    }

    /** {@code GET /mod/v1/me}. */
    public static class Me {
        public User user;
        public Minecraft minecraft;
        public Membership membership;
        public Limits limits;
        public PresenceSettings presence;

        public boolean isMember() {
            return membership != null && membership.active;
        }
    }

    public static class User {
        public String username;
        public String displayName;
        public List<String> badges = new ArrayList<String>();
        public String profileColor;
        public String head;
    }

    public static class Minecraft {
        public String uuid;
        public String name;
    }

    public static class Membership {
        public boolean active;
        public String until;
    }

    public static class Limits {
        public String resetsAt;
        public Usage packs;
        public Usage recolors;
        public Conversions conversions;
    }

    public static class Usage {
        public int used;
        public int limit;
    }

    public static class Conversions {
        public boolean unlimited = true;
    }

    /** {@code PUT /mod/v1/me/presence} body and answer. */
    public static class PresenceSettings {
        public boolean visible = true;
        public boolean sharePack = true;

        public PresenceSettings() {
        }

        public PresenceSettings(boolean visible, boolean sharePack) {
            this.visible = visible;
            this.sharePack = sharePack;
        }
    }

    /** {@code GET /mod/v1/me/packs/<slug>}. */
    public static class PackState {
        public boolean liked;
        public String downloadedAt;
    }
}
