package com.scrirc.app.irc

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SoundAttenuationTest {
    @Test
    fun followsConfiguredSequenceAndStaysSilent() {
        val attenuation = SoundAttenuation(clock = { 0L })
        val expected = intArrayOf(100, 99, 96, 85, 67, 40, 23, 12, 0)
        assertArrayEquals(expected, SoundAttenuation.PERCENTAGES)
        val actual = IntArray(12) { attenuation.nextVolumePercent(now = 1_000L + it * 100L) }
        assertArrayEquals(intArrayOf(100, 99, 96, 85, 67, 40, 23, 12, 0, 0, 0, 0), actual)
    }

    @Test
    fun resetsAfterThreeSecondsWithoutSounds() {
        val attenuation = SoundAttenuation(clock = { 0L })
        attenuation.nextVolumePercent(now = 1_000L) // 100
        attenuation.nextVolumePercent(now = 1_100L) // 99
        attenuation.nextVolumePercent(now = 1_200L) // 96
        // 2.999 s after the last sound: still debuffed (85).
        assertEquals(85, attenuation.nextVolumePercent(now = 4_199L))
        // 3 s without sounds resets the streak back to 100.
        assertEquals(100, attenuation.nextVolumePercent(now = 7_199L))
        assertEquals(99, attenuation.nextVolumePercent(now = 7_200L))
    }

    @Test
    fun explicitResetRestoresLoudestVolume() {
        val attenuation = SoundAttenuation(clock = { 0L })
        attenuation.nextVolumePercent(now = 1_000L)
        attenuation.nextVolumePercent(now = 1_100L)
        attenuation.reset()
        assertEquals(100, attenuation.nextVolumePercent(now = 1_200L))
    }
}
