package com.keonyrus.tupovision

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One-tap tests for the diagnostic screen. Each is bounded in time and releases what it opened. */
object Probes {
  const val GESTURE_MS = 30_000L

  fun run(check: Check) = Engine.test(check) {
    when (check) {
      Check.SOUND -> sound()
      Check.VOICE -> voice()
      Check.MICROPHONE -> microphone()
      Check.GESTURES -> gestures()
      Check.VIDEO -> video()
      Check.PHOTO -> photo()
      Check.GEMINI -> gemini()
      Check.COMMANDS -> commands()
    }
  }

  private fun place(): String =
      if (MediaWatch.glassesOutput(Engine.context())) "lunettes" else "téléphone"

  private suspend fun sound() {
    val where = place()
    Engine.signals.play(Sound.STARTED)
    Engine.signals.play(Sound.STOPPED)
    delay(1_500)
    Engine.checked(Check.SOUND, null, where)
  }

  private suspend fun voice() {
    val context = Engine.context()
    val probe = Tts(context) {}
    try {
      withTimeoutOrNull(5_000L) { while (!probe.ready) delay(50) }
      val language = Engine.state.value.language
      val found = probe.ready && probe.configure(language, false)
      if (found) Engine.signals.say(context.getString(R.string.test_sentence), always = true)
      Engine.checked(Check.VOICE, if (found) null else false, if (found) "$language, ${place()}" else "voix absente : $language")
    } finally {
      probe.shutdown()
    }
    delay(4_000)
  }

  @SuppressLint("MissingPermission")
  private suspend fun microphone() {
    val context = Engine.context()
    AudioRouter.enableCall(context, Engine.state.value.glassesMic)
    val device = AudioRouter.inputDevice(context)
    val (bluetooth, peak) = withContext(Dispatchers.IO) {
      val size = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
      val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000,
          AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(size * 2, 8192))
      try {
        check(mic.state == AudioRecord.STATE_INITIALIZED) { "micro occupé" }
        if (device != null) mic.setPreferredDevice(device)
        mic.startRecording()
        val samples = ShortArray(1600)
        var loudest = 0
        repeat(40) {
          val count = mic.read(samples, 0, samples.size)
          check(count >= 0) { "micro déconnecté" }
          for (i in 0 until count) loudest = maxOf(loudest, abs(samples[i].toInt()))
        }
        AudioRouter.bluetooth(mic.routedDevice) to loudest
      } finally {
        runCatching { mic.stop() }
        mic.release()
      }
    }
    Engine.checked(Check.MICROPHONE, peak > 0, "${if (bluetooth) "Bluetooth" else "téléphone"}, niveau $peak")
  }

  /** Gestures are only shown while this runs. See Engine.gesture. */
  private suspend fun gestures() {
    val since = System.currentTimeMillis()
    MediaWatch.claimKeys(Engine.context())
    delay(GESTURE_MS)
    val seen = Engine.state.value.triggers.filter { (it.value.lastEvent ?: 0L) >= since }.keys
    Engine.checked(Check.GESTURES, seen.isNotEmpty(),
        if (seen.isEmpty()) "aucun geste reçu" else seen.joinToString { it.name })
  }

  private suspend fun video() {
    val feed = VideoFeed()
    val result = withTimeoutOrNull(50_000L) {
      coroutineScope {
        val done = CompletableDeferred<String>()
        val owner = launch {
          feed.run(Engine.selector, { Engine.log("Test: $it") }, { error("pause demandée par les lunettes") }, {}) {
            val start = feed.count
            delay(5_000)
            Engine.show(withContext(Dispatchers.Default) { feed.currentJpeg()?.let { Frames.preview(it) } })
            done.complete("${feed.count - start} images en 5 s, ${feed.info}")
          }
        }
        done.await().also { owner.cancel() }
      }
    } ?: error("aucune vidéo")
    Engine.checked(Check.VIDEO, true, result)
  }

  private suspend fun photo() {
    val bytes = withTimeoutOrNull(40_000L) {
      StillCapture.take(Engine.selector, Engine.state.value.fullResolution) { Engine.log("Test: $it") }
    } ?: error("aucune photo")
    val preview = withContext(Dispatchers.Default) { Frames.photoToJpeg(bytes)?.let { Frames.preview(it) } }
    Engine.show(preview)
    Engine.checked(Check.PHOTO, preview != null, "${bytes.size / 1024} Ko")
  }

  /** Reads the model list: it proves the key and the network without using any quota. */
  private suspend fun gemini() {
    val key = Engine.geminiKey() ?: error("aucune clé")
    val models = withTimeoutOrNull(35_000L) { Engine.gemini.listModels(key) } ?: error("pas de réponse")
    val state = Engine.state.value
    val chosen = if (state.geminiLive) state.geminiLiveModel else state.geminiModel
    val present = models.any { it.id == chosen && it.supports(state.geminiLive) }
    Engine.checked(Check.GEMINI, present, "clé acceptée, $chosen " + if (present) "disponible" else "indisponible")
  }

  private suspend fun commands() {
    val context = Engine.context()
    check(OfflineCommands.speaks(Engine.state.value.language)) { "langue non prise en charge" }
    val routed = Engine.state.value.glassesMic && AudioRouter.enable(context)
    val heard = withTimeoutOrNull(25_000L) {
      Engine.offline.waitFor(Engine.state.value.streaming, false,
          if (routed) AudioRouter.inputDevice(context) else null) {}
      true
    }
    Engine.checked(Check.COMMANDS, heard == true, if (heard == true) "phrase reconnue" else "rien reconnu en 25 s")
  }
}
