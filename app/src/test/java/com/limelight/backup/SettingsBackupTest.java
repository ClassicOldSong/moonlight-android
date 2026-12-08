package com.limelight.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.binding.input.virtual_controller.GamepadLayouts;
import com.limelight.profiles.PrefRules;
import com.limelight.profiles.ProfileJson;
import com.limelight.profiles.ProfilesManager;
import com.limelight.profiles.SettingsProfile;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;

@Config(sdk = {33}, shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
@RunWith(RobolectricTestRunner.class)
public class SettingsBackupTest {

    @Test
    public void roundTripRestoresEverythingAndSkipsCaches() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        SharedPreferences main = c.getSharedPreferences(c.getPackageName() + "_preferences", Context.MODE_PRIVATE);
        main.edit().putString("list_resolution", "1920x1200").putInt("seekbar_bitrate_kbps", 40000)
                .putLong("big", 5_000_000_000L).putFloat("f", 0.75f).putBoolean("b", true)
                .putStringSet("s", new HashSet<>(Arrays.asList("a", "b"))).commit();
        c.getSharedPreferences("OSC", Context.MODE_PRIVATE).edit().putString("1", "{\"LEFT\":1,\"TOP\":2,\"WIDTH\":3,\"HEIGHT\":4,\"ENABLED\":true}").commit();
        c.getSharedPreferences("OSC_Keyboard_3", Context.MODE_PRIVATE).edit().putString("k", "v").commit();
        c.getSharedPreferences("GlPreferences", Context.MODE_PRIVATE).edit().putString("gl", "cache").commit();

        ProfilesManager pm = ProfilesManager.getInstance();
        pm.load(c);
        Map<String, Object> opts = new HashMap<>();
        opts.put("list_fps", "60");
        SettingsProfile p = new SettingsProfile(UUID.randomUUID(), "Touch", 1, 2, opts);
        pm.add(p);
        pm.setActive(p.getUuid());
        pm.save(c);

        Map<String, ?> mainBefore = new HashMap<>(main.getAll());
        String backup = SettingsBackup.export(c);
        assertFalse(backup.contains("GlPreferences"));

        // Change everything, then restore.
        main.edit().clear().putString("junk", "x").commit();
        c.getSharedPreferences("OSC", Context.MODE_PRIVATE).edit().clear().commit();
        pm.delete(p.getUuid());
        pm.save(c);

        SettingsBackup.restore(c, backup);

        assertEquals(mainBefore, main.getAll()); // equals() also checks Integer vs Long vs Float vs Set
        assertEquals("{\"LEFT\":1,\"TOP\":2,\"WIDTH\":3,\"HEIGHT\":4,\"ENABLED\":true}", c.getSharedPreferences("OSC", Context.MODE_PRIVATE).getString("1", null));
        assertEquals("v", c.getSharedPreferences("OSC_Keyboard_3", Context.MODE_PRIVATE).getString("k", null));
        assertEquals("cache", c.getSharedPreferences("GlPreferences", Context.MODE_PRIVATE).getString("gl", null));
        assertEquals(1, pm.getProfiles().size());
        assertEquals("Touch", pm.getActive().getName());
        assertEquals("60", pm.getActive().getOptions().get("list_fps"));
    }

    @Test
    public void badFileChangesNothing() {
        Context c = ApplicationProvider.getApplicationContext();
        SharedPreferences main = c.getSharedPreferences(c.getPackageName() + "_preferences", Context.MODE_PRIVATE);
        main.edit().putString("keep", "me").commit();
        String bad = "{\"artemisBackupVersion\":1,\"prefs\":{\"" + c.getPackageName()
                + "_preferences\":{\"x\":{\"t\":\"bogus\",\"v\":1}}},\"profiles\":null}";
        for (String json : new String[]{bad, "{\"some\":\"profile\"}", "not json"}) {
            try {
                SettingsBackup.restore(c, json);
                fail("restore accepted " + json);
            } catch (Exception expected) {
                // ok
            }
        }
        assertTrue(main.contains("keep"));
    }

    @Test
    public void invalidProfilesOrTypesChangeNothing() {
        Context c = ApplicationProvider.getApplicationContext();
        SharedPreferences main = c.getSharedPreferences(c.getPackageName() + "_preferences", Context.MODE_PRIVATE);
        main.edit().clear().putInt("seekbar_bitrate_kbps", 30000).commit();
        String head = "{\"artemisBackupVersion\":1,\"prefs\":{},\"profiles\":{\"profiles\":[";
        String uuid = "\"uuid\":\"" + UUID.randomUUID() + "\",\"name\":\"p\"";
        String[] bad = {
                head + "null]}}",
                head + "{\"name\":\"no uuid\"}]}}",
                head + "{" + uuid + ",\"options\":{\"seekbar_bitrate_kbps\":[]}}]}}",
                head + "{" + uuid + ",\"options\":{\"k\":null}}]}}",
                "{\"artemisBackupVersion\":1,\"prefs\":{\"x_preferences\":"
                        + "{\"seekbar_bitrate_kbps\":{\"t\":\"string\",\"v\":\"fast\"}}},\"profiles\":null}",
        };
        for (String json : bad) {
            try {
                SettingsBackup.restore(c, json);
                fail("restore accepted " + json);
            } catch (Exception expected) {
                // ok
            }
        }
        assertEquals(30000, main.getInt("seekbar_bitrate_kbps", 0));
    }

    @Test
    public void wrongFileIsReportedAsWrongFile() {
        Context c = ApplicationProvider.getApplicationContext();
        String profile = ProfileJson.export("p", new HashMap<>());
        for (String json : new String[]{profile, "{\"prefs\":{}}", "{\"artemisBackupVersion\":9,\"prefs\":{}}", "not json"}) {
            try {
                SettingsBackup.restore(c, json);
                fail("restore accepted " + json);
            } catch (ProfileJson.WrongFileException expected) {
                // ok
            } catch (Exception e) {
                fail("wrong error for " + json + ": " + e);
            }
        }
    }

    @Test
    public void invalidValuesChangeNothing() {
        Context c = ApplicationProvider.getApplicationContext();
        SharedPreferences main = c.getSharedPreferences(c.getPackageName() + "_preferences", Context.MODE_PRIVATE);
        main.edit().clear().putInt("seekbar_osc_opacity", 40).commit();
        String head = "{\"artemisBackupVersion\":1,\"prefs\":{\"x_preferences\":";
        String[] bad = {
                head + "{\"seekbar_osc_opacity\":{\"t\":\"int\",\"v\":500}}},\"profiles\":null}",
                head + "{\"list_video_scale_mode\":{\"t\":\"string\",\"v\":\"bogus\"}}},\"profiles\":null}",
                head + "{}},\"profiles\":{\"profiles\":[{\"uuid\":\"" + UUID.randomUUID()
                        + "\",\"name\":\"p\",\"options\":{\"list_resolution\":\"huge\"}}]}}",
        };
        for (String json : bad) {
            try {
                SettingsBackup.restore(c, json);
                fail("restore accepted " + json);
            } catch (ProfileJson.WrongFileException e) {
                fail("wrong error for " + json);
            } catch (Exception expected) {
                // ok
            }
        }
        assertEquals(40, main.getInt("seekbar_osc_opacity", 0));
    }

    @Test
    public void rulesComeFromTheSettingsScreen() {
        PrefRules rules = PrefRules.load(ApplicationProvider.getApplicationContext());
        rules.check("list_video_scale_mode", "fit");
        rules.check("seekbar_osc_opacity", 100);
        rules.check("seekbar_bitrate_kbps", 500000); // custom bitrate box allows more than the slider
        rules.check("list_resolution", "2560x1440");
        for (Object[] bad : new Object[][]{{"list_video_scale_mode", "bogus"}, {"seekbar_osc_opacity", 101},
                {"seekbar_resolution_scale_factor", 10}, {"seekbar_bitrate_kbps", -1}}) {
            try {
                rules.check((String) bad[0], bad[1]);
                fail("accepted " + bad[0] + "=" + bad[1]);
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }
    }

    @Test
    public void restoreMapsDefaultPrefsFromOtherPackage() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        String json = "{\"artemisBackupVersion\":1,\"prefs\":{\"com.example.other_preferences\":"
                + "{\"seekbar_bitrate_kbps\":{\"t\":\"int\",\"v\":23000}}},\"profiles\":null}";
        SettingsBackup.restore(c, json);
        SharedPreferences main = c.getSharedPreferences(c.getPackageName() + "_preferences", Context.MODE_PRIVATE);
        assertEquals(23000, main.getInt("seekbar_bitrate_kbps", 0));
    }

    @Test
    public void layoutEntriesMustBeUsable() {
        com.limelight.binding.input.virtual_controller.VirtualControllerConfigurationLoader.checkLayoutEntry(
                "1", "{\"LEFT\":1,\"TOP\":2,\"WIDTH\":3,\"HEIGHT\":4,\"ENABLED\":true}");
        com.limelight.binding.input.virtual_controller.VirtualControllerConfigurationLoader.checkLayoutEntry("SCREEN", "1920,1200");
        String[][] bad = {
                {"1", "{\"LEFT\":1,\"TOP\":2,\"WIDTH\":-1,\"HEIGHT\":4,\"ENABLED\":true}"},
                {"1", "{\"LEFT\":1}"},
                {"x", "{\"LEFT\":1,\"TOP\":2,\"WIDTH\":3,\"HEIGHT\":4,\"ENABLED\":true}"},
                {"SCREEN", "0,1200"},
        };
        for (String[] entry : bad) {
            try {
                com.limelight.binding.input.virtual_controller.VirtualControllerConfigurationLoader.checkLayoutEntry(entry[0], entry[1]);
                fail("accepted " + entry[1]);
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }
        try {
            com.limelight.binding.input.virtual_controller.VirtualControllerConfigurationLoader.checkLayoutEntry("1", true);
            fail("accepted a boolean");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test
    public void backupRoundTripKeepsNamedLayouts() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        String file = GamepadLayouts.add(c, "Racing", Collections.singletonMap("1", "{\"LEFT\":1,\"TOP\":2,\"WIDTH\":3,\"HEIGHT\":4,\"ENABLED\":true}"));
        c.getSharedPreferences(c.getPackageName() + "_preferences", Context.MODE_PRIVATE).edit()
                .putString(GamepadLayouts.ACTIVE_KEY, file).commit();
        String backup = SettingsBackup.export(c);
        GamepadLayouts.delete(c, file);
        assertFalse(GamepadLayouts.list(c).containsKey(file));

        SettingsBackup.restore(c, backup);
        assertEquals("Racing", GamepadLayouts.list(c).get(file));
        assertEquals("{\"LEFT\":1,\"TOP\":2,\"WIDTH\":3,\"HEIGHT\":4,\"ENABLED\":true}", GamepadLayouts.content(c, file).get("1"));
        assertEquals(file, c.getSharedPreferences(c.getPackageName() + "_preferences", Context.MODE_PRIVATE)
                .getString(GamepadLayouts.ACTIVE_KEY, null));

        String evil = "{\"artemisBackupVersion\":1,\"prefs\":{\"OSC_Layout_../evil\":"
                + "{\"1\":{\"t\":\"string\",\"v\":\"x\"}}},\"profiles\":null}";
        SettingsBackup.restore(c, evil);
        assertFalse(GamepadLayouts.list(c).containsKey("OSC_Layout_../evil"));
        assertFalse(new File(c.getApplicationInfo().dataDir, "shared_prefs/OSC_Layout_../evil.xml").exists());
    }
}
