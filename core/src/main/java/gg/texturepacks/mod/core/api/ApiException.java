package gg.texturepacks.mod.core.api;

import com.google.gson.JsonObject;
import gg.texturepacks.mod.core.util.Json;

import java.io.IOException;

/**
 * A failed API call. {@link #code} is the server's {@code error} code (API.md) or one of the
 * client codes below. {@link #body} keeps the whole error object for route specific fields
 * ({@code limit}, {@code resetsAt}, {@code unlockable} ...).
 */
public class ApiException extends IOException {
    private static final long serialVersionUID = 1L;

    /** Network unreachable, DNS failure, timeout. */
    public static final String OFFLINE = "offline";
    /** A Cloudflare challenge or block page instead of JSON: show "Open in browser". */
    public static final String CLOUDFLARE = "cloudflare-challenge";
    /** Too many requests; see {@link #retryAfterSeconds}. */
    public static final String RATE_LIMITED = "rate-limited";
    /** The answer was not the JSON we expected. */
    public static final String BAD_RESPONSE = "bad-response";
    /** Generic HTTP failure without an error body. */
    public static final String HTTP = "http-error";
    /** Server codes are kebab-case words; anything else is not trusted (it reaches logs and keys). */
    private static final java.util.regex.Pattern CODE = java.util.regex.Pattern.compile("[a-z0-9-]{1,64}");

    public final int status;
    public final String code;
    public final int retryAfterSeconds;
    public final JsonObject body;

    public ApiException(int status, String code, String message, int retryAfterSeconds, JsonObject body, Throwable cause) {
        super(message == null ? code : message, cause);
        this.status = status;
        this.code = code == null ? HTTP : code;
        this.retryAfterSeconds = Math.max(0, retryAfterSeconds);
        this.body = body;
    }

    public static ApiException offline(IOException cause) {
        return new ApiException(0, OFFLINE, "No connection", 0, null, cause);
    }

    public static ApiException cloudflare(int status) {
        return new ApiException(status, CLOUDFLARE, "Blocked by a browser check", 0, null, null);
    }

    public static ApiException rateLimited(int retryAfterSeconds) {
        return new ApiException(429, RATE_LIMITED, "Too many requests", retryAfterSeconds, null, null);
    }

    public static ApiException badResponse(int status, Throwable cause) {
        return new ApiException(status, BAD_RESPONSE, "Unexpected answer", 0, null, cause);
    }

    /** Builds the exception for an error status, reading the JSON error body when there is one. */
    public static ApiException fromResponse(int status, byte[] responseBody, int retryAfterHeader) {
        JsonObject object = responseBody == null ? null : Json.parseObjectOrNull(new String(responseBody, Json.UTF8));
        String code = Json.string(object, "error");
        String message = Json.string(object, "message");
        Integer retry = Json.integer(object, "retryAfterSeconds");
        int retryAfter = retry != null ? retry : retryAfterHeader;
        // Only plain codes are kept: the code is logged (log4j on 1.8.9) and compared, never shown.
        if (code != null && !CODE.matcher(code).matches()) code = null;
        if (code == null) code = status == 429 ? RATE_LIMITED : HTTP;
        return new ApiException(status, code, message, retryAfter, object, null);
    }

    public boolean isOffline() {
        return OFFLINE.equals(code);
    }

    public boolean isCloudflare() {
        return CLOUDFLARE.equals(code);
    }

    public boolean isUnauthorized() {
        return status == 401;
    }

    public boolean isRateLimited() {
        return status == 429;
    }

    /** Integer field of the error body, or the fallback. */
    public int intField(String key, int fallback) {
        Integer v = Json.integer(body, key);
        return v == null ? fallback : v;
    }

    /** String field of the error body, or null. */
    public String stringField(String key) {
        return Json.string(body, key);
    }
}
