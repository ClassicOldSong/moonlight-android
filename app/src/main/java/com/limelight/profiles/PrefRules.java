package com.limelight.profiles;

import android.content.Context;
import android.content.res.XmlResourceParser;

import com.limelight.R;

import org.xmlpull.v1.XmlPullParser;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The values the settings screen allows: the choices of each list setting and the range of each
 * slider, read from preferences.xml so imports accept exactly what the screen could have saved.
 */
public final class PrefRules {
    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";
    private static final String SEEKBAR_NS = "http://schemas.moonlight-stream.com/apk/res/seekbar";

    private final Map<String, Set<String>> choices;
    private final Map<String, int[]> ranges;

    public PrefRules(Map<String, Set<String>> choices, Map<String, int[]> ranges) {
        this.choices = choices;
        this.ranges = ranges;
    }

    public static PrefRules load(Context c) {
        Map<String, Set<String>> choices = new HashMap<>();
        Map<String, int[]> ranges = new HashMap<>();
        try (XmlResourceParser p = c.getResources().getXml(R.xml.preferences)) {
            for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
                if (ev != XmlPullParser.START_TAG) continue;
                String key = p.getAttributeValue(ANDROID_NS, "key");
                if ("ListPreference".equals(p.getName())) {
                    int values = p.getAttributeResourceValue(ANDROID_NS, "entryValues", 0);
                    if (key != null && values != 0) {
                        choices.put(key, new HashSet<>(Arrays.asList(c.getResources().getStringArray(values))));
                    }
                } else if ("com.limelight.preferences.SeekBarPreference".equals(p.getName()) && key != null) {
                    // Same defaults as SeekBarPreference
                    ranges.put(key, new int[]{p.getAttributeIntValue(SEEKBAR_NS, "min", 1),
                            p.getAttributeIntValue(ANDROID_NS, "max", 100)});
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("Cannot read preferences.xml", e);
        }
        // The custom bitrate box can save more than the slider's maximum
        ranges.put("seekbar_bitrate_kbps", new int[]{0, Integer.MAX_VALUE});
        return new PrefRules(choices, ranges);
    }

    /** Throws IllegalArgumentException if the settings screen could not have saved this value. */
    public void check(String key, Object value) {
        Set<String> allowed = choices.get(key);
        if (allowed != null && !allowed.contains(value) && !runtimeChoice(key, value)) {
            throw new IllegalArgumentException("Invalid value for " + key + ": " + value);
        }
        int[] range = ranges.get(key);
        if (range != null && !(value instanceof Integer
                && (Integer) value >= range[0] && (Integer) value <= range[1])) {
            throw new IllegalArgumentException("Invalid value for " + key + ": " + value);
        }
    }

    // The settings screen adds the device's own resolutions and refresh rates to these lists at runtime.
    private static boolean runtimeChoice(String key, Object value) {
        if (!(value instanceof String)) return false;
        String s = (String) value;
        if ("list_resolution".equals(key)) return s.matches("[1-9]\\d{0,4}x[1-9]\\d{0,4}");
        if ("list_fps".equals(key)) return s.matches("[1-9]\\d{0,3}(\\.\\d+)?");
        return false;
    }
}
