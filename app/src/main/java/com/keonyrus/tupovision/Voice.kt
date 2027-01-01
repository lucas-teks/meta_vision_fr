package com.keonyrus.tupovision

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** One recognition request at a time. A generation token drops late callbacks from canceled turns. */
class Stt(private val context: Context, private val callbacks: Callbacks) {
  interface Callbacks {
    fun onSpeechStart()
    fun onPartial(text: String)
    fun onFinal(text: String, confidence: Float?)
    fun onError(code: Int)
  }

  private var recognizer: SpeechRecognizer? = null
  private var generation = 0L
  private var active = false
  private val timers = android.os.Handler(android.os.Looper.getMainLooper())

  fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

  fun start(languageTag: String, deviceOnly: Boolean = false) {
    destroy()
    val token = ++generation
    val current = if (deviceOnly) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        else SpeechRecognizer.createSpeechRecognizer(context)
    recognizer = current
    current.setRecognitionListener(listener(token))
    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
      putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
      putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
      putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
      putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, deviceOnly)
      putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
      putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
      putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
      // Hint to avoid chopping off words during a brief natural pause.
      putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
      putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
    }
    active = true
    try {
      current.startListening(intent)
    } catch (e: Exception) {
      destroy()
      throw e
    }
  }

  fun cancel() = destroy()

  fun destroy() {
    timers.removeCallbacksAndMessages(null)
    active = false
    generation += 1
    val previous = recognizer
    recognizer = null
    runCatching { previous?.cancel() }
    runCatching { previous?.destroy() }
  }

  private fun firstResult(bundle: Bundle?): String =
      bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()

  private fun listener(token: Long) = object : RecognitionListener {
    private fun current() = active && token == generation
    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() { if (current()) callbacks.onSpeechStart() }
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    private val turn = SpeechTurn()
    private fun awaitFinal() {
      timers.removeCallbacksAndMessages(null)
      timers.postDelayed({
        if (current()) {
          active = false
          callbacks.onError(SpeechRecognizer.ERROR_NO_MATCH)
        }
      }, 3500L)
    }
    override fun onEndOfSpeech() { if (current()) awaitFinal() }
    override fun onError(error: Int) {
      if (!current()) return
      active = false
      callbacks.onError(error)
    }
    override fun onResults(results: Bundle?) {
      if (!current()) return
      active = false
      // Never choose a lower-ranked result just because it resembles a camera command.
      val score = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
          ?.firstOrNull()?.takeIf { it.isFinite() && it in 0f..1f }
      callbacks.onFinal(firstResult(results), score)
    }
    override fun onPartialResults(partialResults: Bundle?) {
      if (!current()) return
      val draft = firstResult(partialResults)
      if (draft.isBlank() || !turn.update(draft, android.os.SystemClock.elapsedRealtime())) return
      callbacks.onPartial(draft)
      timers.removeCallbacksAndMessages(null)
      timers.postDelayed({
        if (current()) {
          awaitFinal()
          runCatching { recognizer?.stopListening() }
        }
      }, 2100L)
    }
    override fun onEvent(eventType: Int, params: Bundle?) {}
  }
}

/** The phone's text-to-speech engine, fed sentence by sentence as the answer streams in. */
class Tts(context: Context, private val onReady: (Boolean) -> Unit) {
  @Volatile
  var ready = false
    private set

  private var counter = 0
  private val pending = ConcurrentHashMap.newKeySet<String>()
  private val engine: TextToSpeech

  init {
    engine =
        TextToSpeech(context.applicationContext) { status ->
          ready = status == TextToSpeech.SUCCESS
          onReady(ready)
        }
    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
      override fun onStart(utteranceId: String?) {}
      override fun onDone(utteranceId: String?) { if (utteranceId != null) pending.remove(utteranceId) }
      @Deprecated("Required by Android")
      override fun onError(utteranceId: String?) { if (utteranceId != null) pending.remove(utteranceId) }
      override fun onError(utteranceId: String?, errorCode: Int) { if (utteranceId != null) pending.remove(utteranceId) }
      override fun onStop(utteranceId: String?, interrupted: Boolean) { if (utteranceId != null) pending.remove(utteranceId) }
    })
  }

  /** Returns false when the engine has no voice for this language. */
  fun configure(languageTag: String, throughCallAudio: Boolean, speechRate: Float = 0.85f): Boolean {
    val usage =
        if (throughCallAudio) AudioAttributes.USAGE_VOICE_COMMUNICATION
        else AudioAttributes.USAGE_ASSISTANT
    engine.setAudioAttributes(
        AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build(),
    )
    setRate(speechRate)
    val result = engine.setLanguage(Locale.forLanguageTag(languageTag))
    return result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
  }

  fun setRate(value: Float) { if (ready) engine.setSpeechRate(value.coerceIn(0.5f, 1.3f)) }

  fun speak(text: String) {
    if (!ready) return
    counter += 1
    val id = "utterance-$counter"
    pending.add(id)
    if (engine.speak(text, TextToSpeech.QUEUE_ADD, null, id) == TextToSpeech.ERROR) pending.remove(id)
  }

  val isSpeaking: Boolean
    get() = pending.isNotEmpty() || engine.isSpeaking

  fun stop() {
    engine.stop()
    pending.clear()
  }

  fun shutdown() {
    stop()
    engine.shutdown()
  }
}

/**
 * Sends call-style audio to the glasses: their microphone only works over the Bluetooth hands-free
 * link, and while that link is up the answer plays through it too.
 */
object AudioRouter {
  private const val ROUTE_TIMEOUT_MS = 5500L
  private const val KEEP_ALIVE_RATE = 16000
  private var routed = false
  private var previousMode = AudioManager.MODE_NORMAL
  // Identity of the running keep-alive loop; a loop stops when it is no longer the current one.
  @Volatile private var keepAliveToken: Any? = null

  private var onHeadset = false
  private var headsetId: Int? = null

  val isRouted: Boolean
    get() = routed

  /** True while call audio really goes through the glasses, not only through call mode. */
  val onGlasses: Boolean
    get() = routed && onHeadset

  /**
   * Call-style audio for a live two-way conversation. Uses the glasses when [preferHeadset] is set
   * and they are connected, otherwise the phone's own microphone, with the voice still in the
   * glasses if they play music audio, or on the phone's loudspeaker. Call mode is what switches on
   * echo cancellation, which two separate devices do not need. Returns true when the glasses carry
   * both directions.
   */
  suspend fun enableCall(context: Context, preferHeadset: Boolean): Boolean {
    if (preferHeadset && enable(context)) return true
    if (routed) disable(context)
    // With the phone microphone, answers still belong in the glasses. Ordinary media sound goes
    // there, while call mode would send it to the phone. Music audio returns a little after a call.
    if (MediaWatch.bluetoothOutputs(context).isNotEmpty() && withTimeoutOrNull(2_500L) {
          while (!MediaWatch.glassesOutput(context)) delay(100)
          true
        } == true) return false
    val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    previousMode = audio.mode
    routed = true
    runCatching {
      audio.mode = AudioManager.MODE_IN_COMMUNICATION
      // Without this, call mode plays through the quiet earpiece.
      audio.availableCommunicationDevices
          .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
          ?.let { audio.setCommunicationDevice(it) }
    }
    startKeepAlive()
    return false
  }

  fun bluetooth(device: AudioDeviceInfo?): Boolean =
      device?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || device?.type == AudioDeviceInfo.TYPE_BLE_HEADSET

  /** The glasses microphone as a recording device, or null when audio is on the phone. */
  fun inputDevice(context: Context): AudioDeviceInfo? {
    if (!onHeadset) return null
    val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    return runCatching {
          val output = audio.communicationDevice?.takeIf { it.id == headsetId }
              ?: return@runCatching null
          val devices = audio.getDevices(AudioManager.GET_DEVICES_INPUTS).filter {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
          }
          devices.firstOrNull { output.address.isNotBlank() && it.address == output.address }
              ?: devices.firstOrNull { it.productName.toString() == output.productName.toString() }
              ?: devices.singleOrNull()
        }
        .getOrNull()
  }

  /** Returns true when microphone and speaker are now on a Bluetooth headset. */
  suspend fun enable(context: Context): Boolean {
    if (routed && onHeadset) return true
    if (routed) disable(context)
    val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val headset =
        runCatching {
              audio.availableCommunicationDevices.filter {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
              }.let { devices ->
                // Prefer the glasses over an unrelated headset or car audio device.
                devices.firstOrNull { RemoteControl.isGlasses(it.productName.toString()) }
                    ?: devices.singleOrNull()
              }
            }
            .getOrNull() ?: return false
    previousMode = audio.mode
    routed = true
    val accepted =
        runCatching {
              audio.mode = AudioManager.MODE_IN_COMMUNICATION
              audio.setCommunicationDevice(headset)
            }
            .getOrDefault(false)
    startKeepAlive()
    var connected = false
    try {
      connected = accepted && withTimeoutOrNull(ROUTE_TIMEOUT_MS) {
        while (audio.communicationDevice?.id != headset.id) delay(100)
        // Let the Bluetooth microphone settle before starting recognition.
        delay(450)
        audio.communicationDevice?.id == headset.id
      } == true
      onHeadset = connected
      headsetId = if (connected) headset.id else null
      return connected
    } finally {
      if (!connected) disable(context)
    }
  }

  fun disable(context: Context) {
    if (!routed) return
    keepAliveToken = null
    val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    runCatching { audio.clearCommunicationDevice() }
    runCatching { audio.mode = previousMode }
    routed = false
    onHeadset = false
    headsetId = null
  }

  /**
   * Android drops an app's call-audio route a few seconds after the app stops playing or recording
   * call audio itself. Recognition and speech run in system services, not in this process, so a
   * silent call-audio track keeps the route to the glasses open between sentences.
   */
  private fun startKeepAlive() {
    if (keepAliveToken != null) return
    val minSize =
        AudioTrack.getMinBufferSize(
            KEEP_ALIVE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
    if (minSize <= 0) return
    val track =
        try {
          AudioTrack.Builder()
              .setAudioAttributes(
                  AudioAttributes.Builder()
                      .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                      .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                      .build(),
              )
              .setAudioFormat(
                  AudioFormat.Builder()
                      .setSampleRate(KEEP_ALIVE_RATE)
                      .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                      .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                      .build(),
              )
              .setBufferSizeInBytes(minSize * 2)
              .setTransferMode(AudioTrack.MODE_STREAM)
              .build()
        } catch (e: Exception) {
          return
        }
    if (track.state != AudioTrack.STATE_INITIALIZED) {
      track.release()
      return
    }
    val token = Any()
    keepAliveToken = token
    Thread(
            {
              // 20 ms of silence per write; the blocking write paces the loop.
              val silence = ByteArray(KEEP_ALIVE_RATE / 50 * 2)
              try {
                track.play()
                while (keepAliveToken === token) {
                  if (track.write(silence, 0, silence.size) < 0) break
                }
              } catch (e: Exception) {
                // The track died with the route; the next enable() starts a new one.
              } finally {
                if (keepAliveToken === token) keepAliveToken = null
                runCatching { track.stop() }
                track.release()
              }
            },
            "call-audio-keepalive",
        )
        .apply { isDaemon = true }
        .start()
  }
}

/** Cuts a stream of text into sentences so speech can start before the answer is complete. */
class SentenceChunker {
  private val buffer = StringBuilder()

  fun push(delta: String): List<String> {
    buffer.append(delta)
    val sentences = ArrayList<String>()
    while (true) {
      val cut = boundary()
      if (cut < 0) break
      val sentence = buffer.substring(0, cut).trim()
      buffer.delete(0, cut)
      if (sentence.isNotEmpty()) sentences.add(sentence)
    }
    return sentences
  }

  fun flush(): String? {
    val rest = buffer.toString().trim()
    buffer.setLength(0)
    return rest.ifEmpty { null }
  }

  /** Index just past the first sentence end, or -1. "3.5" and very short fragments do not split. */
  private fun boundary(): Int {
    for (i in buffer.indices) {
      val ch = buffer[i]
      val end =
          ch == '\n' ||
              ((ch == '.' || ch == '!' || ch == '?' || ch == '…') &&
                  i + 1 < buffer.length &&
                  buffer[i + 1].isWhitespace())
      if (end && i + 1 >= MIN_SENTENCE) return i + 1
    }
    return -1
  }

  private companion object {
    const val MIN_SENTENCE = 12
  }
}
