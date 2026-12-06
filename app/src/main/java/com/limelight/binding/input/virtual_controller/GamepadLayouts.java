package com.limelight.binding.input.virtual_controller;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import com.limelight.R;
import com.limelight.profiles.ProfilesManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Named on-screen gamepad layouts. Each layout is its own preferences file in the format of
 * {@link VirtualControllerConfigurationLoader#OSC_PREFERENCE}; that original file is the
 * "Default" layout, so existing layouts keep working. Other layouts are listed in {@link #INDEX}.
 */
public final class GamepadLayouts {
    public static final String DEFAULT = VirtualControllerConfigurationLoader.OSC_PREFERENCE;
    /** Preferences file: layout file name -> display name. */
    public static final String INDEX = "OSC_Layouts";
    public static final String FILE_PREFIX = "OSC_Layout_";
    /** Setting (global or per profile) holding the active layout's file name. */
    public static final String ACTIVE_KEY = "osc_layout";

    // Layout picked from the in-stream menu; lasts for the current stream only.
    private static String sessionLayout;

    private GamepadLayouts() {}

    /** File name -> display name, Default first, the rest sorted by name. */
    public static Map<String, String> list(Context c) {
        List<Map.Entry<String, String>> named = new ArrayList<>();
        for (Map.Entry<String, ?> e : c.getSharedPreferences(INDEX, Context.MODE_PRIVATE).getAll().entrySet()) {
            if (isLayoutFile(e.getKey()) && e.getValue() instanceof String) {
                named.add(new java.util.AbstractMap.SimpleEntry<>(e.getKey(), (String) e.getValue()));
            }
        }
        Collections.sort(named, (a, b) -> a.getValue().compareToIgnoreCase(b.getValue()));
        // Default is the read-only built-in layout. Edits saved into it by older builds or old backups
        // move to a new layout, which takes Default's place as the global pick, so nothing is lost.
        SharedPreferences def = c.getSharedPreferences(DEFAULT, Context.MODE_PRIVATE);
        if (!def.getAll().isEmpty()) {
            String name = c.getString(R.string.osc_layout_migrated);
            String file = add(c, name, def.getAll());
            def.edit().clear().commit();
            named.add(new java.util.AbstractMap.SimpleEntry<>(file, name));
            SharedPreferences global = PreferenceManager.getDefaultSharedPreferences(c);
            if (DEFAULT.equals(global.getString(ACTIVE_KEY, DEFAULT))) {
                global.edit().putString(ACTIVE_KEY, file).commit();
            }
        }
        Map<String, String> out = new LinkedHashMap<>();
        out.put(DEFAULT, c.getString(R.string.osc_layout_default));
        for (Map.Entry<String, String> e : named) out.put(e.getKey(), e.getValue());
        return out;
    }

    public static boolean isLayoutFile(String name) {
        // Strict pattern: these names come from backup files and become preferences file names
        return name != null && name.matches(FILE_PREFIX + "[A-Za-z0-9]{1,32}");
    }

    /** The layout the on-screen gamepad uses now: the in-stream pick, else the profile/global setting, else Default. */
    public static String active(Context c) {
        Map<String, String> layouts = list(c);
        if (sessionLayout != null && layouts.containsKey(sessionLayout)) return sessionLayout;
        String chosen = ProfilesManager.getInstance().getOverlayingSharedPreferences(c).getString(ACTIVE_KEY, DEFAULT);
        return layouts.containsKey(chosen) ? chosen : DEFAULT;
    }

    public static String sessionLayout() {
        return sessionLayout;
    }

    public static void setSessionLayout(String file) {
        sessionLayout = file;
    }

    /** Creates a layout holding {@code content} (element id -> element JSON) and returns its file name. */
    public static String add(Context c, String name, Map<String, ?> content) {
        String file = FILE_PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        replaceContent(c, file, content);
        c.getSharedPreferences(INDEX, Context.MODE_PRIVATE).edit().putString(file, name).commit();
        return file;
    }

    public static void rename(Context c, String file, String name) {
        if (isLayoutFile(file)) {
            c.getSharedPreferences(INDEX, Context.MODE_PRIVATE).edit().putString(file, name).commit();
        }
    }

    /** Deletes a named layout. Default cannot be deleted; anything that pointed at the layout falls back to Default. */
    public static void delete(Context c, String file) {
        if (!isLayoutFile(file)) return;
        c.getSharedPreferences(file, Context.MODE_PRIVATE).edit().clear().commit();
        c.getSharedPreferences(INDEX, Context.MODE_PRIVATE).edit().remove(file).commit();
        if (file.equals(sessionLayout)) sessionLayout = null;
    }

    /** Deletes every named layout and clears Default back to the built-in layout. */
    public static void deleteAll(Context c) {
        for (String file : list(c).keySet()) delete(c, file);
        c.getSharedPreferences(DEFAULT, Context.MODE_PRIVATE).edit().clear().commit();
        sessionLayout = null;
    }

    public static Map<String, ?> content(Context c, String file) {
        return c.getSharedPreferences(file, Context.MODE_PRIVATE).getAll();
    }

    public static void replaceContent(Context c, String file, Map<String, ?> content) {
        SharedPreferences.Editor ed = c.getSharedPreferences(file, Context.MODE_PRIVATE).edit().clear();
        for (Map.Entry<String, ?> e : content.entrySet()) ed.putString(e.getKey(), String.valueOf(e.getValue()));
        ed.commit();
    }
}
