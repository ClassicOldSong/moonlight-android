package com.limelight.backup;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.limelight.AppView;
import com.limelight.GameMenu;
import com.limelight.R;
import com.limelight.binding.input.virtual_controller.GamepadLayouts;
import com.limelight.binding.input.virtual_controller.VirtualControllerConfigurationLoader;
import com.limelight.profiles.PrefRules;
import com.limelight.profiles.ProfileJson;
import com.limelight.profiles.ProfilesManager;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Whole-app settings backup: global settings, on-screen gamepad layout, keyboard layouts, special keys,
 * hidden apps and all profiles. Paired PCs, the pairing cert/key, the client unique id and
 * device caches (GlPreferences, DecoderTombstone) are deliberately left out.
 */
public final class SettingsBackup {
    static final String VERSION_KEY = "artemisBackupVersion";
    static final int VERSION = 1;

    private SettingsBackup() {}

    static List<String> prefFiles(Context c) {
        List<String> names = new ArrayList<>(Arrays.asList(
                c.getPackageName() + "_preferences",
                VirtualControllerConfigurationLoader.OSC_PREFERENCE,
                GameMenu.PREF_NAME,
                AppView.HIDDEN_APPS_PREF_FILENAME));
        names.addAll(Arrays.asList(c.getResources().getStringArray(R.array.keyboard_axi_values)));
        names.add(GamepadLayouts.INDEX);
        for (String layout : GamepadLayouts.list(c).keySet()) {
            if (GamepadLayouts.isLayoutFile(layout)) names.add(layout);
        }
        return names;
    }

    private static File profilesFile(Context c) {
        return new File(new File(c.getFilesDir(), "profiles"), "profiles.json");
    }

    public static String export(Context c) throws IOException {
        Gson gson = new Gson();
        JsonObject prefs = new JsonObject();
        for (String name : prefFiles(c)) {
            JsonObject file = new JsonObject();
            for (Map.Entry<String, ?> e : c.getSharedPreferences(name, Context.MODE_PRIVATE).getAll().entrySet()) {
                Object v = e.getValue();
                JsonObject tv = new JsonObject();
                tv.addProperty("t", typeOf(v));
                tv.add("v", gson.toJsonTree(v));
                file.add(e.getKey(), tv);
            }
            prefs.add(name, file);
        }
        JsonObject root = new JsonObject();
        root.addProperty(VERSION_KEY, VERSION);
        root.add("prefs", prefs);
        File pf = profilesFile(c);
        root.add("profiles", pf.exists()
                ? readJson(pf)
                : JsonNull.INSTANCE);
        return gson.toJson(root);
    }

    /**
     * Replaces all backed-up settings. Validates the whole file first; throws without changing anything if it is bad:
     * ProfileJson.WrongFileException if it is not a backup, another exception if a value is invalid.
     */
    public static void restore(Context c, String json) throws IOException {
        JsonObject root = ProfileJson.root(json, VERSION_KEY, VERSION);
        List<String> allowed = prefFiles(c);
        PrefRules rules = PrefRules.load(c);
        Map<String, Map<String, Object>> parsed = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> f : root.getAsJsonObject("prefs").entrySet()) {
            // The default prefs file name depends on the package, so a backup from another variant maps to this one.
            String name = f.getKey().endsWith("_preferences") ? allowed.get(0) : f.getKey();
            if (!allowed.contains(name) && !GamepadLayouts.isLayoutFile(name)) continue; // a crafted file cannot write other prefs (e.g. caches)
            Map<String, ?> current = c.getSharedPreferences(name, Context.MODE_PRIVATE).getAll();
            Map<String, Object> vals = new HashMap<>();
            for (Map.Entry<String, JsonElement> kv : f.getValue().getAsJsonObject().entrySet()) {
                Object value = valueOf(kv.getValue().getAsJsonObject());
                Object old = current.get(kv.getKey());
                // A key stored with another type would crash the app when it is next read
                if (old != null && !(old instanceof Set ? value instanceof Set : old.getClass() == value.getClass())) {
                    throw new IllegalArgumentException("Wrong type for " + kv.getKey());
                }
                if (name.equals(allowed.get(0))) rules.check(kv.getKey(), value);
                if (name.equals(VirtualControllerConfigurationLoader.OSC_PREFERENCE) || GamepadLayouts.isLayoutFile(name)) {
                    VirtualControllerConfigurationLoader.checkLayoutEntry(kv.getKey(), value);
                }
                vals.put(kv.getKey(), value);
            }
            parsed.put(name, vals);
        }
        JsonElement profiles = root.get("profiles");
        if (profiles == null || profiles.isJsonNull()) {
            profiles = JsonParser.parseString("{\"profiles\":[]}");
        }
        validateProfiles(profiles.getAsJsonObject(),
                c.getSharedPreferences(allowed.get(0), Context.MODE_PRIVATE).getAll(), rules);

        // Clear every current file (so layouts missing from the backup go away) and write the backup's
        java.util.Set<String> targets = new java.util.LinkedHashSet<>(allowed);
        targets.addAll(parsed.keySet());
        for (String name : targets) {
            SharedPreferences.Editor ed = c.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear();
            Map<String, Object> vals = parsed.get(name);
            if (vals != null) {
                for (Map.Entry<String, Object> e : vals.entrySet()) put(ed, e.getKey(), e.getValue());
            }
            if (!ed.commit()) throw new IOException("Could not write " + name);
        }
        File pf = profilesFile(c);
        //noinspection ResultOfMethodCallIgnored
        pf.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(pf)) {
            out.write(profiles.toString().getBytes(StandardCharsets.UTF_8));
        }
        if (!ProfilesManager.getInstance().load(c)) {
            throw new IOException("Could not load the restored profiles");
        }
    }

    /** Throws unless every profile can be loaded and its options read with the right types. */
    private static void validateProfiles(JsonObject data, Map<String, ?> typeHints, PrefRules rules) {
        for (JsonElement entry : data.getAsJsonArray("profiles")) {
            JsonObject profile = entry.getAsJsonObject();
            UUID.fromString(profile.get("uuid").getAsString());
            profile.get("name").getAsString();
            for (String time : new String[]{"createdUtc", "modifiedUtc"}) {
                if (profile.has(time)) profile.get(time).getAsLong();
            }
            if (profile.has("options") && !profile.get("options").isJsonNull()) {
                JsonObject options = profile.getAsJsonObject("options");
                if (ProfileJson.parseOptions(options, typeHints, rules).size() != options.size()) {
                    throw new IllegalArgumentException("Empty profile option");
                }
            }
        }
        JsonElement active = data.get("activeProfileId");
        if (active != null && !active.isJsonNull()) UUID.fromString(active.getAsString());
    }

    private static JsonElement readJson(File f) throws IOException {
        try (Reader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(r);
        }
    }

    private static String typeOf(Object v) {
        if (v instanceof String) return "string";
        if (v instanceof Integer) return "int";
        if (v instanceof Long) return "long";
        if (v instanceof Float) return "float";
        if (v instanceof Boolean) return "bool";
        if (v instanceof Set) return "set";
        throw new IllegalArgumentException("Unsupported pref type " + v);
    }

    private static Object valueOf(JsonObject tv) {
        JsonElement v = tv.get("v");
        switch (tv.get("t").getAsString()) {
            case "string": return v.getAsString();
            case "int": return (int) ProfileJson.whole(v, Integer.MIN_VALUE, Integer.MAX_VALUE);
            case "long": return ProfileJson.whole(v, Long.MIN_VALUE, Long.MAX_VALUE);
            case "float": return v.getAsFloat();
            case "bool": return v.getAsBoolean();
            case "set":
                Set<String> s = new HashSet<>();
                for (JsonElement e : (JsonArray) v) s.add(e.getAsString());
                return s;
            default: throw new IllegalArgumentException("Unknown type " + tv.get("t"));
        }
    }

    @SuppressWarnings("unchecked")
    private static void put(SharedPreferences.Editor ed, String k, Object v) {
        if (v instanceof String) ed.putString(k, (String) v);
        else if (v instanceof Integer) ed.putInt(k, (Integer) v);
        else if (v instanceof Long) ed.putLong(k, (Long) v);
        else if (v instanceof Float) ed.putFloat(k, (Float) v);
        else if (v instanceof Boolean) ed.putBoolean(k, (Boolean) v);
        else ed.putStringSet(k, (Set<String>) v);
    }
}
