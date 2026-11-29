package gg.texturepacks.mod.core.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonReader;

import java.io.StringReader;
import java.lang.reflect.Type;
import java.nio.charset.Charset;

/**
 * Gson helpers limited to the Gson 2.2.4 API (the oldest Gson any supported Minecraft ships).
 * No {@code JsonParser.parseString}, no records, no newer adapters.
 */
public final class Json {
    public static final Charset UTF8 = Charset.forName("UTF-8");
    public static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private Json() {
    }

    public static <T> T parse(byte[] body, Class<T> type) {
        return parse(new String(body, UTF8), type);
    }

    public static <T> T parse(String text, Class<T> type) {
        T value = GSON.fromJson(stripBom(text), type);
        if (value == null) throw new JsonParseException("empty JSON");
        return value;
    }

    @SuppressWarnings("unchecked")
    public static <T> T parse(String text, Type type) {
        T value = (T) GSON.fromJson(stripBom(text), type);
        if (value == null) throw new JsonParseException("empty JSON");
        return value;
    }

    /** Parses any JSON value leniently (comments, single quotes), as Minecraft does for pack.mcmeta. */
    public static JsonElement parseTreeLenient(String text) {
        JsonReader reader = new JsonReader(new StringReader(stripBom(text)));
        reader.setLenient(true);
        JsonElement element = GSON.fromJson(reader, JsonElement.class);
        if (element == null) throw new JsonParseException("empty JSON");
        return element;
    }

    /** Parses a JSON object, or returns null when the text is not one. */
    public static JsonObject parseObjectOrNull(String text) {
        try {
            JsonElement element = GSON.fromJson(stripBom(text), JsonElement.class);
            return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static byte[] toBytes(Object value) {
        return GSON.toJson(value).getBytes(UTF8);
    }

    public static String string(JsonObject object, String key) {
        if (object == null) return null;
        JsonElement e = object.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    public static Integer integer(JsonObject object, String key) {
        if (object == null) return null;
        JsonElement e = object.get(key);
        if (e == null || !e.isJsonPrimitive()) return null;
        JsonPrimitive p = e.getAsJsonPrimitive();
        try {
            if (p.isNumber()) return (int) p.getAsDouble();
            if (p.isString()) return (int) Double.parseDouble(p.getAsString().trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
        return null;
    }

    private static String stripBom(String text) {
        return text != null && !text.isEmpty() && text.charAt(0) == '﻿' ? text.substring(1) : text;
    }
}
