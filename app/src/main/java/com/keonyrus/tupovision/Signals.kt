package com.keonyrus.tupovision

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Rising notes start, falling notes stop, so they can be told apart without learning them. */
enum class Sound(val notes: List<Int>) {
  HEARD(listOf(520)), STARTED(listOf(587, 880)), STOPPED(listOf(880, 587)),
}

/** Repeated connection losses must not turn into a stream of announcements. */
class Repeats(private val quietMs: Long = 30_000L) {
  private val last = HashMap<String, Long>()

  fun allow(text: String, now: Long): Boolean {
    val previous = last[text]
    last[text] = now
    return previous == null || now - previous >= quietMs
  }
}

/** Short sounds and speech in the glasses. The phone speaker stays silent unless it was allowed. */
class Signals(private val context: Context, private val scope: CoroutineScope) {
  private enum class Output { CALL, MEDIA }

  private val lock = Mutex()
  private val repeats = Repeats()
  private var tts: Tts? = null
  var phoneAllowed: () -> Boolean = { false }
  var language: () -> String = { "fr-FR" }
  var rate: () -> Float = { 0.85f }

  private fun output(): Output? = when {
    AudioRouter.onGlasses -> Output.CALL
    MediaWatch.glassesOutput(context) -> Output.MEDIA
    !phoneAllowed() -> null
    AudioRouter.isRouted -> Output.CALL
    else -> Output.MEDIA
  }

  /** Bluetooth music audio takes a moment to return after a connection or a conversation. */
  private suspend fun awaitOutput(waitMs: Long): Output? =
      output() ?: withTimeoutOrNull(waitMs) {
        var found: Output? = null
        while (found == null) { delay(250); found = output() }
        found
      }

  fun play(sound: Sound, waitMs: Long = 2_000L) {
    scope.launch {
      lock.withLock {
        val target = awaitOutput(waitMs)
        if (target == null) Journal.add(Ev.ANNOUNCE, "$sound: no glasses audio")
        else withContext(Dispatchers.Default) { runCatching { tone(sound.notes, target) } }
      }
    }
  }

  fun say(text: String, waitMs: Long = 8_000L, always: Boolean = false) {
    if (!repeats.allow(text, android.os.SystemClock.elapsedRealtime()) && !always) return
    Awake.brief(waitMs + 10_000L)
    scope.launch { lock.withLock { speak(text, waitMs) } }
  }

  private suspend fun speak(text: String, waitMs: Long) {
    val target = awaitOutput(waitMs)
    if (target == null) {
      Journal.add(Ev.ANNOUNCE, "speech: no glasses audio")
      return
    }
    val voice = tts ?: Tts(context) {}.also { tts = it }
    withTimeoutOrNull(4_000L) { while (!voice.ready) delay(50) }
    if (!voice.configure(language(), target == Output.CALL, rate())) {
      Journal.add(Ev.ANNOUNCE, "speech: no voice for ${language()}")
    }
    voice.speak(text)
    delay(200)
    if (withTimeoutOrNull(15_000L) { while (voice.isSpeaking) delay(100); true } != true) voice.stop()
  }

  private fun tone(notes: List<Int>, target: Output) {
    val rate = 24_000
    val each = rate * 140 / 1000
    // Bluetooth swallows the first instant of a sound, so begin with silence.
    val lead = rate * 180 / 1000
    val samples = ShortArray(lead + each * notes.size)
    notes.forEachIndexed { index, note ->
      for (i in 0 until each) {
        // Fade both ends of a note to avoid clicks.
        val level = min(1f, min(i, each - i) / (rate * 0.012f)) * 0.55f
        samples[lead + index * each + i] = (sin(2 * PI * note * i / rate) * level * Short.MAX_VALUE).toInt().toShort()
      }
    }
    val track = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder()
            .setUsage(if (target == Output.CALL) AudioAttributes.USAGE_VOICE_COMMUNICATION
                else AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(rate)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setBufferSizeInBytes(samples.size * 2)
        .setTransferMode(AudioTrack.MODE_STATIC)
        .build()
    try {
      track.write(samples, 0, samples.size)
      track.play()
      // A Bluetooth output can take a second to wake up. Releasing too early would lose the sound.
      val limit = System.nanoTime() + 3_000_000_000L
      while (track.playbackHeadPosition < samples.size && System.nanoTime() < limit) Thread.sleep(20)
      Thread.sleep(200)
    } finally {
      track.release()
    }
  }
}
