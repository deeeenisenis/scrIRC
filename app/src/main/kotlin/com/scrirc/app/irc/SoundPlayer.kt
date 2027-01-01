// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.irc

// ============================================================================
// Файл: SoundPlayer.kt
// Что это: звуки новых сообщений и их «Noisy sounds» затухание.
// За что отвечает: SoundAttenuation (100→99→96→…→0% для серии сообщений,
//   сброс после 3 с тишины) и SoundPlayer на SoundPool (загрузка/проигрывание
//   ресурса выбранного сигнала).
// Кто вызывает: MessengerViewModel при входящих сообщениях.
// Ключевые символы: SoundAttenuation, SoundPlayer.
// ============================================================================

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.scrirc.app.R
import java.util.concurrent.ConcurrentHashMap

/**
 * Progressive message-sound attenuation ("Noisy sounds"). Each consecutive
 * sound lowers the volume: 100, 99, 96, 85, 67, 40, 23, 12, 0 percent; after a
 * 3-second pause without sounds the streak starts over at 100%.
 */
class SoundAttenuation(
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var lastSoundAt = 0L
    private var streak = 0

    @Synchronized
    fun nextVolumePercent(now: Long = clock()): Int {
        if (lastSoundAt != 0L && now - lastSoundAt >= RESET_WINDOW_MS) {
            streak = 0
        }
        val percent = PERCENTAGES[streak.coerceAtMost(PERCENTAGES.lastIndex)]
        streak++
        lastSoundAt = now
        return percent
    }

    @Synchronized
    fun reset() {
        streak = 0
        lastSoundAt = 0L
    }

    companion object {
        const val RESET_WINDOW_MS = 3_000L
        val PERCENTAGES = intArrayOf(100, 99, 96, 85, 67, 40, 23, 12, 0)
    }
}

/** Plays the bundled short message cues through a single [SoundPool]. */
class SoundPlayer(context: Context) {
    enum class Cue(val resId: Int) {
        OUTGOING(R.raw.click),
        CHANNEL_MESSAGE(R.raw.click_2),
        PRIVATE_MESSAGE(R.raw.yougotmail),
    }

    private val appContext = context.applicationContext
    private val attenuation = SoundAttenuation()
    private val samples = ConcurrentHashMap<Cue, Int>()
    private val loadedSamples = ConcurrentHashMap.newKeySet<Int>()

    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()
        .apply {
            setOnLoadCompleteListener { _, sampleId, status ->
                if (status == 0) loadedSamples += sampleId
            }
            Cue.entries.forEach { cue ->
                samples[cue] = load(appContext, cue.resId, 1)
            }
        }

    fun play(cue: Cue, attenuate: Boolean = true) {
        val sampleId = samples[cue] ?: return
        val volume = if (attenuate) attenuation.nextVolumePercent() / 100f else 1f
        if (volume <= 0f || sampleId !in loadedSamples) return
        runCatching { pool.play(sampleId, volume, volume, 1, 0, 1f) }
    }

    fun resetAttenuation() = attenuation.reset()
}
