package com.limelight.binding.video;

import android.content.Context;
import android.media.MediaCodecInfo;
import android.util.Range;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.TestLogSuppressor;

import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33}, shadows = {com.limelight.shadows.ShadowMoonBridge.class})
public class DecoderCapabilityDiagnosticsTest {
    private Context context;

    @BeforeClass
    public static void suppressInvalidIdLogs() {
        TestLogSuppressor.install();
    }

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
    }

    @Test
    public void evaluateVideoSizeRange_unsupportedNative1920x1200_reportsMax1920x1088() {
        MediaCodecHelper.DecoderSizeCapability result = MediaCodecHelper.evaluateVideoSizeRange(
                "OMX.MTK.VIDEO.DECODER.AVC",
                new Range<>(64, 1920),
                new Range<>(64, 1088),
                false);

        assertNotNull(result);
        assertEquals("OMX.MTK.VIDEO.DECODER.AVC", result.decoderName);
        assertEquals(1920, result.maxWidth);
        assertEquals(1088, result.maxHeight);
        assertFalse(result.sizeSupported);
    }

    @Test
    public void evaluateVideoSizeRange_supported1080p_returnsSupported() {
        MediaCodecHelper.DecoderSizeCapability result = MediaCodecHelper.evaluateVideoSizeRange(
                "OMX.MTK.VIDEO.DECODER.AVC",
                new Range<>(64, 1920),
                new Range<>(64, 1088),
                true);

        assertNotNull(result);
        assertTrue(result.sizeSupported);
    }

    @Test
    public void evaluateVideoSizeRange_rejectsBogusOemCapabilities64To384() {
        MediaCodecHelper.DecoderSizeCapability result = MediaCodecHelper.evaluateVideoSizeRange(
                "OMX.amlogic.avc.decoder.awesome",
                new Range<>(64, 384),
                new Range<>(64, 288),
                false);

        assertNull(result);
    }

    @Test
    public void evaluateVideoSizeRange_rejectsBogusOemHeightRange() {
        MediaCodecHelper.DecoderSizeCapability result = MediaCodecHelper.evaluateVideoSizeRange(
                "OMX.bogus.avc.decoder",
                new Range<>(64, 1920),
                new Range<>(64, 544),
                false);

        assertNull(result);
        assertNull(MediaCodecHelper.evaluateVideoCapabilitiesSize("OMX.bogus.avc.decoder", null, 1920, 1200));
    }

    @Test
    public void queryDecoderSizeCapability_handlesCodecExceptionSafely() {
        MediaCodecInfo codecInfo = mock(MediaCodecInfo.class);
        when(codecInfo.getCapabilitiesForType("video/avc")).thenThrow(new IllegalArgumentException("bad mime"));

        assertNull(MediaCodecHelper.queryDecoderSizeCapability(codecInfo, "video/avc", 1920, 1200));
    }

    @Test
    public void selectUnsupportedResolutionLimit_allUnsupported_returnsLargestMaxCap() {
        MediaCodecHelper.DecoderSizeCapability avc =
                new MediaCodecHelper.DecoderSizeCapability("OMX.MTK.VIDEO.DECODER.AVC", 1920, 1088, false);
        MediaCodecHelper.DecoderSizeCapability hevc =
                new MediaCodecHelper.DecoderSizeCapability("OMX.MTK.VIDEO.DECODER.HEVC", 2560, 1088, false);

        MediaCodecHelper.DecoderSizeCapability selected =
                MediaCodecHelper.selectUnsupportedResolutionLimit(Arrays.asList(avc, hevc));

        assertNotNull(selected);
        assertEquals("OMX.MTK.VIDEO.DECODER.HEVC", selected.decoderName);
        assertEquals(2560, selected.maxWidth);
        assertEquals(1088, selected.maxHeight);
    }

    @Test
    public void selectUnsupportedResolutionLimit_oneSupported_returnsNull() {
        MediaCodecHelper.DecoderSizeCapability avc =
                new MediaCodecHelper.DecoderSizeCapability("OMX.vendor.avc", 1920, 1088, false);
        MediaCodecHelper.DecoderSizeCapability hevc =
                new MediaCodecHelper.DecoderSizeCapability("OMX.vendor.hevc", 3840, 2160, true);

        assertNull(MediaCodecHelper.selectUnsupportedResolutionLimit(Arrays.asList(avc, hevc)));
    }

    @Test
    public void selectUnsupportedResolutionLimit_unreliableCandidatePresent_returnsNull() {
        MediaCodecHelper.DecoderSizeCapability avc =
                new MediaCodecHelper.DecoderSizeCapability("OMX.vendor.avc", 1920, 1088, false);

        assertNull(MediaCodecHelper.selectUnsupportedResolutionLimit(Arrays.asList(avc, null)));
        assertNull(MediaCodecHelper.selectUnsupportedResolutionLimit(Collections.emptyList()));
    }

    @Test
    public void formatDecoderInitFailureDetail_unsupportedSize_includesDecoderAndMaxBounds() {
        MediaCodecHelper.DecoderSizeCapability cap =
                new MediaCodecHelper.DecoderSizeCapability("OMX.MTK.VIDEO.DECODER.AVC", 1920, 1088, false);

        String message = MediaCodecDecoderRenderer.formatDecoderInitFailureDetail(
                context, "OMX.MTK.VIDEO.DECODER.AVC", 1920, 1200, cap);

        assertNotNull(message);
        assertTrue(message.contains("OMX.MTK.VIDEO.DECODER.AVC"));
        assertTrue(message.contains("1920x1200"));
        assertTrue(message.contains("1920x1088"));
        assertTrue(message.contains("1080p"));
    }

    @Test
    public void formatDecoderInitFailureDetail_bogusOrSupportedCap_omitsMaxBounds() {
        String messageNullCap = MediaCodecDecoderRenderer.formatDecoderInitFailureDetail(
                context, "OMX.amlogic.avc.decoder.awesome", 1920, 1200, null);
        assertNotNull(messageNullCap);
        assertTrue(messageNullCap.contains("OMX.amlogic.avc.decoder.awesome"));
        assertTrue(messageNullCap.contains("1920x1200"));
        assertFalse(messageNullCap.contains("reported max"));

        MediaCodecHelper.DecoderSizeCapability supportedCap =
                new MediaCodecHelper.DecoderSizeCapability("OMX.MTK.VIDEO.DECODER.AVC", 1920, 1088, true);
        String messageSupportedCap = MediaCodecDecoderRenderer.formatDecoderInitFailureDetail(
                context, "OMX.MTK.VIDEO.DECODER.AVC", 1920, 1080, supportedCap);
        assertNotNull(messageSupportedCap);
        assertTrue(messageSupportedCap.contains("OMX.MTK.VIDEO.DECODER.AVC"));
        assertTrue(messageSupportedCap.contains("1920x1080"));
        assertFalse(messageSupportedCap.contains("reported max"));
    }
}
