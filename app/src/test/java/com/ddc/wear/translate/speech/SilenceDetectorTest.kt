package com.ddc.wear.translate.speech

import com.ddc.wear.translate.speech.SilenceDetector.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SilenceDetectorTest {
    private val detector = SilenceDetector()

    /** 100 ms of sound at the given loudness. */
    private fun slice(amplitude: Int) = ShortArray(1_600) { if (it % 2 == 0) amplitude.toShort() else (-amplitude).toShort() }

    private fun feed(amplitude: Int, millis: Int): Verdict {
        var verdict = Verdict.KEEP_GOING
        repeat(millis / 100) {
            verdict = detector.feed(slice(amplitude), 1_600)
            if (verdict != Verdict.KEEP_GOING) return verdict
        }
        return verdict
    }

    @Test
    fun aSentence_thenASilence_isTheEnd() {
        assertEquals(Verdict.KEEP_GOING, feed(80, 600))
        assertEquals(Verdict.KEEP_GOING, feed(4_000, 2_000))
        assertTrue(detector.heardSpeech)
        // A breath between two words does not end it.
        assertEquals(Verdict.KEEP_GOING, feed(80, 1_000))
        assertEquals(Verdict.KEEP_GOING, feed(4_000, 500))
        assertEquals(Verdict.KEEP_GOING, feed(80, 1_300))
        assertEquals(Verdict.DONE, feed(80, 100))
    }

    @Test
    fun nothingSaid_givesUpAfterSevenSeconds() {
        assertEquals(Verdict.KEEP_GOING, feed(80, 6_900))
        assertEquals(Verdict.NOTHING_SAID, feed(80, 100))
        assertFalse(detector.heardSpeech)
    }

    @Test
    fun aClick_isNotSpeech() {
        feed(80, 500)
        detector.feed(slice(6_000), 1_600)
        assertFalse(detector.heardSpeech)
        assertEquals(Verdict.NOTHING_SAID, feed(80, 6_500))
    }

    @Test
    fun talkingFromTheVeryFirstInstant_isHeard() {
        assertEquals(Verdict.KEEP_GOING, feed(5_000, 1_500))
        assertTrue(detector.heardSpeech)
        assertEquals(Verdict.DONE, feed(100, 1_400))
    }

    @Test
    fun inANoisyRoom_theVoiceMustRiseAboveTheNoise() {
        feed(900, 2_000)
        assertFalse(detector.heardSpeech)
        feed(4_000, 500)
        assertTrue(detector.heardSpeech)
        assertEquals(Verdict.DONE, feed(900, 1_400))
    }

    @Test
    fun someoneWhoNeverStops_isCutAtThirtySeconds() {
        assertEquals(Verdict.KEEP_GOING, feed(4_000, 29_900))
        assertEquals(Verdict.DONE, feed(4_000, 100))
    }

    @Test
    fun level_followsTheVoice() {
        detector.feed(slice(0), 1_600)
        assertEquals(0f, detector.level, 0f)
        detector.feed(slice(300), 1_600)
        val quiet = detector.level
        detector.feed(slice(8_000), 1_600)
        assertTrue(detector.level > quiet)
        assertTrue(detector.level <= 1f)
    }
}
