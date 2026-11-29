package gg.texturepacks.mod.core.api.dto;

/**
 * A DTO that repairs itself after parsing. Gson keeps explicit JSON nulls ({@code "items": null}),
 * which would otherwise reach the render thread as null lists or "null" titles. The API client
 * calls {@link #normalize()} on every parsed answer, so screens can trust non-null fields.
 */
public interface Normalizable {
    void normalize();
}
