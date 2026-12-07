package com.tunemind.app.domain.mpe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class OnDeviceMpeExtractorTest {

    @Test
    fun `rejects silent PCM without fabricating acoustic features`() {
        val silence = FloatArray(22050 * 4) { 0f }
        val res = OnDeviceMpeExtractor.analyzeMonoPcm(
            pcm = silence,
            sampleRate = 22050,
            canonicalTrackKey = "silence|none",
            trackId = null,
            title = "Silence",
            artist = "None",
            durationMs = 4000L,
            sourceType = "android_local_file"
        )
        assertNull(res)
    }

    @Test
    fun `extracts tempo, key, and dynamic metrics accurately on synthetic 100 BPM C-major signal`() {
        val sr = 22050
        val durSec = 10
        val pcm = FloatArray(sr * durSec)
        val beatPeriod = 60.0 / 100.0
        for (i in pcm.indices) {
            val t = i.toDouble() / sr.toDouble()
            val beatPhase = t % beatPeriod
            val kick = 0.55 * exp(-beatPhase * 28.0) * sin(2.0 * PI * 65.0 * beatPhase)
            // C major triad (C4=261.63, E4=329.63, G4=392.0)
            val harmony =
                0.18 * sin(2.0 * PI * 261.63 * t) +
                    0.14 * sin(2.0 * PI * 329.63 * t) +
                    0.12 * sin(2.0 * PI * 392.00 * t)
            pcm[i] = (kick + harmony).coerceIn(-0.95, 0.95).toFloat()
        }

        val res = OnDeviceMpeExtractor.analyzeMonoPcm(
            pcm = pcm,
            sampleRate = sr,
            canonicalTrackKey = "synth 100|test",
            trackId = "test:100",
            title = "Synth 100",
            artist = "Test",
            durationMs = 10000L,
            sourceType = "android_local_file"
        )
        assertNotNull(res)
        val bpm = res!!.primaryBpm!!
        assertTrue("Expected BPM near 100, got $bpm", bpm in 92.0..108.0)
        assertEquals("C", res.estimatedKey)
        assertEquals("major", res.estimatedScale)
        assertTrue(res.dynamicRangeDb!! > 0.5)
        assertTrue(res.overallConfidence > 0.3)
    }
}
