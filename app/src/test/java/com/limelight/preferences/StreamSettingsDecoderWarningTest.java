package com.limelight.preferences;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.R;
import com.limelight.TestLogSuppressor;
import com.limelight.binding.video.MediaCodecHelper;

import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {33}, shadows = {com.limelight.shadows.ShadowMoonBridge.class})
public class StreamSettingsDecoderWarningTest {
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
    public void formatNativeResolutionWarning_unsupportedResolution_prependsDecoderLimitWarning() {
        String baseWarning = context.getString(R.string.text_native_res_dialog);
        MediaCodecHelper.DecoderSizeCapability unsupported =
                new MediaCodecHelper.DecoderSizeCapability("OMX.MTK.VIDEO.DECODER.AVC", 1920, 1088, false);

        String result = StreamSettings.SettingsFragment.formatNativeResolutionWarning(
                context, baseWarning, 1920, 1200, unsupported);

        assertTrue(result.contains("OMX.MTK.VIDEO.DECODER.AVC"));
        assertTrue(result.contains("1920x1088"));
        assertTrue(result.contains("1920x1200"));
        assertTrue(result.endsWith("\n\n" + baseWarning));
    }

    @Test
    public void formatNativeResolutionWarning_supportedOrNullCapability_returnsBaseWarningUnchanged() {
        String baseWarning = context.getString(R.string.text_native_res_dialog);
        MediaCodecHelper.DecoderSizeCapability supported =
                new MediaCodecHelper.DecoderSizeCapability("OMX.MTK.VIDEO.DECODER.AVC", 1920, 1088, true);

        assertEquals(baseWarning, StreamSettings.SettingsFragment.formatNativeResolutionWarning(
                context, baseWarning, 1920, 1080, supported));
        assertEquals(baseWarning, StreamSettings.SettingsFragment.formatNativeResolutionWarning(
                context, baseWarning, 1920, 1200, null));
    }
}
