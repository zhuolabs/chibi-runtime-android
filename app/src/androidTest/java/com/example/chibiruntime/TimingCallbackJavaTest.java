package com.example.chibiruntime;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import io.github.zhuolabs.chibi.tts.ChibiTts;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class TimingCallbackJavaTest {
    @Test
    public void javaTimingCallbackPreservesDefaultAudio() {
        try (ChibiTts tts = ChibiTts.Companion.load()) {
            assertTrue(tts.getFrameHopSamples() > 0);
            byte[] baseline = tts.synthesize("こんにちは。").getPcm16();
            byte[] unchanged = tts.synthesizeWithTiming("こんにちは。", predicted -> predicted).getPcm16();
            assertArrayEquals(baseline, unchanged);
        }
    }

}
