package com.keonyrus.tupovision

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject

/**
 * One connection to the Gemini Live API: microphone audio and camera frames go up, the model's
 * voice comes down, all over a single WebSocket. The model hears and speaks by itself, so there is
 * no separate speech recognition or synthesis and the user can interrupt it by talking.
 *
 * Wire format follows https://ai.google.dev/api/live. A connection lives for about ten minutes;
 * the owner reconnects with the resumption handle to keep the conversation.
 *
 * Callbacks arrive on background threads.
 */
class GeminiLive(
    private val network: GeminiNetwork,
    private val selectedModel: String,
    private val apiKey: String,
    private val instructions: String,
    /** A tag such as fr-FR. It keeps the voice from drifting into another language. */
    private val language: String,
    private val resumeHandle: String?,
    /** False sends only the fields every Live model accepts, as a fallback when setup is refused. */
    private val fullSetup: Boolean,
    /** Lets the model speak first when the picture shows what it was asked to look out for. */
    val watching: Boolean,
    /** When false the microphone is silenced while the model speaks, for setups with echo. */
    private val bargeIn: Boolean,
    private val inputDevice: AudioDeviceInfo?,
    private val callAudio: Boolean,
    private val feed: VideoFeed,
    private val events: Events,
) {
  interface Events {
    fun onReady()

    fun onUserText(delta: String)

    fun onModelText(delta: String)

    fun onModelSpeaking(speaking: Boolean)

    fun onTurnComplete()

    /** What Google counted for one answer. The free tier is limited per minute. */
    fun onTokens(count: Int)

    fun onResumeHandle(handle: String)

    fun onGoAway()

    fun onFrameSent(jpeg: ByteArray)

    /** Reported once, after two seconds of sound: where it comes from and how loud it was. */
    fun onMicrophone(bluetooth: Boolean, peak: Int)

    fun onClosed(reason: String, wasReady: Boolean)

    fun onLog(message: String)
  }

  companion object {
    const val MODEL = "gemini-4-live"
    /** The default before, and still a good second choice. */
    const val PREVIOUS_MODEL = "gemini-3.8-live"
    /** Tried in this order, before any other Live model of the account. */
    val KNOWN_MODELS = listOf(MODEL, PREVIOUS_MODEL, "gemini-live-1")
    /** Other models refuse proactive video: https://aistudio.google.com/docs/live-api/capabilities. */
    private val WATCHING_MODELS = setOf(MODEL, "gemini-live-1")

    fun canWatch(model: String) = model in WATCHING_MODELS

    private const val URL =
        "wss://generativelanguage.googleapis.com/ws/" +
            "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

    /** The first message. [full] adds what a model may refuse: language, transcripts, resumption. */
    fun setupMessage(model: String, instructions: String, language: String, resumeHandle: String?,
        full: Boolean, watching: Boolean = false): String {
      val generation = JSONObject().put("responseModalities", JSONArray().put("AUDIO"))
      if (full && language.isNotBlank()) {
        generation.put("speechConfig", JSONObject().put("languageCode", language))
      }
      val setup = JSONObject()
          .put("model", "models/$model")
          .put("generationConfig", generation)
          .put("systemInstruction",
              JSONObject().put("parts", JSONArray().put(JSONObject().put("text", instructions))))
      if (full) {
        setup.put("inputAudioTranscription", JSONObject())
            .put("outputAudioTranscription", JSONObject())
            // Without compression a session with video ends after two minutes.
            .put("contextWindowCompression", JSONObject().put("slidingWindow", JSONObject()))
            .put("sessionResumption",
                if (resumeHandle != null) JSONObject().put("handle", resumeHandle) else JSONObject())
        // Off unless asked for. Proactive video is only accepted together with proactive audio.
        if (watching) setup.put("proactivity",
            JSONObject().put("proactiveAudio", true).put("proactiveVideo", true))
      }
      return JSONObject().put("setup", setup).toString()
    }

    private const val MIC_RATE = 16000
    private const val VOICE_RATE = 24000
    // 40 ms of 16-bit mono audio per message.
    private const val MIC_CHUNK_BYTES = MIC_RATE / 25 * 2
    // The API takes at most one video frame per second.
    private const val FRAME_INTERVAL_MS = 1000L
    private const val PREVIEW_EVERY = 5

    private val client: OkHttpClient by lazy {
      OkHttpClient.Builder()
          .connectTimeout(15, TimeUnit.SECONDS)
          .readTimeout(0, TimeUnit.MILLISECONDS)
          // Otherwise a Wi-Fi network without Internet looks like an assistant that never answers.
          .pingInterval(20, TimeUnit.SECONDS)
          .build()
    }
  }

  @Volatile private var socket: WebSocket? = null
  @Volatile private var ready = false
  @Volatile private var stopped = false
  @Volatile private var closedReported = false

  // Speech arrives faster than it plays. A full queue would drop parts of a long reading.
  private val voiceQueue = LinkedBlockingQueue<ByteArray>(15_000)
  @Volatile private var track: AudioTrack? = null
  @Volatile private var speaking = false
  // Bumped on every interruption so the player drops the chunk it is in the middle of.
  @Volatile private var playbackEpoch = 0

  private val threads = CopyOnWriteArrayList<Thread>()

  fun start() {
    val request = Request.Builder().url(Simulation.liveUrl ?: URL).header("x-goog-api-key", apiKey).build()
    socket = network.route(client).newWebSocket(request, listener)
    threads += thread("gemini-mic") { micLoop() }
    threads += thread("gemini-voice") { voiceLoop() }
    threads += thread("gemini-video") { videoLoop() }
  }

  /** Safe to call from any thread, more than once. No [Events.onClosed] follows a stop. */
  @Synchronized fun stop() {
    if (stopped) return
    stopped = true
    closedReported = true
    ready = false
    runCatching { socket?.cancel() }
    voiceQueue.clear()
    runCatching { track?.pause() }
    threads.forEach { it.interrupt() }
  }

  private fun thread(name: String, body: () -> Unit): Thread =
      Thread(
              {
                try {
                  body()
                } catch (e: InterruptedException) {
                  // stop() was called
                } catch (e: Exception) {
                  if (!stopped) reportClosed("$name: ${e.javaClass.simpleName}")
                }
              },
              name,
          )
          .apply {
            isDaemon = true
            start()
          }

  // ---- socket ----

  private val listener =
      object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
          if (stopped) webSocket.cancel()
          else webSocket.send(setupMessage(selectedModel, instructions, language, resumeHandle, fullSetup,
              watching))
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
          handle(text)
        }

        // The server sends its JSON in binary frames.
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
          handle(bytes.utf8())
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
          webSocket.close(1000, null)
          reportClosed("code $code" + if (reason.isNotEmpty()) ": $reason" else "")
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
          reportClosed("code $code" + if (reason.isNotEmpty()) ": $reason" else "")
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
          val http = response?.let { "HTTP ${it.code} " }.orEmpty()
          reportClosed(if (t is java.net.UnknownHostException) GEMINI_DNS_HELP else http + (t.message ?: t.javaClass.simpleName))
        }
      }

  @Synchronized private fun reportClosed(reason: String) {
    if (closedReported) return
    closedReported = true
    val wasReady = ready
    ready = false
    stopped = true
    runCatching { socket?.cancel() }
    voiceQueue.clear()
    threads.forEach { it.interrupt() }
    events.onClosed(reason.replace(apiKey, "[redacted]").take(180), wasReady)
  }

  private fun handle(text: String) {
    if (stopped) return
    val message = runCatching { JSONObject(text) }.getOrNull() ?: return
    if (message.has("setupComplete")) {
      ready = true
      events.onReady()
      return
    }
    val content = message.optJSONObject("serverContent")
    if (content != null) {
      if (content.optBoolean("interrupted")) interruptPlayback()
      val parts = content.optJSONObject("modelTurn")?.optJSONArray("parts")
      if (parts != null) {
        for (i in 0 until parts.length()) {
          val data = parts.optJSONObject(i)?.optJSONObject("inlineData")?.optString("data")
          if (!data.isNullOrEmpty()) voiceQueue.offer(Base64.decode(data, Base64.DEFAULT))
        }
      }
      val heard = content.optJSONObject("inputTranscription")?.optString("text")
      if (!heard.isNullOrEmpty()) events.onUserText(heard)
      val said = content.optJSONObject("outputTranscription")?.optString("text")
      if (!said.isNullOrEmpty()) events.onModelText(said)
      if (content.optBoolean("turnComplete")) events.onTurnComplete()
    }
    message.optJSONObject("usageMetadata")?.optInt("totalTokenCount")?.takeIf { it > 0 }?.let(events::onTokens)
    val resumption = message.optJSONObject("sessionResumptionUpdate")
    if (resumption != null) {
      val handle = resumption.optString("newHandle")
      if (resumption.optBoolean("resumable") && handle.isNotEmpty()) events.onResumeHandle(handle)
    }
    if (message.has("goAway")) events.onGoAway()
  }

  // ---- microphone up ----

  @SuppressLint("MissingPermission")
  private fun micLoop() {
    val minSize =
        AudioRecord.getMinBufferSize(
            MIC_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
    if (minSize <= 0) {
      reportClosed("The microphone does not support 16 kHz")
      return
    }
    // The call-audio source is the one Android runs echo cancellation on, which is what lets the
    // model keep listening while it talks.
    val record =
        AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MIC_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minSize, MIC_CHUNK_BYTES * 4),
        )
    if (record.state != AudioRecord.STATE_INITIALIZED) {
      record.release()
      reportClosed("Could not open the microphone")
      return
    }
    var echoCanceler: AcousticEchoCanceler? = null
    var noiseSuppressor: NoiseSuppressor? = null
    try {
      if (inputDevice != null) record.setPreferredDevice(inputDevice)
      if (AcousticEchoCanceler.isAvailable()) {
        echoCanceler =
            AcousticEchoCanceler.create(record.audioSessionId)?.also { it.setEnabled(true) }
      }
      if (NoiseSuppressor.isAvailable()) {
        noiseSuppressor = NoiseSuppressor.create(record.audioSessionId)?.also { it.setEnabled(true) }
      }
      record.startRecording()
      val routedTo = record.routedDevice?.productName ?: "unknown"
      events.onLog("Microphone: $routedTo")

      var peak = 0
      var chunks = 0
      val chunk = ByteArray(MIC_CHUNK_BYTES)
      val silence = ByteArray(MIC_CHUNK_BYTES)
      val head = "{\"realtimeInput\":{\"audio\":{\"mimeType\":\"audio/pcm;rate=$MIC_RATE\",\"data\":\""
      while (!stopped) {
        val read = record.read(chunk, 0, chunk.size)
        if (read < 0) { reportClosed("Microphone disconnected"); break }
        if (read == 0 || !ready) continue
        if (chunks < 50) {
          for (i in 0 until read - 1 step 2) {
            peak = maxOf(peak, abs((chunk[i + 1].toInt() shl 8) or (chunk[i].toInt() and 0xFF)))
          }
          if (++chunks == 50) events.onMicrophone(AudioRouter.bluetooth(record.routedDevice), peak)
        }
        val muted = !bargeIn && speaking
        val payload = Base64.encodeToString(if (muted) silence else chunk, 0, read, Base64.NO_WRAP)
        socket?.send("$head$payload\"}}}")
      }
    } finally {
      runCatching { record.stop() }
      runCatching { echoCanceler?.release() }
      runCatching { noiseSuppressor?.release() }
      record.release()
    }
  }

  // ---- model voice down ----

  private fun voiceLoop() {
    val minSize =
        AudioTrack.getMinBufferSize(
            VOICE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
    if (minSize <= 0) {
      reportClosed("The speaker does not support 24 kHz")
      return
    }
    val usage =
        if (callAudio) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_ASSISTANT
    val player =
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(usage)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(VOICE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            // About 200 ms: small enough that an interruption cuts the voice off quickly.
            .setBufferSizeInBytes(maxOf(minSize, VOICE_RATE * 2 / 5))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    if (player.state != AudioTrack.STATE_INITIALIZED) {
      player.release()
      reportClosed("Could not open the speaker")
      return
    }
    track = player
    try {
      player.play()
      while (!stopped) {
        val chunk = voiceQueue.poll(250, TimeUnit.MILLISECONDS)
        if (chunk == null) {
          if (speaking) {
            speaking = false
            events.onModelSpeaking(false)
          }
          continue
        }
        if (!speaking) {
          speaking = true
          events.onModelSpeaking(true)
        }
        val epoch = playbackEpoch
        var offset = 0
        while (offset < chunk.size && !stopped && epoch == playbackEpoch) {
          val written = player.write(chunk, offset, chunk.size - offset)
          if (written <= 0) break
          offset += written
        }
      }
    } finally {
      track = null
      runCatching { player.stop() }
      player.release()
    }
  }

  /** The user started talking over the model: drop everything not yet played. */
  private fun interruptPlayback() {
    playbackEpoch += 1
    voiceQueue.clear()
    val player = track ?: return
    runCatching {
      player.pause()
      player.flush()
      player.play()
    }
  }

  // ---- camera up ----

  private fun videoLoop() {
    val head = "{\"realtimeInput\":{\"video\":{\"mimeType\":\"image/jpeg\",\"data\":\""
    var lastFrame = -1L
    var sent = 0
    var misses = 0
    while (!stopped) {
      Thread.sleep(FRAME_INTERVAL_MS)
      if (!ready || (socket?.queueSize() ?: 0L) > 512_000L) continue
      // Nothing new from the glasses, nothing to send.
      val current = feed.count
      if (current == lastFrame) {
        misses += 1
        if (misses == 8 && sent == 0) events.onLog("No video from the glasses yet, the model cannot see")
        continue
      }
      val jpeg = feed.currentJpeg(68)
      if (jpeg == null) {
        misses += 1
        if (misses == 5 && sent == 0) {
          events.onLog("Frames arrive in a layout the app cannot read (${feed.info}), the model cannot see")
        }
        continue
      }
      lastFrame = current
      if (stopped || socket?.send(head + Base64.encodeToString(jpeg, Base64.NO_WRAP) + "\"}}}") != true) continue
      if (sent % PREVIEW_EVERY == 0) events.onFrameSent(jpeg)
      sent += 1
    }
  }
}
