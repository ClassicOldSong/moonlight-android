package com.limelight.utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Layout choices made during a streaming session (orientation, zoom/pan, viewport height,
 * on-screen keyboard visibility, and pan/zoom mode).
 *
 * Unlike the "Remember Zoom&Pan" preference, this state is tied to the running session on the
 * host PC. It is restored when the user disconnects and resumes the same session, and cleared
 * when the session is quit.
 */
public final class SessionLayoutState {
    private static final String PREFS_NAME = "SessionLayoutState";
    private static final String PREFIX = "layout_";

    private static final String SUFFIX_ORIENTATION = ".orientation";
    private static final String SUFFIX_ZOOM_SCALE = ".zoom_scale";
    private static final String SUFFIX_PAN_X = ".pan_x";
    private static final String SUFFIX_PAN_Y = ".pan_y";
    private static final String SUFFIX_VIEWPORT_HEIGHT = ".viewport_height";
    private static final String SUFFIX_FULL_KEYBOARD = ".full_keyboard";
    private static final String SUFFIX_PAN_ZOOM_MODE = ".pan_zoom_mode";
    private static final String SUFFIX_SPECIAL_KEYBOARD_BUTTON_SAVED = ".special_keyboard_button_saved";
    private static final String SUFFIX_SPECIAL_KEYBOARD_BUTTON_X = ".special_keyboard_button_x";
    private static final String SUFFIX_SPECIAL_KEYBOARD_BUTTON_Y = ".special_keyboard_button_y";

    public int orientation = Configuration.ORIENTATION_UNDEFINED;
    public float zoomScale = 1.0f;
    public float panOffsetX = 0.0f;
    public float panOffsetY = 0.0f;
    public int viewportHeight = 0;
    public boolean fullKeyboardVisible = false;
    public boolean panZoomMode = false;
    public boolean specialKeyboardButtonPositionSaved = false;
    public float specialKeyboardButtonX = 0.0f;
    public float specialKeyboardButtonY = 0.0f;

    public SessionLayoutState() {
    }

    public boolean hasOrientation() {
        return orientation == Configuration.ORIENTATION_PORTRAIT
                || orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    public static String key(String pcUuid, String host, int port, int appId) {
        return PREFIX + computerPrefix(pcUuid, host, port) + "_app_" + appId;
    }

    private static String computerPrefix(String pcUuid, String host, int port) {
        if (pcUuid != null && !pcUuid.trim().isEmpty()) {
            return "pc_" + normalize(pcUuid);
        }
        return "host_" + normalize(host) + "_" + port;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static String fieldName(String key, String suffix) {
        return key + suffix;
    }

    public static SessionLayoutState load(Context context, String key) {
        if (context == null || key == null) {
            return null;
        }

        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (!prefs.contains(fieldName(key, SUFFIX_ORIENTATION))) {
            return null;
        }

        SessionLayoutState state = new SessionLayoutState();
        state.orientation = prefs.getInt(fieldName(key, SUFFIX_ORIENTATION),
                Configuration.ORIENTATION_UNDEFINED);
        state.zoomScale = prefs.getFloat(fieldName(key, SUFFIX_ZOOM_SCALE), 1.0f);
        state.panOffsetX = prefs.getFloat(fieldName(key, SUFFIX_PAN_X), 0.0f);
        state.panOffsetY = prefs.getFloat(fieldName(key, SUFFIX_PAN_Y), 0.0f);
        state.viewportHeight = prefs.getInt(fieldName(key, SUFFIX_VIEWPORT_HEIGHT), 0);
        state.fullKeyboardVisible = prefs.getBoolean(fieldName(key, SUFFIX_FULL_KEYBOARD), false);
        state.panZoomMode = prefs.getBoolean(fieldName(key, SUFFIX_PAN_ZOOM_MODE), false);
        state.specialKeyboardButtonPositionSaved = prefs.getBoolean(
                fieldName(key, SUFFIX_SPECIAL_KEYBOARD_BUTTON_SAVED), false);
        state.specialKeyboardButtonX = prefs.getFloat(
                fieldName(key, SUFFIX_SPECIAL_KEYBOARD_BUTTON_X), 0.0f);
        state.specialKeyboardButtonY = prefs.getFloat(
                fieldName(key, SUFFIX_SPECIAL_KEYBOARD_BUTTON_Y), 0.0f);
        return state;
    }

    public static void save(Context context, String key, SessionLayoutState state) {
        if (context == null || key == null || state == null) {
            return;
        }

        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit()
                .putInt(fieldName(key, SUFFIX_ORIENTATION), state.orientation)
                .putFloat(fieldName(key, SUFFIX_ZOOM_SCALE), state.zoomScale)
                .putFloat(fieldName(key, SUFFIX_PAN_X), state.panOffsetX)
                .putFloat(fieldName(key, SUFFIX_PAN_Y), state.panOffsetY)
                .putInt(fieldName(key, SUFFIX_VIEWPORT_HEIGHT), state.viewportHeight)
                .putBoolean(fieldName(key, SUFFIX_FULL_KEYBOARD), state.fullKeyboardVisible)
                .putBoolean(fieldName(key, SUFFIX_PAN_ZOOM_MODE), state.panZoomMode)
                .putBoolean(fieldName(key, SUFFIX_SPECIAL_KEYBOARD_BUTTON_SAVED),
                        state.specialKeyboardButtonPositionSaved)
                .putFloat(fieldName(key, SUFFIX_SPECIAL_KEYBOARD_BUTTON_X),
                        state.specialKeyboardButtonX)
                .putFloat(fieldName(key, SUFFIX_SPECIAL_KEYBOARD_BUTTON_Y),
                        state.specialKeyboardButtonY)
                .apply();
    }

    public static void clear(Context context, String key) {
        if (context == null || key == null) {
            return;
        }

        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit();
        String fieldPrefix = key + ".";
        for (String name : prefs.getAll().keySet()) {
            if (name.startsWith(fieldPrefix)) {
                editor.remove(name);
            }
        }
        editor.apply();
    }

    public static void clearForComputer(Context context, String pcUuid, String host, int port) {
        if (context == null) {
            return;
        }

        List<String> prefixes = new ArrayList<>();
        if (pcUuid != null && !pcUuid.trim().isEmpty()) {
            prefixes.add(PREFIX + "pc_" + normalize(pcUuid) + "_");
        }
        if (host != null && !host.trim().isEmpty()) {
            prefixes.add(PREFIX + "host_" + normalize(host) + "_" + port + "_");
        }
        if (prefixes.isEmpty()) {
            return;
        }

        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit();
        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            for (String prefix : prefixes) {
                if (entry.getKey().startsWith(prefix)) {
                    editor.remove(entry.getKey());
                    break;
                }
            }
        }
        editor.apply();
    }
}
