package com.limelight;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class GameDecoderErrorDialogTest {

    @Test
    public void appendVideoDecoderInitFailureDetails_videoErrorMinus5WithDetail_appendsBothMessages() {
        String base = "Failed to start video stream establishment (error -5)";
        String generic = "Video decoder failed to initialize. Your device may not support the selected resolution or frame rate.";
        String detail = "Hardware decoder OMX.MTK.VIDEO.DECODER.AVC rejected 1920x1200 (reported max: 1920x1088). Try selecting a lower resolution such as 1080p.";

        String result = Game.appendVideoDecoderInitFailureDetails(base, true, -5, generic, detail);

        assertEquals(base + "\n\n" + generic + "\n\n" + detail, result);
        assertTrue(result.contains("OMX.MTK.VIDEO.DECODER.AVC"));
        assertTrue(result.contains("1920x1088"));
    }

    @Test
    public void appendVideoDecoderInitFailureDetails_videoErrorMinus5WithoutDetail_appendsGenericOnly() {
        String base = "Failed to start video stream establishment (error -5)";
        String generic = "Video decoder failed to initialize.";

        String result = Game.appendVideoDecoderInitFailureDetails(base, true, -5, generic, null);

        assertEquals(base + "\n\n" + generic, result);
    }

    @Test
    public void appendVideoDecoderInitFailureDetails_nonVideoOrInvalidSurface_returnsBaseUnchanged() {
        String base = "Failed to start audio stream establishment (error -5)";
        String generic = "Video decoder failed to initialize.";
        String detail = "Hardware decoder OMX.MTK.VIDEO.DECODER.AVC rejected 1920x1200.";

        assertEquals(base, Game.appendVideoDecoderInitFailureDetails(base, false, -5, generic, detail));
    }

    @Test
    public void appendVideoDecoderInitFailureDetails_otherErrorCode_returnsBaseUnchanged() {
        String base = "Failed to start video stream establishment (error -1)";
        String generic = "Video decoder failed to initialize.";
        String detail = "Hardware decoder OMX.MTK.VIDEO.DECODER.AVC rejected 1920x1200.";

        assertEquals(base, Game.appendVideoDecoderInitFailureDetails(base, true, -1, generic, detail));
    }
}
