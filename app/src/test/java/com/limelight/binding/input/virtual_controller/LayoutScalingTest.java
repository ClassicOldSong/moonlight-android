package com.limelight.binding.input.virtual_controller;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LayoutScalingTest {

    @Test
    public void sameScreenReturnsIdenticalValues() {
        assertArrayEquals(
                new int[] { 100, 200, 150, 120 },
                VirtualControllerConfigurationLoader.scaleElement(100, 200, 150, 120, 1920, 1200, 1920, 1200));
        assertArrayEquals(
                new int[] { 1700, 800, 100, 100 },
                VirtualControllerConfigurationLoader.scaleElement(1700, 800, 100, 100, 1920, 1200, 1920, 1200));
    }

    @Test
    public void leftSideButtonScalesByHeightRatio() {
        int[] scaled = VirtualControllerConfigurationLoader.scaleElement(
                100, 200, 100, 80, 1920, 1200, 2400, 1080);
        assertArrayEquals(new int[] { 90, 180, 90, 72 }, scaled);
    }

    @Test
    public void rightSideButtonKeepsScaledRightEdgeDistance() {
        int[] scaled = VirtualControllerConfigurationLoader.scaleElement(
                1700, 500, 100, 100, 1920, 1200, 2400, 1080);
        // Right margin in 1920x1200: 1920 - (1700 + 100) = 120; scaled by 0.9 = 108
        assertArrayEquals(new int[] { 2202, 450, 90, 90 }, scaled);
        assertEquals(108, 2400 - (scaled[0] + scaled[2]));
    }

    @Test
    public void resultsAreClampedInsideScreen() {
        int[] topLeft = VirtualControllerConfigurationLoader.scaleElement(
                -50, -30, 100, 80, 1920, 1200, 2400, 1080);
        assertEquals(0, topLeft[0]);
        assertEquals(0, topLeft[1]);

        int dstW = 1920;
        int dstH = 1080;
        int[] bottomRight = VirtualControllerConfigurationLoader.scaleElement(
                1900, 1180, 100, 100, 1920, 1200, dstW, dstH);
        assertTrue(bottomRight[0] >= 0 && bottomRight[0] <= dstW - bottomRight[2]);
        assertTrue(bottomRight[1] >= 0 && bottomRight[1] <= dstH - bottomRight[3]);
        assertEquals(dstW - bottomRight[2], bottomRight[0]);
        assertEquals(dstH - bottomRight[3], bottomRight[1]);
    }
}
