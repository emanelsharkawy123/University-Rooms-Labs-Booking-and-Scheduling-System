package com.unical.repository;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Encodes audit text as JSON accepted by the AuditLogs ISJSON constraints. */
final class AuditValueJsonSerializer {
    private static final Gson GSON = new Gson();

    private AuditValueJsonSerializer() {
    }

    static String serialize(String value) {
        if (value == null) return null;

        try {
            JsonElement parsed = JsonParser.parseString(value);
            if (parsed.isJsonObject() || parsed.isJsonArray()) return GSON.toJson(parsed);
        } catch (JsonParseException ignored) {
            // Existing audit producers supply human-readable text, not JSON.
        }

        JsonObject wrapped = new JsonObject();
        wrapped.addProperty("details", value);
        return GSON.toJson(wrapped);
    }
}
