package com.limelight.binding.input.virtual_controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.widget.FrameLayout;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.profiles.ProfilesManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@Config(sdk = {33}, shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
@RunWith(RobolectricTestRunner.class)
public class OscEditTest {

    @Test
    public void overlapsAreFoundAndHiddenOrTouchingBoxesIgnored() {
        List<int[]> boxes = Arrays.asList(new int[]{0, 0, 10, 10}, new int[]{10, 0, 10, 10},
                new int[]{5, 5, 10, 10}, null);
        List<int[]> pairs = VirtualController.overlappingPairs(boxes);
        assertEquals(2, pairs.size());
        assertEquals(2, pairs.get(0)[1]);
        assertEquals(1, VirtualController.lowestStacked(boxes, 1));
        assertEquals(0, VirtualController.lowestStacked(boxes, 2));
        assertEquals(3, VirtualController.lowestStacked(boxes, 3));
    }

    @Test
    public void stackingOrderSurvivesSaveAndReload() {
        Context c = ApplicationProvider.getApplicationContext();
        ProfilesManager.getInstance().setActive(null);
        // Default is read-only, so save into a named layout
        GamepadLayouts.setSessionLayout(GamepadLayouts.add(c, "T", java.util.Collections.emptyMap()));
        FrameLayout frame = new FrameLayout(c);
        VirtualController first = new VirtualController(null, frame, c);
        first.refreshLayout();
        List<VirtualControllerElement> order = new ArrayList<>(first.getElements());
        order.add(order.remove(0));
        first.applyOrder(order);
        VirtualControllerConfigurationLoader.saveProfile(first, c);

        VirtualController second = new VirtualController(null, new FrameLayout(c), c);
        second.refreshLayout();
        assertEquals(ids(first), ids(second));
        assertEquals(frame.indexOfChild(first.getElements().get(0)) + 1,
                frame.indexOfChild(first.getElements().get(1)));
        GamepadLayouts.setSessionLayout(null);
    }

    @Test
    public void undoRedoAndResetRestoreLayout() {
        Context c = ApplicationProvider.getApplicationContext();
        ProfilesManager.getInstance().setActive(null);
        VirtualController vc = new VirtualController(null, new FrameLayout(c), c);
        vc.refreshLayout();
        vc.startEditing();
        List<Integer> startOrder = ids(vc);
        VirtualControllerElement first = vc.getElements().get(0);
        int startLeft = first.box()[0];
        assertFalse(vc.canUndo());

        // Three nudges on one button are one step
        vc.select(first);
        vc.nudgeSelected(1, 0);
        vc.nudgeSelected(1, 0);
        vc.nudgeSelected(1, 0);
        vc.undo();
        assertEquals(startLeft, first.box()[0]);
        assertFalse(vc.canUndo());
        assertTrue(vc.canRedo());
        vc.redo();
        assertEquals(startLeft + 3, first.box()[0]);

        // Reset rebuilds the default; undo brings the nudge back
        vc.resetToDefault();
        assertEquals(startLeft, vc.getElements().get(0).box()[0]);
        vc.undo();
        assertEquals(startLeft + 3, vc.getElements().get(0).box()[0]);
        assertEquals(startOrder, ids(vc));

        // A new change clears redo
        vc.redo();
        vc.undo();
        vc.select(vc.getElements().get(0));
        vc.nudgeSelected(0, 1);
        assertFalse(vc.canRedo());
    }

    private static List<Integer> ids(VirtualController controller) {
        List<Integer> ids = new ArrayList<>();
        for (VirtualControllerElement element : controller.getElements()) ids.add(element.elementId);
        return ids;
    }

    @Test
    public void separateMovesButtonsApartInsideTheScreen() {
        List<int[]> boxes = Arrays.asList(new int[]{0, 0, 100, 100}, new int[]{60, 10, 100, 100},
                new int[]{80, 50, 100, 100}, null);
        List<int[]> moved = VirtualController.separate(boxes, 1000, 500);
        assertTrue(VirtualController.overlappingPairs(moved).isEmpty());
        assertEquals(0, moved.get(0)[0]); // the lowest button stays put
        for (int[] box : moved) {
            if (box != null) {
                assertTrue(box[0] >= 0 && box[1] >= 0 && box[0] + box[2] <= 1000 && box[1] + box[3] <= 500);
            }
        }
        assertEquals(null, moved.get(3));
    }
}
