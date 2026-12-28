package com.keonyrus.tupovision

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.browser.customtabs.CustomTabsIntent
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.selectors.AutoDeviceSelector
import com.meta.wearable.dat.core.selectors.DeviceSelector
import com.meta.wearable.dat.core.types.Permission
import com.meta.wearable.dat.core.types.PermissionStatus
import com.meta.wearable.dat.core.types.RegistrationState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

const val DEFAULT_MODEL = "gpt-6.2-sol"
const val DEFAULT_GEMINI_MODEL = "gemini-3.8-flash"

/** Shown until the account's own list is read from the API. */
val FALLBACK_MODELS: List<String> = listOf(DEFAULT_MODEL, "gpt-6.1-sol", "gpt-6-sol")

enum class Phase(val label: String) {
  IDLE("Stopped"),
  CONNECTING("Connecting"),
  LISTENING("Listening"),
  REVIEWING("Review speech"),
  CAPTURING("Taking photo"),
  THINKING("Thinking"),
  SPEAKING("Speaking"),
  PAUSED("Paused"),
}

data class UiState(
    val metaInstalled: Boolean = false,
    val permissionsGranted: Boolean = false,
    val registration: String = "—",
    val registered: Boolean = false,
    val deviceCount: Int = 0,
    val hasActiveDevice: Boolean = false,
    val signedIn: Boolean = false,
    val loginInProgress: Boolean = false,
    val running: Boolean = false,
    val phase: Phase = Phase.IDLE,
    val sessionState: String = "—",
    val cameraStatus: String = "Camera off",
    val partial: String = "",
    val question: String = "",
    val answer: String = "",
    val latencyMs: Long? = null,
    val frame: Bitmap? = null,
    val error: String? = null,
    val model: String = DEFAULT_MODEL,
    val models: List<String> = FALLBACK_MODELS,
    val glassesMic: Boolean = true,
    val speechRate: Float = 0.85f,
    val geminiModel: String = DEFAULT_GEMINI_MODEL,
    val wakeWord: String = "",
    val language: String = "en-IN",
    val audioStatus: String = "Microphone idle",
    val reviewVoice: Boolean = true,
    val fullResolution: Boolean = false,
    val pendingTranscript: String = "",
    val confidence: Float? = null,
    /** True: Gemini API. False: ChatGPT plan. Both use the same still-photo workflow. */
    val liveMode: Boolean = false,
    val geminiKeySet: Boolean = false,
    /** A gesture on the glasses starts and stops the conversation. Not kept across restarts. */
    val standby: Boolean = false,
    val standbyAudio: String = "",
    /** Whether the user has granted the access needed to watch other apps' media sessions. */
    val mediaAccess: Boolean = false,
    val triggerPackage: String = MediaWatch.DEFAULT_TRIGGER,
    val log: List<String> = emptyList(),
)

/**
 * The whole assistant: glasses session and camera, the listen → ask → speak loop, and the state the
 * screen shows. It outlives the activity so the conversation continues with the screen off.
 * Everything here runs on the main thread unless a block says otherwise.
 */
object Engine {
  private const val TAG = "MetaVision"
  private const val PREFS = "settings"
  private const val META_AI_PACKAGE = "com.facebook.stella"
  private const val MAX_HISTORY = 6
  private const val MAX_LOG = 200
  private const val GEMINI_KEY = "gemini_api_key"

  val REQUIRED_PERMISSIONS: Array<String> =
      arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.RECORD_AUDIO)

  private lateinit var app: Application
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val _state = MutableStateFlow(UiState())
  val state: StateFlow<UiState> = _state.asStateFlow()

  private val logLines = ArrayDeque<String>()
  private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)

  // Glasses
  private var wearablesReady = false
  private val selector: DeviceSelector by lazy { AutoDeviceSelector() }
  private var startJob: Job? = null
  private var closingTurn: Job? = null
  private var listenJob: Job? = null
  private var serviceStarted = false

  // Voice
  private var stt: Stt? = null
  private var tts: Tts? = null
  private var voiceActive = false
  private var turnJob: Job? = null
  private var errorStreak = 0
  private val history = ArrayDeque<Turn>()

  // ---- setup ----

  fun attach(application: Application) {
    app = application
    val prefs = prefs()
    update {
      it.copy(
          signedIn = ChatGptAuth.isSignedIn(app),
          model = prefs.getString("model", DEFAULT_MODEL) ?: DEFAULT_MODEL,
          glassesMic = prefs.getBoolean("glasses_mic", true),
          speechRate = prefs.getFloat("speech_rate", 0.85f).coerceIn(0.5f, 1.3f),
          geminiModel = prefs.getString("gemini_model", DEFAULT_GEMINI_MODEL) ?: DEFAULT_GEMINI_MODEL,
          wakeWord = prefs.getString("wake_word", "") ?: "",
          language = prefs.getString("language", "en-IN") ?: "en-IN",
          reviewVoice = prefs.getBoolean("review_voice", true),
          fullResolution = prefs.getBoolean("full_resolution", false),
          geminiKeySet = SecureStore.get(app, GEMINI_KEY) != null,
          liveMode = prefs.getBoolean("live_mode", false),
          triggerPackage =
              prefs.getString("trigger_package", null) ?: MediaWatch.DEFAULT_TRIGGER,
      )
    }
    refreshEnvironment()
    if (_state.value.signedIn) refreshModels()
  }

  /** Re-reads what can change while the app is in the background: installs and permissions. */
  fun refreshEnvironment() {
    val metaInstalled =
        runCatching { app.packageManager.getPackageInfo(META_AI_PACKAGE, 0) }.isSuccess
    val granted =
        REQUIRED_PERMISSIONS.all {
          app.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
    update {
      it.copy(
          metaInstalled = metaInstalled,
          permissionsGranted = granted,
          mediaAccess = MediaWatch.hasAccess(app),
      )
    }
    if (granted) ensureWearables()
  }

  /** The SDK may only be touched after Bluetooth permission is granted. */
  private fun ensureWearables() {
    if (wearablesReady) return
    wearablesReady = true
    Wearables.initialize(app).onFailure { error, _ ->
      log("Glasses SDK failed to start: ${error.description}")
    }
    scope.launch {
      Wearables.registrationState.collect { value ->
        update {
          it.copy(
              registration = value.toString(),
              registered = value == RegistrationState.REGISTERED,
          )
        }
      }
    }
    scope.launch {
      Wearables.devices.collect { devices -> update { it.copy(deviceCount = devices.size) } }
    }
    scope.launch {
      selector.activeDeviceFlow().collect { device ->
        update { it.copy(hasActiveDevice = device != null) }
      }
    }
  }

  fun register(activity: Activity) {
    if (!wearablesReady) {
      fail("Grant the Bluetooth and microphone permissions first")
      return
    }
    Wearables.startRegistration(activity)
  }

  fun unregister(activity: Activity) {
    if (wearablesReady) Wearables.startUnregistration(activity)
  }

  // ---- ChatGPT ----

  private var loginJob: Job? = null

  /** A second call while a sign-in is pending drops it and starts a fresh one. */
  fun signIn(activity: Activity) {
    loginJob?.cancel()
    update { it.copy(loginInProgress = true, error = null) }
    val job =
        scope.launch(start = CoroutineStart.LAZY) {
          try {
            ChatGptAuth.login(
                context = app,
                openBrowser = { url -> openInBrowser(activity, url) },
                onCodeReceived = { bringToFront() },
                log = { message -> log(message) },
            )
            update { it.copy(signedIn = true) }
            log("ChatGPT connected")
            bringToFront()
            refreshModels()
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            val offline = e is java.net.UnknownHostException || e is java.net.ConnectException
            if (offline) {
              // Measured before returning to the screen, so it shows what the app saw.
              log("Network as the app sees it: " + NetDiag.report(app))
              fail(
                  "ChatGPT sign-in: the browser signed in, but the app itself could not reach " +
                      "auth.openai.com. Details are in the log below.",
              )
            } else {
              fail("ChatGPT sign-in: ${e.message}")
            }
            bringToFront()
          } finally {
            if (loginJob === coroutineContext[Job]) update { it.copy(loginInProgress = false) }
          }
        }
    loginJob = job
    job.start()
  }

  fun signOut() {
    if (_state.value.running) stop()
    ChatGptAuth.signOut(app)
    update { it.copy(signedIn = false) }
    log("Signed out of ChatGPT. You can also revoke the app in ChatGPT settings.")
  }

  private fun openInBrowser(activity: Activity, url: Uri) {
    try {
      CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(activity, url)
    } catch (e: Exception) {
      activity.startActivity(Intent(Intent.ACTION_VIEW, url))
    }
  }

  /** Closes the sign-in tab by returning to the app's own screen. */
  private fun bringToFront() {
    runCatching {
      app.startActivity(
          Intent(app, MainActivity::class.java)
              .addFlags(
                  Intent.FLAG_ACTIVITY_NEW_TASK or
                      Intent.FLAG_ACTIVITY_CLEAR_TOP or
                      Intent.FLAG_ACTIVITY_SINGLE_TOP,
              ),
      )
    }
  }

  private fun refreshModels() {
    scope.launch {
      try {
        val token = ChatGptAuth.accessToken(app)
        val ids = Responses.listModels(token).filter { it.startsWith("gpt") }
        if (ids.isNotEmpty()) {
          update { state ->
            state.copy(
                models = ids,
                model = if (state.model in ids) state.model else pickDefault(ids),
            )
          }
          log("Models available on your plan: ${ids.size}")
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        log("Could not load the model list: ${e.message}")
      }
    }
  }

  private fun pickDefault(ids: List<String>): String =
      ids.firstOrNull { it == DEFAULT_MODEL } ?: ids.firstOrNull { "sol" in it } ?: ids.first()

  // ---- settings ----

  fun setModel(value: String) {
    update { it.copy(model = value) }
    prefs().edit().putString("model", value).apply()
  }

  fun setGlassesMic(value: Boolean) {
    update { it.copy(glassesMic = value) }
    prefs().edit().putBoolean("glasses_mic", value).apply()
  }

  fun setReviewVoice(value: Boolean) {
    update { it.copy(reviewVoice = value) }
    prefs().edit().putBoolean("review_voice", value).apply()
  }

  fun setFullResolution(value: Boolean) {
    update { it.copy(fullResolution = value) }
    prefs().edit().putBoolean("full_resolution", value).apply()
  }

  fun setSpeechRate(value: Float) {
    val rate = value.coerceIn(0.5f, 1.3f)
    update { it.copy(speechRate = rate) }
    prefs().edit().putFloat("speech_rate", rate).apply()
    tts?.setRate(rate)
  }

  fun setGeminiModel(value: String) {
    update { it.copy(geminiModel = value) }
    prefs().edit().putString("gemini_model", value).apply()
  }

  fun setWakeWord(value: String) {
    update { it.copy(wakeWord = value) }
    prefs().edit().putString("wake_word", value).apply()
  }

  fun setLanguage(value: String) {
    update { it.copy(language = value) }
    prefs().edit().putString("language", value).apply()
  }

  fun setLiveMode(value: Boolean) {
    update { it.copy(liveMode = value) }
    prefs().edit().putBoolean("live_mode", value).apply()
  }

  /** The key stays on this phone, encrypted; it is only ever sent to Google. */
  fun setGeminiKey(value: String) {
    val key = value.trim()
    if (key.isEmpty()) return
    SecureStore.put(app, GEMINI_KEY, key)
    update { it.copy(geminiKeySet = true) }
    setLiveMode(true)
    log("Gemini key saved")
  }

  fun clearGeminiKey() {
    if (_state.value.running && _state.value.liveMode) stop()
    SecureStore.put(app, GEMINI_KEY, null)
    update { it.copy(geminiKeySet = false) }
    setLiveMode(false)
    log("Gemini key deleted")
  }

  fun setTriggerPackage(value: String) {
    update { it.copy(triggerPackage = value) }
    prefs().edit().putString("trigger_package", value).apply()
  }

  /**
   * Must be switched on from the screen: the background service has to start while the app is
   * visible to be allowed to use the microphone later, when a gesture starts the conversation.
   */
  fun setStandby(value: Boolean) {
    if (value == _state.value.standby) return
    if (!value) {
      MediaWatch.stop()
      update { it.copy(standby = false, standbyAudio = "") }
      if (!_state.value.running && serviceStarted) {
        KeepAliveService.stop(app)
        serviceStarted = false
      }
      log("Standby off")
      return
    }
    if (!wearablesReady) {
      fail("Grant the Bluetooth and microphone permissions first")
      return
    }
    // Standby follows one audio device, so a car or other headphones cannot set it off.
    val glasses = MediaWatch.bluetoothOutputs(app).firstOrNull()
    if (glasses == null) {
      fail("Put the glasses on first: standby follows the Bluetooth audio device in use now")
      return
    }
    if (!MediaWatch.start(app, _state.value.triggerPackage.trim(), glasses)) {
      fail("Standby needs notification access. Grant it with the button under the switch.")
      return
    }
    try {
      if (!serviceStarted) KeepAliveService.start(app)
      serviceStarted = true
    } catch (e: Exception) {
      MediaWatch.stop()
      fail("Could not start standby: ${e.message}")
      return
    }
    update { it.copy(standby = true, standbyAudio = glasses) }
    log("Standby on, watching ${_state.value.triggerPackage.trim()} while music goes to $glasses")
  }

  /** Called when the standby gesture arrives from the glasses. */
  fun toggleFromGesture() {
    if (_state.value.running) {
      log("Gesture: stopping")
      MediaWatch.beep(starting = false)
      stop()
    } else {
      log("Gesture: starting")
      MediaWatch.beep(starting = true)
      start(null)
    }
  }

  fun clearError() {
    update { it.copy(error = null) }
  }

  fun logText(): String = synchronized(logLines) { logLines.joinToString("\n") }

  // ---- conversation: glasses side ----

  /**
   * Starts the conversation. [requestPermission] opens the Meta AI app to ask for camera access,
   * which needs the activity, so the screen passes it in. A start from a gesture has no screen
   * and passes null; camera access must already have been granted then.
   */
  fun start(requestPermission: (suspend (Permission) -> PermissionStatus)?) {
    if (_state.value.running) return
    if (_state.value.liveMode && !_state.value.geminiKeySet) {
      fail("Save a Gemini API key first")
      return
    }
    if (!_state.value.liveMode && !_state.value.signedIn) {
      fail("Sign in to ChatGPT first")
      return
    }
    if (!wearablesReady) {
      fail("Grant the Bluetooth and microphone permissions first")
      return
    }
    update { it.copy(running = true, phase = Phase.CONNECTING, error = null) }
    startJob = scope.launch {
      closingTurn?.join()
      closingTurn = null
      var granted = false
      Wearables.checkPermissionStatus(Permission.CAMERA)
          .onSuccess { status ->
            granted = status == PermissionStatus.Granted
            // A start from the glasses cannot ask, so the answer itself is worth seeing.
            if (requestPermission == null) log("Gesture: Meta AI reports camera access as $status")
          }
          .onFailure { error, _ -> log("Camera permission check: ${error.description}") }
      if (!granted && requestPermission != null) {
        granted = requestPermission(Permission.CAMERA) == PermissionStatus.Granted
      }
      if (!_state.value.running) return@launch
      if (!granted) {
        if (requestPermission == null) MediaWatch.beep(starting = false)
        fail(
            if (requestPermission == null) {
              "No standing camera access. Start once from the app and pick Always allow in Meta AI."
            } else {
              "Meta AI did not grant access to the glasses camera"
            },
        )
        shutdown()
        return@launch
      }
      try {
        if (!serviceStarted) KeepAliveService.start(app)
        serviceStarted = true
      } catch (e: Exception) {
        log("Could not start background mode: ${e.message}")
      }
      startVoice()
    }
  }

  fun stop() {
    if (!_state.value.running) return
    log("Stopped")
    shutdown()
  }

  private fun shutdown() {
    voiceActive = false
    startJob?.cancel()
    startJob = null
    listenJob?.cancel()
    listenJob = null
    turnJob?.let { closingTurn = it; it.cancel() }
    turnJob = null
    stt?.destroy()
    stt = null
    tts?.stop()
    AudioRouter.disable(app)
    history.clear()
    // In standby the service stays up, waiting for the next gesture.
    if (serviceStarted && !_state.value.standby) {
      KeepAliveService.stop(app)
      serviceStarted = false
    }
    update {
      it.copy(
          running = false,
          phase = Phase.IDLE,
          partial = "",
          sessionState = "—",
          cameraStatus = "Camera off",
          audioStatus = "Microphone idle",
          pendingTranscript = "",
          confidence = null,
          frame = null,
      )
    }
  }

  // ---- conversation: voice side ----

  private suspend fun restoreAudio() {
    val settings = _state.value
    val routed = try {
      settings.glassesMic && AudioRouter.enable(app)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      log("Bluetooth audio setup failed: ${e.message}")
      AudioRouter.disable(app)
      false
    }
    if (!voiceActive) return
    update { it.copy(audioStatus = if (routed) "Glasses audio connected" else if (settings.glassesMic) "Phone microphone (fallback)" else "Phone microphone") }
    if (settings.glassesMic && !routed) log("Glasses audio unavailable; using phone audio")
    val speech = tts ?: Tts(app) { ok -> if (!ok) log("Text-to-speech failed to start") }.also { tts = it }
    withTimeoutOrNull(3000) { while (!speech.ready) delay(50) }
    if (!speech.configure(speechLanguage(), routed, settings.speechRate)) {
      log("The phone has no text-to-speech voice for ${speechLanguage()}")
    }
  }

  private suspend fun startVoice() {
    if (voiceActive) return
    voiceActive = true
    restoreAudio()
    if (!voiceActive) return
    val recognizer = stt ?: Stt(app, sttCallbacks).also { stt = it }
    if (!recognizer.isAvailable()) {
      fail("This phone has no speech recognition service")
      shutdown()
      return
    }
    listen()
  }

  private fun listen() {
    if (!voiceActive) return
    listenJob?.cancel()
    listenJob = null
    update {
      it.copy(phase = if (it.pendingTranscript.isNotBlank()) Phase.REVIEWING else Phase.LISTENING,
          partial = "", cameraStatus = "Camera off", sessionState = "Camera closed")
    }
    try {
      stt?.start(speechLanguage())
    } catch (e: Exception) {
      log("Speech recognition did not start: ${e.message}")
      listenAfter(1000)
    }
  }

  private fun speechLanguage(): String =
      _state.value.language.ifBlank { "en-IN" }

  private fun listenAfter(delayMs: Long) {
    listenJob?.cancel()
    listenJob = scope.launch {
      delay(delayMs)
      listenJob = null
      if (voiceActive && turnJob?.isActive != true) listen()
    }
  }

  private val sttCallbacks =
      object : Stt.Callbacks {
        override fun onSpeechStart() {}

        override fun onPartial(text: String) {
          update { it.copy(partial = text) }
        }

        override fun onFinal(text: String, confidence: Float?) {
          errorStreak = 0
          onUtterance(text, confidence)
        }

        override fun onError(code: Int) {
          when (code) {
            // Nobody spoke: just listen again.
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> listenAfter(350)
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
              stt?.cancel()
              listenAfter(500)
            }
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
              fail("No access to the microphone")
              shutdown()
            }
            else -> {
              errorStreak += 1
              log("Speech recognition error $code")
              listenAfter(if (errorStreak > 5) 3000 else 800)
            }
          }
        }
      }

  /** Only a complete, final, standalone "photo" result can request the camera. */
  private fun command(text: String): String =
      text.trim().trim('.', ',', '!', '?', ' ', '…').lowercase(Locale.ROOT)

  private fun onUtterance(text: String, confidence: Float?) {
    if (!voiceActive || turnJob?.isActive == true) return
    val heard = text.trim()
    if (heard.isEmpty()) {
      listenAfter(350)
      return
    }
    log("Speech result: confidence=" + (confidence?.let { "%.2f".format(Locale.US, it) } ?: "unavailable"))
    if (command(heard) == "photo") {
      if (confidence != null && confidence < 0.55f) {
        speakThenListen("I didn't catch that clearly. Please say photo again.")
      } else {
        update { it.copy(pendingTranscript = "", confidence = null, phase = Phase.LISTENING) }
        submit("Describe this photo and read any visible text accurately.", true)
      }
      return
    }
    if (_state.value.phase == Phase.REVIEWING) {
      if (confidence != null && confidence < 0.55f) {
        speakThenListen("I didn't catch that. Say send or repeat.")
      } else when (command(heard)) {
        "send", "confirm" -> confirmPending()
        "repeat", "cancel" -> retryPending()
        else -> speakThenListen("Say send or repeat.")
      }
      return
    }
    var question = heard
    val wakeWord = _state.value.wakeWord.trim()
    if (wakeWord.isNotEmpty()) {
      val prefix = Regex("^" + Regex.escape(wakeWord) + """(?:[\s,.!?]+|$)""", RegexOption.IGNORE_CASE)
      val match = prefix.find(heard)
      if (match == null) {
        listenAfter(350)
        return
      }
      question = heard.substring(match.range.last + 1).trim()
      if (question.isEmpty()) {
        listenAfter(350)
        return
      }
    }
    // No partial transcripts or guessed words are ever sent to the AI.
    if (_state.value.reviewVoice || confidence == null || confidence < 0.65f) {
      update { it.copy(pendingTranscript = question, confidence = confidence, partial = "") }
      speakThenListen("I heard: $question. Say send or repeat.")
    } else {
      submit(question, false)
    }
  }

  private fun speakThenListen(message: String) {
    stt?.cancel()
    listenJob?.cancel()
    update { it.copy(phase = Phase.SPEAKING, partial = "") }
    turnJob = scope.launch {
      tts?.speak(message)
      awaitSpeechEnd()
      if (voiceActive) listen()
    }
  }

  fun editPendingTranscript(text: String) {
    if (_state.value.phase == Phase.REVIEWING) update { it.copy(pendingTranscript = text) }
  }

  fun confirmPending() {
    if (_state.value.phase != Phase.REVIEWING || turnJob?.isActive == true) return
    val question = _state.value.pendingTranscript.trim()
    if (question.isEmpty()) return
    update { it.copy(pendingTranscript = "", confidence = null, phase = Phase.LISTENING) }
    submit(question, false)
  }

  fun retryPending() {
    if (_state.value.phase != Phase.REVIEWING || turnJob?.isActive == true) return
    stt?.cancel()
    update { it.copy(pendingTranscript = "", confidence = null, partial = "", phase = Phase.LISTENING) }
    speakThenListen("Please say your question again.")
  }

  fun submit(question: String, withPhoto: Boolean) {
    if (!_state.value.running || !voiceActive ||
        _state.value.phase != Phase.LISTENING || turnJob?.isActive == true) return
    if (question.isBlank() && !withPhoto) return
    listenJob?.cancel()
    stt?.cancel()
    turnJob = scope.launch { runTurn(question.trim().ifEmpty { "Describe this photo." }, withPhoto) }
  }

  /** Release the Bluetooth call route and start a fresh, official still-camera session. */
  private suspend fun captureRequestedPhoto(): ByteArray {
    stt?.destroy()
    AudioRouter.disable(app)
    update { it.copy(audioStatus = "Audio paused for photo", sessionState = "Opening camera") }
    try {
      delay(750)
      val image = StillCapture.take(selector, _state.value.fullResolution) { stage ->
        log(stage)
        update { it.copy(cameraStatus = stage, sessionState = stage) }
      }
      return withContext(Dispatchers.Default) {
        Frames.photoToJpeg(image) ?: error("The photo could not be decoded")
      }
    } finally {
      if (voiceActive && currentCoroutineContext().isActive) {
        update { it.copy(cameraStatus = "Camera off", sessionState = "Camera closed", audioStatus = "Reconnecting audio") }
        restoreAudio()
      }
    }
  }

  private suspend fun runTurn(question: String, withPhoto: Boolean) {
    val startedAt = SystemClock.elapsedRealtime()
    update {
      it.copy(
          phase = if (withPhoto) Phase.CAPTURING else Phase.THINKING,
          cameraStatus = if (withPhoto) "Taking one photo" else "Camera off",
          frame = null,
          question = question,
          answer = "",
          partial = "",
          latencyMs = null,
          error = null,
      )
    }

    val jpeg = if (withPhoto) {
      try {
        captureRequestedPhoto()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        fail("Photo unavailable: ${e.message ?: "Unknown error"}. Keep the glasses connected and camera unobstructed, then say photo again.")
        update { it.copy(cameraStatus = "Camera off", phase = Phase.SPEAKING) }
        tts?.speak("I couldn't take a photo. Check your glasses, then say photo again.")
        awaitSpeechEnd()
        listen()
        return
      }
    } else null
    val preview = withContext(Dispatchers.Default) { jpeg?.let { Frames.preview(it) } }
    update { it.copy(frame = preview, cameraStatus = "Camera off", phase = Phase.THINKING) }
    if (jpeg != null) log("One still photo attached to the request")

    val answer = StringBuilder()
    val chunker = SentenceChunker()
    var spoke = false
    fun say(sentence: String) {
      val clean = cleanForSpeech(sentence)
      if (clean.isEmpty()) return
      if (!spoke) {
        spoke = true
        val latency = SystemClock.elapsedRealtime() - startedAt
        update { it.copy(phase = Phase.SPEAKING, latencyMs = latency) }
      }
      tts?.speak(clean)
    }

    try {
      val settings = _state.value
      if (settings.liveMode) {
        val key = SecureStore.get(app, GEMINI_KEY) ?: error("Save a Gemini API key first")
        val reply = GeminiClient.generate(key, settings.geminiModel, instructions(jpeg != null), history.toList(), question, jpeg)
        answer.append(reply)
        update { it.copy(answer = reply) }
        chunker.push(reply).forEach { say(it) }
      } else {
      var forceRefresh = false
      var effort: String? = "low"
      var tries = 0
      while (true) {
        tries += 1
        try {
          val token = ChatGptAuth.accessToken(app, forceRefresh)
          val body =
              Responses.buildBody(
                  model = settings.model,
                  instructions = instructions(jpeg != null),
                  history = history.toList(),
                  question = question,
                  jpeg = jpeg,
                  reasoningEffort = effort,
              )
          Responses.stream(token, body).collect { delta ->
            answer.append(delta)
            update { it.copy(answer = answer.toString()) }
            chunker.push(delta).forEach { say(it) }
          }
          break
        } catch (e: ApiException) {
          val canRetry = tries < 3 && answer.isEmpty()
          if (canRetry && e.status == 401) {
            forceRefresh = true
            continue
          }
          // Not every model takes a reasoning effort; ask again without it.
          val aboutReasoning = (e.message ?: "").contains("reasoning", ignoreCase = true)
          if (canRetry && e.status == 400 && effort != null && aboutReasoning) {
            effort = null
            continue
          }
          throw e
        }
      }
      }
      chunker.flush()?.let { say(it) }

      val text = answer.toString().trim()
      if (text.isNotEmpty()) {
        history.addLast(Turn(question, text))
        while (history.size > MAX_HISTORY) history.removeFirst()
      }
      awaitSpeechEnd()
    } catch (e: CancellationException) {
      throw e
    } catch (e: AuthException) {
      fail(e.message ?: "Sign in to ChatGPT")
      update { it.copy(signedIn = ChatGptAuth.isSignedIn(app)) }
      shutdown()
      return
    } catch (e: Exception) {
      val limit = e is ApiException && e.status == 429
      fail(
          if (limit) "Assistant rate or usage limit reached."
          else "${if (_state.value.liveMode) "Gemini" else "ChatGPT"} request failed: ${e.message}",
      )
      tts?.speak(spokenError(limit))
      awaitSpeechEnd()
    }
    listen()
  }

  /** Spoken in the recognition language; the text-to-speech voice cannot read another one. */
  private fun spokenError(limit: Boolean): String {
    val russian = speechLanguage().startsWith("ru", ignoreCase = true)
    return when {
      limit && russian -> "Лимит подписки исчерпан."
      limit -> "Plan limit reached."
      russian -> "Ошибка запроса."
      else -> "Request failed."
    }
  }

  /** Listening must not start while the answer is still playing, or it would hear itself. */
  private suspend fun awaitSpeechEnd() {
    val speech = tts ?: return
    delay(200)
    if (withTimeoutOrNull(180_000L) { while (speech.isSpeaking) delay(100); true } != true) speech.stop()
    delay(350)
  }

  private fun instructions(hasImage: Boolean): String {
    val picture =
        if (hasImage) {
          "One explicitly requested still photo from the glasses is attached to the question: it is what the user " +
              "sees right now. Use it when the question is about what is in front of them, and " +
              "do not describe it unasked. If what they ask about is not visible or not " +
              "legible in the photo, say so."
        } else {
          "No photo was requested for this turn. If the question is about what is in front of " +
              "the user, say that you cannot see it."
        }
    return "You are a voice assistant in smart glasses. The user talks to you out loud and your " +
        "answer is read aloud. Answer in the language of the question, briefly and to the " +
        "point: one to three sentences unless asked for more. No lists, markup, emoji or links. " +
        picture
  }

  private fun cleanForSpeech(text: String): String =
      text.replace(Regex("[*#`_>|]"), "").replace(Regex("\\s+"), " ").trim()

  // ---- plumbing ----

  private fun prefs(): SharedPreferences = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

  private fun update(block: (UiState) -> UiState) {
    _state.update(block)
  }

  private fun fail(message: String) {
    log(message)
    update { it.copy(error = message) }
  }

  /** Safe from any thread. The log is on screen because there is no other way to see inside. */
  fun log(message: String) {
    Log.i(TAG, message)
    val snapshot =
        synchronized(logLines) {
          logLines.addLast("${clock.format(Date())}  $message")
          while (logLines.size > MAX_LOG) logLines.removeFirst()
          logLines.toList()
        }
    update { it.copy(log = snapshot) }
  }
}
