package com.limelight.binding.video;

import android.media.MediaCodecInfo;
import android.media.MediaFormat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mockito;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MtkLowLatencyRetryTest {
    @Test
    public void mtkLowLatencyOptionsStopAfterRetryLimit() {
        MediaCodecHelper.initialize(RuntimeEnvironment.getApplication(), null);
        MediaCodecInfo decoderInfo = Mockito.mock(MediaCodecInfo.class);
        Mockito.when(decoderInfo.getName()).thenReturn("OMX.MTK.VIDEO.DECODER.AVC");

        for (int tryNumber = 0; tryNumber < 4; tryNumber++) {
            MediaFormat format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 1920, 1080);
            assertTrue(MediaCodecHelper.setDecoderLowLatencyOptions(format, decoderInfo, false, tryNumber));
        }

        MediaFormat formatAfterLimit = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 1920, 1080);
        assertFalse(MediaCodecHelper.setDecoderLowLatencyOptions(formatAfterLimit, decoderInfo, false, 4));
    }
}
