package com.example.chibiruntime;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

import io.github.zhuolabs.chibi.tts.ChibiTts;
import java.util.Collections;
import org.junit.Test;

public class ChibiTtsJavaApiTest {
    @Test
    public void preservesLegacyOverloadsAndExposesTimingSam() {
        try (ChibiTts tts = ChibiTts.Companion.load()) {
            ChibiTts.Audio oneArgument = tts.synthesize("こんにちは。");
            ChibiTts.Audio twoArguments = tts.synthesize("こんにちは。", null);
            ChibiTts.Audio threeArguments = tts.synthesize("こんにちは。", null, Collections.emptyList());
            ChibiTts.Audio adjusted = tts.synthesizeWithTiming("こんにちは。", predicted -> predicted);

            assertArrayEquals(oneArgument.getPcm16(), twoArguments.getPcm16());
            assertArrayEquals(oneArgument.getPcm16(), threeArguments.getPcm16());
            assertArrayEquals(oneArgument.getPcm16(), adjusted.getPcm16());
            assertTrue(oneArgument.getSampleRate() > 0);
        }
    }
}
