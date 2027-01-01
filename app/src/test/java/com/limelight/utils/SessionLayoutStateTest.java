package com.limelight.utils;

import android.content.Context;
import android.content.res.Configuration;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33})
public class SessionLayoutStateTest {
    private Context context;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        context.getSharedPreferences("SessionLayoutState", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test
    public void saveAndLoadRoundTripsAllFields() {
        String key = SessionLayoutState.key("PC-UUID", "192.168.1.10", 47989, 42);
        SessionLayoutState state = new SessionLayoutState();
        state.orientation = Configuration.ORIENTATION_PORTRAIT;
        state.zoomScale = 2.5f;
        state.panOffsetX = -120.5f;
        state.panOffsetY = 45.25f;
        state.viewportHeight = 1234;
        state.fullKeyboardVisible = true;
        state.panZoomMode = true;
        state.specialKeyboardButtonPositionSaved = true;
        state.specialKeyboardButtonX = 300.5f;
        state.specialKeyboardButtonY = 640.25f;

        SessionLayoutState.save(context, key, state);
        SessionLayoutState loaded = SessionLayoutState.load(context, key);

        assertNotNull(loaded);
        assertEquals(Configuration.ORIENTATION_PORTRAIT, loaded.orientation);
        assertEquals(2.5f, loaded.zoomScale, 0.0001f);
        assertEquals(-120.5f, loaded.panOffsetX, 0.0001f);
        assertEquals(45.25f, loaded.panOffsetY, 0.0001f);
        assertEquals(1234, loaded.viewportHeight);
        assertTrue(loaded.fullKeyboardVisible);
        assertTrue(loaded.panZoomMode);
        assertTrue(loaded.specialKeyboardButtonPositionSaved);
        assertEquals(300.5f, loaded.specialKeyboardButtonX, 0.0001f);
        assertEquals(640.25f, loaded.specialKeyboardButtonY, 0.0001f);
    }

    @Test
    public void loadReturnsNullWhenNothingSaved() {
        assertNull(SessionLayoutState.load(context,
                SessionLayoutState.key("PC-UUID", "192.168.1.10", 47989, 42)));
    }

    @Test
    public void clearRemovesOnlyTheGivenSession() {
        String firstKey = SessionLayoutState.key("pc-1", null, 0, 10);
        String secondKey = SessionLayoutState.key("pc-1", null, 0, 20);
        SessionLayoutState first = new SessionLayoutState();
        first.orientation = Configuration.ORIENTATION_PORTRAIT;
        SessionLayoutState second = new SessionLayoutState();
        second.orientation = Configuration.ORIENTATION_LANDSCAPE;

        SessionLayoutState.save(context, firstKey, first);
        SessionLayoutState.save(context, secondKey, second);

        SessionLayoutState.clear(context, firstKey);

        assertNull(SessionLayoutState.load(context, firstKey));
        assertNotNull(SessionLayoutState.load(context, secondKey));
    }

    @Test
    public void clearForComputerRemovesAllAppsForThatPcUuid() {
        String firstKey = SessionLayoutState.key("pc-1", "10.0.0.1", 47989, 10);
        String secondKey = SessionLayoutState.key("pc-1", "10.0.0.2", 47990, 20);
        String otherPcKey = SessionLayoutState.key("pc-2", "10.0.0.3", 47989, 10);

        SessionLayoutState state = new SessionLayoutState();
        SessionLayoutState.save(context, firstKey, state);
        SessionLayoutState.save(context, secondKey, state);
        SessionLayoutState.save(context, otherPcKey, state);

        SessionLayoutState.clearForComputer(context, "pc-1", "10.0.0.1", 47989);

        assertNull(SessionLayoutState.load(context, firstKey));
        assertNull(SessionLayoutState.load(context, secondKey));
        assertNotNull(SessionLayoutState.load(context, otherPcKey));
    }

    @Test
    public void clearForComputerCanFallBackToHostAndPort() {
        String hostKey = SessionLayoutState.key(null, "10.0.0.1", 47989, 10);
        String otherHostKey = SessionLayoutState.key(null, "10.0.0.2", 47989, 10);
        SessionLayoutState state = new SessionLayoutState();
        SessionLayoutState.save(context, hostKey, state);
        SessionLayoutState.save(context, otherHostKey, state);

        SessionLayoutState.clearForComputer(context, null, "10.0.0.1", 47989);

        assertNull(SessionLayoutState.load(context, hostKey));
        assertNotNull(SessionLayoutState.load(context, otherHostKey));
    }
}
