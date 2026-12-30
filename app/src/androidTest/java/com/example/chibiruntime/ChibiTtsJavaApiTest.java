package com.example.chibiruntime;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

import io.github.zhuolabs.chibi.tts.ChibiTts;
import java.util.Collections;
import org.junit.Test;

public class ChibiTtsJavaApiTest {
    @Test
    public void exposesTimingSam() {
        try (ChibiTts tts = ChibiTts.Companion.load()) {
            ChibiTts.Audio baseline = tts.synthesize("こんにちは。");
            ChibiTts.Audio adjusted = tts.synthesize(
                "こんにちは。", null, 1.0f, Collections.emptyList(),
                timing -> timing.getFrames()
            );
            assertArrayEquals(baseline.getPcm16(), adjusted.getPcm16());
            assertTrue(adjusted.getSampleRate() > 0);
        }
    }
}
