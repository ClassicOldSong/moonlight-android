package com.limelight.profiles;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Per-profile settings as a portable JSON file:
 * {"artemisProfileVersion":1,"name":"...","options":{"<pref key>": value, ...}}
 * JSON has no int/long/float/set distinction, so import coerces each value to the type
 * the same key has in the app's real preferences.
 * The first key marks the file as an Artemis profile; import rejects files without it.
 */
public final class ProfileJson {
    public static final int VERSION = 1;

    private ProfileJson() {}

    public static String export(String name, Map<String, ?> options) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("artemisProfileVersion", VERSION);
        root.put("name", name);
        root.put("options", new TreeMap<>(options));
        return new GsonBuilder().setPrettyPrinting().create().toJson(root);
    }

    public static final class Parsed {
        public final String name; // null if the file has none
        public final Map<String, Object> options;

        Parsed(String name, Map<String, Object> options) {
            this.name = name;
            this.options = options;
        }
    }

    /** Thrown when a file is not an Artemis file of the expected kind (as opposed to one with bad values). */
    public static final class WrongFileException extends IllegalArgumentException {
        public WrongFileException() {
            super("Not an Artemis file");
        }
    }

    /** Returns the file's JSON object if its marker key holds the expected version, else throws WrongFileException. */
    public static JsonObject root(String json, String marker, int version) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (root.get(marker).getAsInt() == version) {
                return root;
            }
        } catch (RuntimeException ignored) {
            // not JSON, not an object, or no usable marker
        }
        throw new WrongFileException();
    }

    /**
     * Parses a profile file. Throws WrongFileException if it is not a profile file, and another
     * exception if any value is invalid, so callers can apply the result only after the whole
     * file is known to be valid.
     *
     * @param typeHints the app's real preference values, used to restore each key's type
     */
    public static Parsed parse(String json, Map<String, ?> typeHints, PrefRules rules) {
        JsonObject root = root(json, "artemisProfileVersion", VERSION);
        String name = root.has("name") && root.get("name").isJsonPrimitive()
                ? root.get("name").getAsString() : null;
        return new Parsed(name, parseOptions(root.getAsJsonObject("options"), typeHints, rules));
    }

    /** Types and checks every option; null values are skipped. */
    public static Map<String, Object> parseOptions(JsonObject opts, Map<String, ?> typeHints, PrefRules rules) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : opts.entrySet()) {
            if (e.getValue().isJsonNull()) {
                continue;
            }
            Object value = typed(e.getValue(), typeHints.get(e.getKey()));
            rules.check(e.getKey(), value);
            out.put(e.getKey(), value);
        }
        return out;
    }

    /** The number as a long; throws for a fraction or out of range, which getAsInt() would silently cut. */
    public static long whole(JsonElement v, long min, long max) {
        try {
            long n = v.getAsBigDecimal().longValueExact();
            if (n < min || n > max) {
                throw new ArithmeticException();
            }
            return n;
        } catch (ArithmeticException | NumberFormatException e) {
            throw new IllegalArgumentException("Not a whole number in range: " + v);
        }
    }

    static Object typed(JsonElement v, Object like) {
        if (v.isJsonArray()) {
            if (like != null && !(like instanceof Set)) {
                throw new IllegalArgumentException("Unexpected list value: " + v);
            }
            Set<String> s = new HashSet<>();
            for (JsonElement x : (JsonArray) v) {
                s.add(x.getAsString());
            }
            return s;
        }
        JsonPrimitive p = v.getAsJsonPrimitive(); // throws for nested objects: not a pref value
        // A wrong type would import fine and then crash every later read of the preference
        if (like instanceof Set
                || (like instanceof String && !p.isString())
                || (like instanceof Boolean && !p.isBoolean())
                || (like instanceof Number && !p.isNumber())) {
            throw new IllegalArgumentException("Wrong value type: " + v);
        }
        if (like instanceof String) return p.getAsString();
        if (like instanceof Boolean) return p.getAsBoolean();
        if (like instanceof Long) return whole(p, Long.MIN_VALUE, Long.MAX_VALUE);
        if (like instanceof Float) return p.getAsFloat();
        if (like instanceof Integer) return (int) whole(p, Integer.MIN_VALUE, Integer.MAX_VALUE);
        // Key never set in this app's prefs: infer from the JSON value.
        if (p.isString()) return p.getAsString();
        if (p.isBoolean()) return p.getAsBoolean();
        double d = p.getAsDouble();
        if (d == Math.rint(d) && Math.abs(d) <= Integer.MAX_VALUE) return (int) d;
        return (float) d;
    }
}
