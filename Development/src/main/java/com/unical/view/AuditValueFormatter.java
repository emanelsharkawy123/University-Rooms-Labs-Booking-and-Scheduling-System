package com.unical.view;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Converts the stored audit value formats into readable fields without discarding raw data. */
final class AuditValueFormatter {
    private static final Pattern FIELD_NAME = Pattern.compile("[\\p{L}_][\\p{L}\\p{N}_. -]*");

    private AuditValueFormatter() { }

    static Parsed parse(String value) {
        if (value == null) return new Parsed(false, List.of(), null, false);
        if (value.isBlank()) return new Parsed(true, List.of(), value, false);

        String trimmed = value.stripLeading();
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            try {
                JsonElement json = JsonParser.parseString(value);
                if (json.isJsonObject() && json.getAsJsonObject().size() == 1
                        && json.getAsJsonObject().has("details")) {
                    JsonElement details = json.getAsJsonObject().get("details");
                    if (details.isJsonPrimitive() && details.getAsJsonPrimitive().isString()) {
                        return parseLegacy(details.getAsString());
                    }
                    List<Field> wrappedFields = new ArrayList<>();
                    flatten(details, "details", wrappedFields);
                    if (!wrappedFields.isEmpty()) return new Parsed(true, wrappedFields, null, false);
                    return new Parsed(true, List.of(), details.toString(), false);
                }
                List<Field> fields = new ArrayList<>();
                flatten(json, "", fields);
                if (!fields.isEmpty()) return new Parsed(true, fields, null, false);
                return new Parsed(true, List.of(), json.toString(), false);
            } catch (JsonParseException | IllegalStateException malformed) {
                return new Parsed(true, List.of(), value, true);
            }
        }
        return parseLegacy(value);
    }

    static String summary(String value) {
        Parsed parsed = parse(value);
        if (!parsed.fields().isEmpty()) {
            return parsed.fields().stream().map(field -> field.name() + " = " + display(field.value()))
                    .reduce((first, next) -> first + "; " + next).orElse("");
        }
        return displayRaw(parsed);
    }

    static String display(String value) {
        return value.isEmpty() ? "(empty string)"
                : value.isBlank() ? "(whitespace-only string)" : value;
    }

    static String displayRaw(Parsed parsed) {
        if (!parsed.present()) return "";
        if (parsed.raw() == null || parsed.raw().isEmpty()) return "(empty string)";
        if (parsed.raw().isBlank()) return "(whitespace-only string)";
        return parsed.raw();
    }

    private static Parsed parseLegacy(String value) {
        if (value.isBlank()) return new Parsed(true, List.of(), value, false);
        String[] parts = value.split(";", -1);
        List<Field> fields = new ArrayList<>(parts.length);
        for (String part : parts) {
            int separator = part.indexOf('=');
            if (separator <= 0) return new Parsed(true, List.of(), value, false);
            String name = part.substring(0, separator).trim();
            if (!FIELD_NAME.matcher(name).matches()) return new Parsed(true, List.of(), value, false);
            fields.add(new Field(name, part.substring(separator + 1)));
        }
        return new Parsed(true, fields, null, false);
    }

    private static void flatten(JsonElement element, String path, List<Field> fields) {
        if (element == null || element.isJsonNull()) {
            if (!path.isEmpty()) fields.add(new Field(path, "null"));
            return;
        }
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            if (object.isEmpty()) {
                if (!path.isEmpty()) fields.add(new Field(path, "{}"));
                return;
            }
            for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
                String childPath = path.isEmpty() ? entry.getKey() : path + "." + entry.getKey();
                flatten(entry.getValue(), childPath, fields);
            }
            return;
        }
        if (element.isJsonArray()) {
            if (element.getAsJsonArray().isEmpty()) {
                if (!path.isEmpty()) fields.add(new Field(path, "[]"));
                return;
            }
            for (int i = 0; i < element.getAsJsonArray().size(); i++) {
                flatten(element.getAsJsonArray().get(i), path + "[" + i + "]", fields);
            }
            return;
        }
        fields.add(new Field(path.isEmpty() ? "Value" : path,
                element.getAsJsonPrimitive().isString()
                        ? element.getAsString() : element.getAsJsonPrimitive().toString()));
    }

    record Field(String name, String value) { }

    record Parsed(boolean present, List<Field> fields, String raw, boolean malformedJson) {
        Parsed {
            fields = List.copyOf(fields);
        }
    }
}
