package com.example.chibiruntime;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import io.github.zhuolabs.chibi.tts.ChibiTts;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class ChibiTtsJavaApiTest {
    @Test
    public void exposesTimingSamAndAdjustsDurations() {
        try (ChibiTts tts = ChibiTts.Companion.load()) {
            ChibiTts.Audio baseline = tts.synthesize("ああ。", null, 1.0f, Collections.emptyList());
            ChibiTts.Audio unchanged = tts.synthesize(
                "ああ。", null, 1.0f, Collections.emptyList(), timing -> timing.getFrames()
            );
            assertArrayEquals(baseline.getPcm16(), unchanged.getPcm16());

            ChibiTts.Audio adjusted = tts.synthesize(
                "ああ。", null, 1.0f, Collections.emptyList(), timing -> {
                    List<Long> frames = new ArrayList<>(timing.getFrames());
                    for (int i = 0; i < frames.size(); i++) {
                        frames.set(i, frames.get(i) * 2);
                    }
                    return frames;
                }
            );
            assertTrue(adjusted.getPcm16().length > baseline.getPcm16().length);
            assertTrue(adjusted.getSampleRate() > 0);

            IllegalStateException failure = new IllegalStateException("callback failed");
            assertSame(failure, assertThrows(IllegalStateException.class, () ->
                tts.synthesize("ああ。", null, 1.0f, Collections.emptyList(), timing -> {
                    throw failure;
                })
            ));
        }
    }
}
