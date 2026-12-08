package com.limelight.profiles;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class ProfileJsonTest {
    private static final PrefRules NO_RULES = new PrefRules(new HashMap<>(), new HashMap<>());

    private static PrefRules rules() {
        Map<String, Set<String>> choices = new HashMap<>();
        choices.put("list_resolution", new HashSet<>(Arrays.asList("1280x720", "1920x1080")));
        choices.put("list_fps", new HashSet<>(Arrays.asList("30", "60")));
        choices.put("list_video_scale_mode", new HashSet<>(Arrays.asList("fit", "fill")));
        Map<String, int[]> ranges = new HashMap<>();
        ranges.put("seekbar_osc_opacity", new int[]{0, 100});
        return new PrefRules(choices, ranges);
    }

    @Test
    public void roundTripKeepsTypes() {
        Map<String, Object> opts = new HashMap<>();
        opts.put("seekbar_bitrate_kbps", 40000);
        opts.put("big_long", 5_000_000_000L);
        opts.put("osc_opacity", 0.75f);
        opts.put("checkbox_show_onscreen_controls", true);
        opts.put("list_resolution", "1920x1200");
        opts.put("some_set", new HashSet<>(Arrays.asList("a", "b")));

        ProfileJson.Parsed p = ProfileJson.parse(ProfileJson.export("Action", opts), opts, NO_RULES);

        assertEquals("Action", p.name);
        assertEquals(opts, p.options); // equals() also checks Integer vs Long vs Float vs Set
    }

    @Test
    public void unknownKeysAreInferred() {
        ProfileJson.Parsed p = ProfileJson.parse("{\"artemisProfileVersion\":1,\"options\":"
                + "{\"a\":3,\"b\":1.5,\"c\":\"x\",\"d\":false,\"e\":null}}", new HashMap<>(), NO_RULES);
        assertNull(p.name);
        assertEquals(3, p.options.get("a"));
        assertEquals(1.5f, p.options.get("b"));
        assertEquals("x", p.options.get("c"));
        assertEquals(false, p.options.get("d"));
        assertTrue(!p.options.containsKey("e"));
    }

    @Test
    public void rejectsWrongValueTypes() {
        Map<String, Object> hints = new HashMap<>();
        hints.put("i", 1);
        hints.put("b", true);
        hints.put("s", "x");
        for (String options : new String[]{"{\"i\":[]}", "{\"i\":\"5\"}", "{\"b\":\"yes\"}", "{\"s\":3}"}) {
            try {
                ProfileJson.parse("{\"artemisProfileVersion\":1,\"options\":" + options + "}", hints, NO_RULES);
                fail("accepted " + options);
            } catch (ProfileJson.WrongFileException e) {
                fail("wrong error for " + options);
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }
    }

    @Test(expected = RuntimeException.class)
    public void rejectsNestedObjectValue() {
        ProfileJson.parse("{\"artemisProfileVersion\":1,\"options\":{\"k\":{\"x\":1}}}", new HashMap<>(), NO_RULES);
    }

    @Test
    public void rejectsFilesWithoutProfileMarker() {
        String[] notProfiles = {
                "{\"seekbar_osc_opacity\":50}", // bare options, no marker
                "{\"artemisBackupVersion\":1,\"prefs\":{}}",
                "{\"artemisProfileVersion\":2,\"options\":{}}",
                "{\"artemisProfileVersion\":\"x\",\"options\":{}}",
                "[1]",
                "not json",
        };
        for (String json : notProfiles) {
            try {
                ProfileJson.parse(json, new HashMap<>(), NO_RULES);
                fail("accepted " + json);
            } catch (ProfileJson.WrongFileException expected) {
                // ok
            }
        }
    }

    @Test
    public void rejectsValuesTheSettingsScreenCannotSave() {
        String[] bad = {
                "{\"list_video_scale_mode\":\"bogus\"}",
                "{\"list_resolution\":\"abc\"}",
                "{\"list_resolution\":\"0x720\"}",
                "{\"list_fps\":\"fast\"}",
                "{\"list_fps\":60}",
                "{\"seekbar_osc_opacity\":101}",
                "{\"seekbar_osc_opacity\":-1}",
                "{\"seekbar_osc_opacity\":1.5}",
                "{\"artemisProfileVersion\":1}", // marker fine, options missing
        };
        for (String options : bad) {
            String json = options.startsWith("{\"artemis") ? options
                    : "{\"artemisProfileVersion\":1,\"options\":" + options + "}";
            try {
                ProfileJson.parse(json, new HashMap<>(), rules());
                fail("accepted " + options);
            } catch (ProfileJson.WrongFileException e) {
                fail("wrong error for " + options);
            } catch (RuntimeException expected) {
                // ok
            }
        }
    }

    @Test
    public void acceptsListedAndDeviceValues() {
        ProfileJson.Parsed p = ProfileJson.parse("{\"artemisProfileVersion\":1,\"options\":{"
                + "\"list_video_scale_mode\":\"fill\",\"list_resolution\":\"2560x1440\","
                + "\"list_fps\":\"143.9\",\"seekbar_osc_opacity\":100}}", new HashMap<>(), rules());
        assertEquals("2560x1440", p.options.get("list_resolution"));
        assertEquals(100, p.options.get("seekbar_osc_opacity"));
    }

    @Test
    public void rejectsWrongTypesForKeysTheAppHasNotSaved() {
        Map<String, Class<?>> types = new HashMap<>();
        types.put("checkbox_x", Boolean.class);
        types.put("list_x", String.class);
        PrefRules typed = new PrefRules(new HashMap<>(), new HashMap<>(), types);
        for (String options : new String[]{"{\"checkbox_x\":[\"a\"]}", "{\"checkbox_x\":\"yes\"}", "{\"list_x\":1}"}) {
            try {
                ProfileJson.parse("{\"artemisProfileVersion\":1,\"options\":" + options + "}", new HashMap<>(), typed);
                fail("accepted " + options);
            } catch (ProfileJson.WrongFileException e) {
                fail("wrong error for " + options);
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }
    }

    @Test
    public void rejectsFractionsForWholeNumberSettings() {
        Map<String, Object> hints = new HashMap<>();
        hints.put("i", 1);
        hints.put("l", 1L);
        assertEquals(40, ProfileJson.parse("{\"artemisProfileVersion\":1,\"options\":{\"i\":40.0}}", hints, NO_RULES).options.get("i"));
        for (String options : new String[]{"{\"i\":40.5}", "{\"l\":1.5}", "{\"i\":3000000000}"}) {
            try {
                ProfileJson.parse("{\"artemisProfileVersion\":1,\"options\":" + options + "}", hints, NO_RULES);
                fail("accepted " + options);
            } catch (ProfileJson.WrongFileException e) {
                fail("wrong error for " + options);
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }
    }
}
