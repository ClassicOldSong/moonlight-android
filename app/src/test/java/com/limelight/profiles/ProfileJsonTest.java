package com.limelight.profiles;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

public class ProfileJsonTest {
    @Test
    public void roundTripKeepsTypes() {
        Map<String, Object> opts = new HashMap<>();
        opts.put("seekbar_bitrate_kbps", 40000);
        opts.put("big_long", 5_000_000_000L);
        opts.put("osc_opacity", 0.75f);
        opts.put("checkbox_show_onscreen_controls", true);
        opts.put("list_resolution", "1920x1200");
        opts.put("some_set", new HashSet<>(Arrays.asList("a", "b")));

        ProfileJson.Parsed p = ProfileJson.parse(ProfileJson.export("Action", opts), opts);

        assertEquals("Action", p.name);
        assertEquals(opts, p.options); // equals() also checks Integer vs Long vs Float vs Set
    }

    @Test
    public void unknownKeysAreInferred() {
        ProfileJson.Parsed p = ProfileJson.parse("{\"a\":3,\"b\":1.5,\"c\":\"x\",\"d\":false,\"e\":null}", new HashMap<>());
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
                ProfileJson.parse("{\"options\":" + options + "}", hints);
                org.junit.Assert.fail("accepted " + options);
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }
    }

    @Test(expected = RuntimeException.class)
    public void rejectsNestedObjectValue() {
        ProfileJson.parse("{\"options\":{\"k\":{\"x\":1}}}", new HashMap<>());
    }
}
