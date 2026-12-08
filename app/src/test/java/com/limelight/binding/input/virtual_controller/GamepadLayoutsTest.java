package com.limelight.binding.input.virtual_controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.profiles.ProfilesManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Collections;
import java.util.Map;

@Config(sdk = {33}, shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
@RunWith(RobolectricTestRunner.class)
public class GamepadLayoutsTest {

    private Context c;

    @Before
    public void setUp() {
        c = ApplicationProvider.getApplicationContext();
        c.getSharedPreferences(GamepadLayouts.DEFAULT, Context.MODE_PRIVATE).edit().clear().commit();
        c.getSharedPreferences(GamepadLayouts.INDEX, Context.MODE_PRIVATE).edit().clear().commit();
        c.getSharedPreferences(c.getPackageName() + "_preferences", Context.MODE_PRIVATE).edit().clear().commit();
        GamepadLayouts.setSessionLayout(null);
        ProfilesManager.getInstance().setActive(null);
    }

    @Test
    public void deleteAllLeavesOnlyBuiltInDefault() {
        String a = GamepadLayouts.add(c, "A", Collections.singletonMap("1", "{}"));
        GamepadLayouts.add(c, "B", Collections.singletonMap("1", "{}"));
        c.getSharedPreferences(GamepadLayouts.DEFAULT, Context.MODE_PRIVATE).edit().putString("1", "{}").commit();
        GamepadLayouts.setSessionLayout(a);

        GamepadLayouts.deleteAll(c);

        assertEquals(Collections.singleton(GamepadLayouts.DEFAULT), GamepadLayouts.list(c).keySet());
        assertTrue(GamepadLayouts.content(c, GamepadLayouts.DEFAULT).isEmpty());
        assertTrue(GamepadLayouts.content(c, a).isEmpty());
        assertEquals(GamepadLayouts.DEFAULT, GamepadLayouts.active(c));
    }

    @Test
    public void listStartsWithDefault() {
        Map<String, String> layouts = GamepadLayouts.list(c);
        assertEquals(1, layouts.size());
        assertTrue(layouts.containsKey(GamepadLayouts.DEFAULT));
    }

    @Test
    public void addRenameDelete() {
        String file = GamepadLayouts.add(c, "Racing", Collections.singletonMap("1", "X"));
        assertTrue(GamepadLayouts.isLayoutFile(file));
        assertEquals("Racing", GamepadLayouts.list(c).get(file));
        assertEquals("X", GamepadLayouts.content(c, file).get("1"));

        GamepadLayouts.rename(c, file, "Drift");
        assertEquals("Drift", GamepadLayouts.list(c).get(file));

        GamepadLayouts.delete(c, file);
        assertFalse(GamepadLayouts.list(c).containsKey(file));
        assertTrue(GamepadLayouts.content(c, file).isEmpty());
    }

    @Test
    public void activeFallsBackToDefault() {
        SharedPreferences prefs = c.getSharedPreferences(c.getPackageName() + "_preferences", Context.MODE_PRIVATE);
        prefs.edit().putString(GamepadLayouts.ACTIVE_KEY, "OSC_Layout_missing").commit();
        assertEquals(GamepadLayouts.DEFAULT, GamepadLayouts.active(c));

        String file = GamepadLayouts.add(c, "Racing", Collections.emptyMap());
        prefs.edit().putString(GamepadLayouts.ACTIVE_KEY, file).commit();
        assertEquals(file, GamepadLayouts.active(c));
    }

    @Test
    public void sessionLayoutWins() {
        String fileA = GamepadLayouts.add(c, "Layout A", Collections.emptyMap());
        String fileB = GamepadLayouts.add(c, "Layout B", Collections.emptyMap());
        c.getSharedPreferences(c.getPackageName() + "_preferences", Context.MODE_PRIVATE)
                .edit().putString(GamepadLayouts.ACTIVE_KEY, fileA).commit();

        GamepadLayouts.setSessionLayout(fileB);
        assertEquals(fileB, GamepadLayouts.active(c));

        GamepadLayouts.setSessionLayout(null);
        assertEquals(fileA, GamepadLayouts.active(c));
    }

    @Test
    public void isLayoutFileRejectsBadNames() {
        assertFalse(GamepadLayouts.isLayoutFile(null));
        assertFalse(GamepadLayouts.isLayoutFile("OSC"));
        assertFalse(GamepadLayouts.isLayoutFile("OSC_Layout_"));
        assertFalse(GamepadLayouts.isLayoutFile("OSC_Layout_../x"));
        assertFalse(GamepadLayouts.isLayoutFile("OSC_Layout_a/b"));
        assertFalse(GamepadLayouts.isLayoutFile("OSC_Keyboard"));
        assertTrue(GamepadLayouts.isLayoutFile("OSC_Layout_abc123"));
    }

    @Test
    public void editedDefaultMovesToNewLayout() {
        c.getSharedPreferences(GamepadLayouts.DEFAULT, Context.MODE_PRIVATE).edit().putString("1", "{}").commit();
        Map<String, String> layouts = GamepadLayouts.list(c);
        assertTrue(GamepadLayouts.content(c, GamepadLayouts.DEFAULT).isEmpty());
        assertEquals(2, layouts.size());
        String moved = GamepadLayouts.active(c);
        assertEquals(c.getString(com.limelight.R.string.osc_layout_migrated), layouts.get(moved));
        assertEquals("{}", GamepadLayouts.content(c, moved).get("1"));
    }

    @Test
    public void deleteDefaultIsIgnored() {
        GamepadLayouts.delete(c, GamepadLayouts.DEFAULT);
        assertEquals(1, GamepadLayouts.list(c).size());
    }

    @org.junit.Test
    public void refreshKeepsAHiddenControllerHidden() {
        android.content.Context c = androidx.test.core.app.ApplicationProvider.getApplicationContext();
        com.limelight.profiles.ProfilesManager.getInstance().setActive(null);
        VirtualController vc = new VirtualController(null, new android.widget.FrameLayout(c), c);
        vc.refreshLayout();
        vc.hide();
        vc.refreshLayout();
        for (VirtualControllerElement element : vc.getElements()) {
            org.junit.Assert.assertEquals(android.view.View.GONE, element.getVisibility());
        }
    }
}
