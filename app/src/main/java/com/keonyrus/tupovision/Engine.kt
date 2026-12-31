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
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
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
  CAPTURING("Taking photo"),
  THINKING("Thinking"),
  SPEAKING("Speaking"),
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
    val historyCount: Int = 0,
    val latencyMs: Long? = null,
    val frame: Bitmap? = null,
    val error: String? = null,
    val model: String = DEFAULT_MODEL,
    val models: List<String> = FALLBACK_MODELS,
    val glassesMic: Boolean = true,
    val speechRate: Float = 0.85f,
    val geminiModel: String = DEFAULT_GEMINI_MODEL,
    val geminiLiveModel: String = GeminiLive.MODEL,
    val geminiModels: List<GeminiModel> = emptyList(),
    val loadingGemini: Boolean = false,
    val modelNotice: String = "",
    val wakeWord: String = "",
    val language: String = "en-IN",
    val audioStatus: String = "Microphone idle",
    val streaming: Boolean = false,
    val shareLive: Boolean = false,
    val requestStatus: String = "",
    val quickSnapshot: Boolean = false,
    val fullResolution: Boolean = false,
    /** True for the Gemini provider. Live audio/video also requires both opt-in switches. */
    val liveMode: Boolean = false,
    val geminiKeySet: Boolean = false,
    /** A gesture on the glasses starts and stops the conversation. Not kept across restarts. */
    val standby: Boolean = false,
    val arming: Boolean = false,
    val voiceControl: Boolean = true,
    val localQuestions: Boolean = true,
    val phoneStandby: Boolean = false,
    val speechHint: String = "",
    val touchControl: Boolean = true,
    val musicControl: Boolean = false,
    val voiceStatus: String = "",
    val touchStatus: String = "",
    val musicStatus: String = "",
    val notificationsAllowed: Boolean = true,
    /** Whether the user has granted the access needed to watch other apps' media sessions. */
    val mediaAccess: Boolean = false,
    val triggerPackage: String = MediaWatch.DEFAULT_TRIGGER,
    val log: List<String> = emptyList(),
) {
  val locked: Boolean get() = arming || standby || running
  val geminiLive: Boolean get() = liveMode && streaming && shareLive
}

/**
 * The whole assistant: glasses session and camera, the listen → ask → speak loop, and the state the
 * screen shows. It outlives the activity so the conversation continues with the screen off.
 * Everything here runs on the main thread unless a block says otherwise.
 */
object Engine {
  private const val TAG = "MetaVision"
  private const val PREFS = "settings"
  private const val META_AI_PACKAGE = "com.facebook.stella"
  private const val MAX_HISTORY = 10
  private const val MAX_LOG = 200
  private const val GEMINI_KEY = "gemini_api_key"
  private const val HISTORY_KEY = "conversation_history"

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
  private var cleanup: Job? = null
  private var armJob: Job? = null
  private var idleJob: Job? = null
  private var photoTouch: Job? = null
  private var stopListener: Job? = null
  private val gate = RemoteControl.Gate()
  private val offline by lazy { OfflineCommands(app) }
  var visible = false
  private var feed: VideoFeed? = null
  private val googleNetwork by lazy { GeminiNetwork(app) }
  private val gemini by lazy { GeminiClient(route = googleNetwork::route) }
  private var catalogJob: Job? = null
  private var live: GeminiLive? = null
  private var liveTimer: Job? = null
  private var liveHandle: String? = null
  private var liveAttempt = 0
  private var liveTurnDone = true
  private var listenJob: Job? = null
  private var serviceStarted = false

  // Voice
  private var stt: Stt? = null
  private var tts: Tts? = null
  private var voiceActive = false
  private var turnJob: Job? = null
  private val recovery = SpeechRecovery()
  private var deviceOnly = false
  private var localSpeech = false
  private var errorStreak = 0
  private val history = ArrayDeque<Turn>()

  // Only text is retained; images are never written to the conversation history.
  private fun restoreHistory() {
    history.clear()
    val saved = SecureStore.get(app, HISTORY_KEY)
    if (saved != null) {
      runCatching {
        val entries = JSONArray(saved)
        for (i in maxOf(0, entries.length() - MAX_HISTORY) until entries.length()) {
          val item = entries.getJSONObject(i)
          history.addLast(Turn(item.getString("question"), item.getString("answer")))
        }
      }.onFailure { history.clear() }
    }
    update { it.copy(historyCount = history.size) }
  }

  private fun saveHistory() {
    val entries = JSONArray()
    history.forEach { entries.put(JSONObject().put("question", it.question).put("answer", it.answer)) }
    runCatching { SecureStore.put(app, HISTORY_KEY, if (history.isEmpty()) null else entries.toString()) }
        .onFailure { log("Could not save conversation history on this phone.") }
    update { it.copy(historyCount = history.size) }
  }

  private fun clearHistoryInternal() {
    history.clear()
    saveHistory()
    update { it.copy(question = "", answer = "", partial = "", frame = null) }
  }

  /** Clear only while stopped, so an in-flight request cannot restore a just-cleared turn. */
  fun clearHistory() {
    if (_state.value.locked) return
    clearHistoryInternal()
    log("Conversation history cleared")
  }

  // ---- setup ----

  fun attach(application: Application) {
    app = application
    restoreHistory()
    val prefs = prefs()
    update {
      it.copy(
          signedIn = ChatGptAuth.isSignedIn(app),
          model = prefs.getString("model", DEFAULT_MODEL) ?: DEFAULT_MODEL,
          glassesMic = prefs.getBoolean("glasses_mic", true),
          speechRate = prefs.getFloat("speech_rate", 0.85f).coerceIn(0.5f, 1.3f),
          geminiLiveModel = prefs.getString("gemini_live_model", GeminiLive.MODEL) ?: GeminiLive.MODEL,
          geminiModel = prefs.getString("gemini_model", DEFAULT_GEMINI_MODEL) ?: DEFAULT_GEMINI_MODEL,
          wakeWord = prefs.getString("wake_word", "") ?: "",
          language = prefs.getString("language", "en-IN") ?: "en-IN",
          streaming = prefs.getBoolean("continuous_video", false),
          shareLive = prefs.getBoolean("gemini_live_video", false),
          quickSnapshot = prefs.getBoolean("quick_snapshot", false),
          fullResolution = prefs.getBoolean("full_resolution", false),
          geminiKeySet = SecureStore.get(app, GEMINI_KEY) != null,
          liveMode = prefs.getBoolean("live_mode", false),
          localQuestions = prefs.getBoolean("local_questions", true),
          phoneStandby = prefs.getBoolean("phone_standby", false),
          voiceControl = prefs.getBoolean("voice_control", true),
          touchControl = prefs.getBoolean("touch_control", true),
          musicControl = prefs.getBoolean("music_control", false),
          triggerPackage =
              prefs.getString("trigger_package", null) ?: MediaWatch.DEFAULT_TRIGGER,
      )
    }
    refreshEnvironment()
    if (_state.value.signedIn && !_state.value.liveMode) refreshModels()
    if (_state.value.liveMode && _state.value.geminiKeySet) refreshGeminiModels()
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
          notificationsAllowed = KeepAliveService.notificationsAllowed(app),
      )
    }
    if (granted) ensureWearables()
    if (_state.value.standby && (!granted || !_state.value.notificationsAllowed)) {
      disarm()
      stop()
    } else if (musicEnabled() && MediaWatch.isOn != _state.value.mediaAccess) {
      setupMusic()
    }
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
        if (value != RegistrationState.REGISTERED) deviceLost()
      }
    }
    scope.launch {
      Wearables.devices.collect { devices -> update { it.copy(deviceCount = devices.size) } }
    }
    scope.launch {
      selector.activeDeviceFlow().collect { device ->
        update { it.copy(hasActiveDevice = device != null) }
        if (device == null) deviceLost()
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
    clearHistoryInternal()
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

  fun setStreaming(value: Boolean) {
    if (_state.value.locked) return
    update { it.copy(streaming = value, shareLive = false, frame = null) }
    prefs().edit().putBoolean("continuous_video", value).putBoolean("gemini_live_video", false).apply()
  }

  fun setShareLive(value: Boolean) {
    if (_state.value.locked || !_state.value.streaming || !_state.value.liveMode) return
    update { it.copy(shareLive = value) }
    prefs().edit().putBoolean("gemini_live_video", value).apply()
  }

  fun setQuickSnapshot(value: Boolean) {
    if (_state.value.locked || _state.value.streaming) return
    update { it.copy(quickSnapshot = value) }
    prefs().edit().putBoolean("quick_snapshot", value).apply()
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
    val state = _state.value
    if (state.locked || state.geminiModels.none { it.id == value && it.supports(state.geminiLive) }) return
    if (state.geminiLive) {
      update { it.copy(geminiLiveModel = value) }
      prefs().edit().putString("gemini_live_model", value).apply()
    } else {
      update { it.copy(geminiModel = value) }
      prefs().edit().putString("gemini_model", value).apply()
    }
  }

  fun refreshGeminiModels() {
    if (catalogJob?.isActive == true || !_state.value.geminiKeySet) return
    catalogJob = scope.launch {
      update { it.copy(loadingGemini = true, modelNotice = "Checking models with Google…") }
      try {
        val key = SecureStore.get(app, GEMINI_KEY) ?: error("Save a Gemini key first.")
        val choices = withTimeoutOrNull(35_000L) {
          gemini.listModels(key) { message -> update { it.copy(modelNotice = message) } }
        } ?: throw java.net.SocketTimeoutException()
        if (!isActive) return@launch
        val current = _state.value
        val normal = if (current.locked) current.geminiModel else
            GeminiModel.preferred(choices, current.geminiModel, false)
        val liveId = if (current.locked) current.geminiLiveModel else
            GeminiModel.preferred(choices, current.geminiLiveModel, true)
        val adjusted = normal != current.geminiModel || liveId != current.geminiLiveModel
        if (adjusted) prefs().edit().putString("gemini_model", normal)
            .putString("gemini_live_model", liveId).apply()
        val message = when {
          choices.isEmpty() -> "Google returned no Gemini models for this key."
          adjusted -> "Updated unavailable selections. Check the selected model below."
          else -> "Google returned ${choices.size} Gemini models."
        }
        update { it.copy(geminiModels = choices, geminiModel = normal, geminiLiveModel = liveId,
            modelNotice = message, error = it.error?.takeUnless { err -> err.contains(GEMINI_DNS_HELP) }) }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        val message = when (e) {
          is java.net.UnknownHostException -> GEMINI_DNS_HELP
          is ApiException -> e.message ?: "Google rejected the model lookup."
          else -> "Cannot load Gemini models. Check your connection and refresh."
        }
        update { it.copy(modelNotice = message) }
      } finally {
        if (isActive) update { it.copy(loadingGemini = false) }
      }
    }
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
    if (_state.value.locked || _state.value.liveMode == value) return
    update { it.copy(liveMode = value, shareLive = false, question = "", answer = "", frame = null, error = null) }
    prefs().edit().putBoolean("live_mode", value).putBoolean("gemini_live_video", false).apply()
    if (value) refreshGeminiModels() else if (_state.value.signedIn) refreshModels()
  }

  /** The key stays on this phone, encrypted; it is only ever sent to Google. */
  fun setGeminiKey(value: String) {
    val key = value.trim()
    if (key.isEmpty()) return
    clearHistoryInternal()
    SecureStore.put(app, GEMINI_KEY, key)
    catalogJob?.cancel()
    update { it.copy(geminiKeySet = true, geminiModels = emptyList(), modelNotice = "", loadingGemini = false) }
    setLiveMode(true)
    refreshGeminiModels()
    log("Gemini key saved")
  }

  fun clearGeminiKey() {
    if (_state.value.running && _state.value.liveMode) stop()
    clearHistoryInternal()
    SecureStore.put(app, GEMINI_KEY, null)
    catalogJob?.cancel()
    update { it.copy(geminiKeySet = false, geminiModels = emptyList(), modelNotice = "", loadingGemini = false) }
    setLiveMode(false)
    log("Gemini key deleted")
  }

  fun setTriggerPackage(value: String) {
    update { it.copy(triggerPackage = value) }
    prefs().edit().putString("trigger_package", value).apply()
  }

  fun setLocalQuestions(value: Boolean) {
    if (_state.value.locked) return
    update { it.copy(localQuestions = value) }
    prefs().edit().putBoolean("local_questions", value).apply()
  }

  fun setPhoneStandby(value: Boolean) {
    if (_state.value.locked) return
    update { it.copy(phoneStandby = value) }
    prefs().edit().putBoolean("phone_standby", value).apply()
  }

  fun setVoiceControl(value: Boolean) {
    if (_state.value.locked) return
    update { it.copy(voiceControl = value) }
    prefs().edit().putBoolean("voice_control", value).apply()
  }

  fun setTouchControl(value: Boolean) {
    if (_state.value.locked) return
    update { it.copy(touchControl = value) }
    prefs().edit().putBoolean("touch_control", value).apply()
  }

  fun setMusicControl(value: Boolean) {
    if (_state.value.locked) return
    update { it.copy(musicControl = value) }
    prefs().edit().putBoolean("music_control", value).apply()
  }

  // A successor always joins the complete cleanup chain, even when Start and Stop are pressed
  // quickly. Never join a child from its own coroutine.
  private fun retire(vararg jobs: Job?) {
    val previous = cleanup
    val old = jobs.filterNotNull()
    old.forEach { it.cancel() }
    cleanup = scope.launch {
      previous?.join()
      old.forEach { it.join() }
    }
  }

  private fun canStartRemote(): Boolean {
    val state = _state.value
    return RemoteControl.mayStart(state.standby && serviceStarted && KeepAliveService.active,
        state.running, state.hasActiveDevice && state.registered,
        state.permissionsGranted && (if (state.liveMode) state.geminiKeySet else state.signedIn))
  }

  fun musicEnabled() = _state.value.let { it.standby && it.musicControl && it.hasActiveDevice }

  fun musicStatus(value: String) {
    if (musicEnabled()) update { it.copy(musicStatus = value) }
  }

  private fun setupMusic() {
    if (!musicEnabled()) return
    if (!_state.value.mediaAccess || !MediaWatch.start(app, _state.value.triggerPackage)) {
      MediaWatch.stop()
      musicStatus("Music shortcut needs notification access in Settings.")
    }
  }

  /** Only a visible activity can arm the foreground service and obtain the camera grant. */
  fun arm(request: suspend (Permission) -> PermissionStatus) {
    val state = _state.value
    if (state.locked || !visible) return
    if (!wearablesReady || !state.hasActiveDevice || !state.registered || !state.permissionsGranted)
      return fail("Connect your glasses and allow microphone and Bluetooth access first.")
    if (!state.voiceControl && !state.touchControl && !(state.musicControl && state.mediaAccess))
      return fail("Choose a hands-free control in Settings first.")
    if (!KeepAliveService.notificationsAllowed(app))
      return fail("Allow Meta Vision notifications to see and stop hands-free sessions.")
    update { it.copy(arming = true, error = null) }
    armJob = scope.launch(start = CoroutineStart.LAZY) {
      try {
        val status = Wearables.checkPermissionStatus(Permission.CAMERA).getOrNull()
        if (status != PermissionStatus.Granted && request(Permission.CAMERA) != PermissionStatus.Granted)
          error("Allow camera access in Meta AI for hands-free use.")
        withTimeoutOrNull(4000L) { while (!visible) delay(50) }
        if (!visible || !_state.value.hasActiveDevice || !_state.value.registered)
          error("Return to Meta Vision with the glasses connected and try again.")
        KeepAliveService.start(app)
        serviceStarted = true
        update { it.copy(standby = true, arming = false) }
        KeepAliveService.refresh()
        setupMusic()
        waitForStart()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        fail(e.message ?: "Could not enable hands-free standby.")
        disarm()
      } finally {
        update { it.copy(arming = false) }
      }
    }
    armJob?.start()
  }

  fun disarm() {
    MediaWatch.releaseKeys()
    armJob?.cancel()
    armJob = null
    MediaWatch.stop()
    update { it.copy(arming = false, standby = false, voiceStatus = "", musicStatus = "",
        touchStatus = if (it.running) it.touchStatus else "") }
    retire(idleJob, stopListener)
    idleJob = null
    stopListener = null
    scope.launch { offline.unload() }
    if (!_state.value.running && serviceStarted) {
      serviceStarted = false
      KeepAliveService.stop(app)
    } else KeepAliveService.refresh()
  }

  fun serviceLost() {
    if (!serviceStarted) return
    serviceStarted = false
    disarm()
    stop()
    fail("The background service stopped. Open Meta Vision and enable standby again.")
  }

  private fun deviceLost() {
    if (!_state.value.standby && !_state.value.arming) return
    disarm()
    stop()
    fail("Glasses disconnected. Reconnect and enable standby again.")
  }

  private fun waitForStart() {
    if (!_state.value.standby || _state.value.running) return
    val old = cleanup
    update { it.copy(voiceStatus = if (it.voiceControl) "Preparing voice control…" else "",
        touchStatus = if (it.touchControl) "Checking double-tap…" else "") }
    idleJob = scope.launch(start = CoroutineStart.LAZY) {
      old?.join()
      withTimeoutOrNull(5000L) { while (!KeepAliveService.active) delay(50) }
      if (!canStartRemote()) {
        fail("Standby unavailable. Check the connection, sign-in and notification permissions.")
        disarm()
        return@launch
      }
      val settings = _state.value
      if (settings.touchControl) launch {
        TouchInput.standalone(selector, ::touchFeedback) {
          acceptGesture(false, "Double-tap")
        }
      }
      if (settings.voiceControl) launch { listenForStart(settings) }
    }
    idleJob?.start()
  }

  private suspend fun listenForStart(settings: UiState) {
    repeat(3) { attempt ->
      try {
        val routed = settings.glassesMic && !settings.phoneStandby && AudioRouter.enable(app)
        val device = if (routed) AudioRouter.inputDevice(app) else null
        offline.waitFor(settings.streaming, false, device) { bluetooth ->
          update { it.copy(voiceStatus = when (bluetooth) {
            true -> "Voice ready · Bluetooth microphone"
            false -> "Voice ready · phone microphone"
            null -> "Android has paused microphone access."
          }) }
        }
        if (canStartRemote()) {
          MediaWatch.beep(true)
          start(null)
        }
        return
      } catch (e: CancellationException) {
        throw e
      } catch (e: LinkageError) {
        log("Speech library unavailable: ${e.javaClass.simpleName}")
        update { it.copy(voiceStatus = "Voice control unavailable on this phone.") }
        return
      } catch (e: Exception) {
        log("Standby microphone: ${e.message}")
        update { it.copy(voiceStatus = if (attempt < 2) "Reconnecting microphone…"
            else "Voice unavailable. Check the microphone and re-enable standby.") }
      } finally {
        AudioRouter.disable(app)
      }
      delay(1200L)
    }
  }

  /** Use the mode selected when the user armed standby. Stop may also come from a manual video. */
  fun acceptGesture(wasRunning: Boolean, source: String): Boolean {
    val state = _state.value
    if (state.running != wasRunning || !gate.ready(SystemClock.elapsedRealtime())) return false
    if (!wasRunning && !canStartRemote()) return false
    if (source == "Music" && !musicEnabled()) return false
    if (source == "Double-tap" && !state.touchControl) return false
    log("$source · " + if (wasRunning) "stop" else "start")
    MediaWatch.beep(!wasRunning)
    if (wasRunning) stop() else start(null)
    return true
  }

  private fun pausedOnGlasses() {
    if (!_state.value.running) return
    log("Glasses paused the camera. Ending the session.")
    stop()
  }

  private fun touchFeedback(value: String) {
    val state = _state.value
    if (value == "Double-tap ready") MediaWatch.releaseKeys()
    val fallback = value.startsWith(TouchInput.UNAVAILABLE) && state.standby &&
        state.touchControl && MediaWatch.listenForNext(app)
    update { it.copy(touchStatus = if (fallback) "$value\nTrying Android Next Track · double-tap if Android routes the key here."
        else value) }
  }

  private fun watchPhotoTouch() {
    val state = _state.value
    if (!state.running || state.streaming || !state.touchControl || !state.standby) return
    photoTouch = scope.launch {
      TouchInput.standalone(selector, ::touchFeedback) {
        acceptGesture(true, "Double-tap")
      }
    }
  }

  private fun listenForStop() {
    val settings = _state.value
    if (!settings.standby || !settings.voiceControl || settings.geminiLive) return
    stopListener = scope.launch {
      try {
        offline.waitFor(settings.streaming, true, AudioRouter.inputDevice(app)) {}
        if (_state.value.running && _state.value.standby) stop()
      } catch (e: CancellationException) {
        throw e
      } catch (e: LinkageError) {
        log("Offline stop unavailable")
      } catch (e: Exception) {
        log("Voice stop will resume when listening: ${e.message}")
      }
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
    if (_state.value.arming || (requestPermission == null && !canStartRemote())) return
    gate.changed(SystemClock.elapsedRealtime())
    retire(idleJob)
    idleJob = null
    val old = cleanup
    update { it.copy(running = true, phase = Phase.CONNECTING, error = null, question = "", answer = "",
        voiceStatus = "", touchStatus = if (it.touchControl && (it.streaming || it.standby)) "Checking double-tap…" else "",
        requestStatus = "", cameraStatus = if (it.streaming) "Connecting video" else "Camera off") }
    KeepAliveService.refresh()
    startJob = scope.launch(start = CoroutineStart.LAZY) {
      try {
        old?.join()
        begin(requestPermission)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        fail(e.message ?: "Could not start the conversation")
        shutdown()
      }
    }
    startJob?.start()
  }

  private suspend fun begin(requestPermission: (suspend (Permission) -> PermissionStatus)?) {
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
    if (!_state.value.running) return
    if (!granted) {
      if (requestPermission == null) {
        MediaWatch.beep(starting = false)
        disarm()
      }
      fail(
          if (requestPermission == null) {
            "No standing camera access. Start once from the app and pick Always allow in Meta AI."
          } else {
            "Meta AI did not grant access to the glasses camera"
          },
      )
      shutdown()
      return
    }
    try {
      if (!serviceStarted) KeepAliveService.start(app)
      serviceStarted = true
    } catch (e: Exception) {
      if (_state.value.streaming) error("Could not start the video notification. Start from the app again.")
      log("Could not start background mode: ${e.message}")
    }
    if (_state.value.streaming) {
      val source = VideoFeed()
      feed = source
      source.run(selector, { stage ->
        log(stage)
        update { it.copy(cameraStatus = stage, sessionState = stage) }
      }, ::pausedOnGlasses, { session ->
        if (_state.value.touchControl) {
          TouchInput.attach(session, ::touchFeedback) {
            acceptGesture(true, "Double-tap")
          }
        }
      }) {
        if (_state.value.geminiLive) startLive() else startVoice()
      }
    } else {
      watchPhotoTouch()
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
    liveTimer?.cancel()
    liveTimer = null
    live?.stop()
    live = null
    liveAttempt = 0
    liveHandle = null
    feed = null
    gate.changed(SystemClock.elapsedRealtime())
    retire(startJob, turnJob, listenJob, photoTouch, stopListener)
    startJob = null
    listenJob = null
    turnJob = null
    photoTouch = null
    stopListener = null
    stt?.destroy()
    stt = null
    tts?.stop()
    AudioRouter.disable(app)
    // Recent exchanges are retained on this device across stop/start.
    // In standby the service stays up, waiting for the next gesture.
    if (serviceStarted && !_state.value.standby) {
      KeepAliveService.stop(app)
      serviceStarted = false
    }
    update {
      it.copy(
          running = false,
          speechHint = "",
          phase = Phase.IDLE,
          partial = "",
          sessionState = "—",
          cameraStatus = "Camera off",
          audioStatus = "Microphone idle",
          requestStatus = "",
          touchStatus = "",
          frame = null,
      )
    }
    KeepAliveService.refresh()
    waitForStart()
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
    localSpeech = _state.value.localQuestions && speechLanguage().substringBefore('-').equals("en", true)
    recovery.begin(localSpeech)
    deviceOnly = false
    errorStreak = 0
    log("Question recognition · " + if (localSpeech) "offline English" else "Android")
    val recognizer = stt ?: Stt(app, sttCallbacks).also { stt = it }
    if (!localSpeech && !recognizer.isAvailable()) {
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
      it.copy(phase = Phase.LISTENING, partial = "", requestStatus = "",
          cameraStatus = cameraIdle(), sessionState = if (it.streaming) "Video streaming" else "Camera closed")
    }
    if (localSpeech) {
      listenJob = scope.launch(start = CoroutineStart.LAZY) {
        val heard = try {
          offline.waitFor(_state.value.streaming, false, AudioRouter.inputDevice(app),
              partial = { value -> update { it.copy(partial = value, speechHint = "") } }) { bluetooth ->
            update { it.copy(audioStatus = when (bluetooth) {
              true -> "Bluetooth microphone · English on device"
              false -> "Phone microphone · English on device"
              null -> "Microphone paused by Android"
            }) }
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          fallbackSpeech(e)
          return@launch
        } catch (e: LinkageError) {
          fallbackSpeech(e)
          return@launch
        }
        // AudioRecord has been released before starting the answer or a stop listener.
        listenJob = null
        if (voiceActive && heard.isNotBlank()) onUtterance(heard, null)
      }
      listenJob?.start()
      return
    }
    try {
      stt?.start(speechLanguage(), deviceOnly)
    } catch (e: Exception) {
      log("Speech recognition did not start: ${e.message}")
      recoverRecognition()
    }
  }

  private fun fallbackSpeech(e: Throwable) {
    localSpeech = false
    listenJob = null
    log("Local recognition unavailable: ${e.javaClass.simpleName}")
    if (stt?.isAvailable() != true) {
      fail("No speech recognizer available. Check microphone permissions.")
      shutdown()
    } else {
      update { it.copy(speechHint = "Using Android speech recognition. Please repeat.") }
      listenAfter(350)
    }
  }

  private fun recoverRecognition() {
    if (!voiceActive || _state.value.geminiLive) return
    stt?.destroy()
    val english = speechLanguage().substringBefore('-').equals("en", true)
    val available = runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(app) }.getOrDefault(false)
    val next = recovery.disconnected(english, available)
    log("Recognition recovery · $next")
    val hint = when (next) {
      SpeechRecovery.Next.LOCAL_ENGLISH -> {
        localSpeech = true
        deviceOnly = false
        "Android speech disconnected. Repeat your question using offline English."
      }
      SpeechRecovery.Next.ANDROID_DEVICE -> {
        deviceOnly = true
        "Trying Android’s on-device speech service. Please repeat."
      }
      SpeechRecovery.Next.RECONNECT -> {
        deviceOnly = false
        "Reconnecting Android speech. Please repeat."
      }
      SpeechRecovery.Next.END -> {
        fail("Speech service disconnected repeatedly. Check microphone access and installed speech languages, then restart the conversation.")
        shutdown()
        return
      }
    }
    update { it.copy(partial = "", speechHint = hint) }
    listenAfter(600)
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
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> {
              log("Speech recognition error 11 · Android speech service disconnected")
              recoverRecognition()
            }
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
              if (deviceOnly || errorStreak >= 4) recoverRecognition() else listenAfter(800)
            }
          }
        }
      }

  private fun cameraIdle(): String = if (_state.value.streaming) "Video streaming" else "Camera off"

  private fun onUtterance(text: String, confidence: Float?) {
    if (!voiceActive || turnJob?.isActive == true || _state.value.phase != Phase.LISTENING) return
    val intent = Commands.spoken(text, _state.value.wakeWord, confidence)
    if (intent.action == Commands.Action.IGNORE) {
      val wake = _state.value.wakeWord.trim()
      val hint = when {
        text.isBlank() -> "No final words received. Please repeat."
        wake.isNotEmpty() && Commands.parse(text, wake).action == Commands.Action.IGNORE ->
            "Start questions with “$wake” or clear the wake word in Settings."
        RemoteControl.command(text) != RemoteControl.Command.NONE -> "Conversation already started. Ask a question."
        else -> "Speech unclear. Please repeat."
      }
      log("Question skipped · $hint")
      update { it.copy(partial = "", speechHint = hint) }
      listenAfter(250)
      return
    }
    log("Speech accepted · ${intent.action}")
    dispatch(intent, text.trim())
  }

  fun submit(question: String, withPhoto: Boolean) {
    val intent = Commands.parse(question)
    if (withPhoto && intent.action != Commands.Action.PHOTO) {
      dispatch(Commands.Request(Commands.Action.PHOTO, question.trim().ifEmpty { Commands.DEFAULT_PHOTO }),
          question.trim().ifEmpty { "Photo" })
    } else {
      dispatch(intent, question.trim())
    }
  }

  private fun dispatch(intent: Commands.Request, heard: String) {
    val state = _state.value
    if (!state.running || !voiceActive || state.geminiLive ||
        state.phase != Phase.LISTENING || turnJob?.isActive == true) return
    when (intent.action) {
      Commands.Action.IGNORE -> return
      Commands.Action.STOP -> { stop(); return }
      else -> Unit
    }
    listenJob?.cancel()
    stt?.cancel()
    val previous = listenJob
    listenJob = null
    update { it.copy(speechHint = "", partial = "", requestStatus = "Preparing question") }
    turnJob = scope.launch(start = CoroutineStart.LAZY) {
      try {
        previous?.join()
        runTurn(intent, heard)
      } catch (e: Exception) {
        if (!currentCoroutineContext().isActive || !voiceActive) throw e
        stopListener?.cancelAndJoin()
        stopListener = null
        tts?.stop()
        fail("Question interrupted. Please try again. (${e.javaClass.simpleName})")
        listen()
      }
    }
    turnJob?.start()
  }

  /** Release the Bluetooth call route and start a fresh, official still-camera session. */
  private suspend fun captureRequestedPhoto(): ByteArray {
    check(withTimeoutOrNull(5000L) { photoTouch?.cancelAndJoin(); true } == true) {
      "Touch controls are still releasing the glasses. Please retry"
    }
    photoTouch = null
    stt?.destroy()
    try {
      AudioRouter.disable(app)
      update { it.copy(audioStatus = "Audio paused for photo", sessionState = "Opening camera") }
      delay(750)
      val stageChanged: (String) -> Unit = { stage ->
        log(stage)
        update { it.copy(cameraStatus = stage, sessionState = stage) }
      }
      if (_state.value.quickSnapshot) {
        stageChanged("Opening brief video for one snapshot")
        return VideoFeed().snapshot(selector, stageChanged)
      }
      val image = withTimeoutOrNull(23_000L) {
        StillCapture.take(selector, _state.value.fullResolution, stageChanged)
      } ?: error("Camera timed out. Try Quick snapshot in Camera settings")
      return withContext(Dispatchers.Default) {
        Frames.photoToJpeg(image) ?: error("The photo could not be decoded")
      }
    } finally {
      if (voiceActive && currentCoroutineContext().isActive) {
        update { it.copy(cameraStatus = "Camera off", sessionState = "Camera closed", audioStatus = "Reconnecting audio") }
        restoreAudio()
        watchPhotoTouch()
      }
    }
  }

  private suspend fun runTurn(intent: Commands.Request, heard: String) {
    val startedAt = SystemClock.elapsedRealtime()
    val question = intent.prompt
    val video = _state.value.streaming
    val photo = intent.action == Commands.Action.PHOTO
    val source = intent.source(video)
    val needsImage = source != Commands.ImageSource.NONE
    update {
      it.copy(
          phase = if (needsImage) Phase.CAPTURING else Phase.THINKING,
          cameraStatus = when {
            video && photo -> "Video streaming · taking photo"
            video -> "Video streaming · reading frame"
            needsImage -> "Taking one photo"
            else -> "Camera off"
          },
          frame = null, question = heard, answer = "", partial = "",
          latencyMs = null, error = null, requestStatus = "",
      )
    }
    val jpeg = if (needsImage) {
      try {
        val bytes = when (source) {
          Commands.ImageSource.STILL -> captureRequestedPhoto()
          Commands.ImageSource.STREAM_PHOTO -> feed?.takePhoto() ?: error("Video is unavailable")
          Commands.ImageSource.FRAME -> feed?.frameForQuestion() ?: error("Video is unavailable")
          Commands.ImageSource.NONE -> error("No image requested")
        }
        check(bytes.isNotEmpty()) { "Empty image" }
        bytes
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        fail("Camera unavailable: ${e.message ?: "Check the glasses connection"}. No question was sent.")
        update { it.copy(cameraStatus = cameraIdle(), phase = Phase.SPEAKING) }
        tts?.speak("I could not get an image. Please check the glasses and try again.")
        awaitSpeechEnd()
        listen()
        return
      }
    } else null
    val preview = withContext(Dispatchers.Default) { jpeg?.let { Frames.preview(it) } }
    update { it.copy(frame = preview, cameraStatus = cameraIdle(), phase = Phase.THINKING) }
    log("Sending question to " + if (_state.value.liveMode) "Gemini" else "ChatGPT")
    if (jpeg != null) log(if ((video && !photo) || (!video && _state.value.quickSnapshot)) "Current video frame attached" else "Still photo attached")

    listenForStop()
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
      withTimeoutOrNull(75_000L) {
        val settings = _state.value
        if (settings.liveMode) {
          val key = SecureStore.get(app, GEMINI_KEY) ?: error("Save a Gemini API key first")
          update { it.copy(requestStatus = "Asking ${settings.geminiModel}…") }
          val reply = gemini.generate(key, settings.geminiModel, instructions(jpeg != null), history.toList(), question, jpeg) { status ->
            log(status)
            update { it.copy(requestStatus = status) }
          }
          update { it.copy(requestStatus = "") }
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
              val body = withContext(Dispatchers.Default) {
                  Responses.buildBody(
                      model = settings.model,
                      instructions = instructions(jpeg != null),
                      history = history.toList(),
                      question = question,
                      jpeg = jpeg,
                      reasoningEffort = effort,
                  )
              }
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
        true
      } ?: error("Assistant timed out. Check your connection and try again.")
      check(answer.isNotBlank()) { "The assistant returned an empty answer. Try again." }
      log("Assistant response received")
      chunker.flush()?.let { say(it) }

      val text = answer.toString().trim()
      if (text.isNotEmpty()) {
        history.addLast(Turn(question, text))
        while (history.size > MAX_HISTORY) history.removeFirst()
        saveHistory()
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
      val dnsFailure = _state.value.liveMode && e is java.net.UnknownHostException
      val sharedLimit = SpeechRecovery.subscriptionLimit(_state.value.liveMode, e.message)
      val limit = sharedLimit || (e is ApiException && e.status == 429)
      fail(
          if (dnsFailure) GEMINI_DNS_HELP
          else if (sharedLimit) "ChatGPT subscription sharing limit reached. Wait for the reset or select Gemini in Settings."
          else if (limit) "Assistant rate or usage limit reached."
          else "${if (_state.value.liveMode) "Gemini" else "ChatGPT"} request failed: ${e.message}",
      )
      update { it.copy(phase = Phase.SPEAKING, requestStatus = "") }
      tts?.speak(if (dnsFailure) "I couldn't reach Google. Check your internet connection and try again."
          else if (sharedLimit) "ChatGPT sharing limit reached. Wait for the reset or switch to Gemini."
          else if (_state.value.liveMode && e is ApiException && e.status == 503)
          "Gemini is busy. Please try again later." else spokenError(limit))
      awaitSpeechEnd()
    }
    stopListener?.cancelAndJoin()
    stopListener = null
    if (voiceActive) listen()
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
          "The app already captured and attached a current image from the glasses. It shows what the user " +
              "sees right now. Use it when the question is about what is in front of them, and " +
              "answer directly from the image. If what they ask about is not visible or not " +
              "legible in the photo, say so."
        } else {
          "This turn has no image. Never guess what is visible. If a current view is needed, invite the user to say photo."
        }
    return "You are a voice assistant in smart glasses. The user talks to you out loud and your " +
        "answer is read aloud. Answer in the language of the question, briefly and to the " +
        "point: one to three sentences unless asked for more. No lists, markup, emoji or links. " +
        picture
  }

  private fun cleanForSpeech(text: String): String =
      text.replace(Regex("[*#`_>|]"), "").replace(Regex("\\s+"), " ").trim()

  private suspend fun startLive() {
    val key = SecureStore.get(app, GEMINI_KEY) ?: error("Save a Gemini API key first")
    val routed = AudioRouter.enableCall(app, _state.value.glassesMic)
    voiceActive = true
    update { it.copy(audioStatus = if (routed) "Glasses audio connected" else "Phone microphone") }
    connectLive(key)
  }

  private fun connectLive(key: String) {
    val source = feed ?: return
    liveTimer?.cancel()
    live?.stop()
    val events = LiveEvents()
    val session = GeminiLive(
        network = googleNetwork,
        selectedModel = _state.value.geminiLiveModel,
        apiKey = key,
        instructions = "You are a voice assistant receiving live audio and frames from the user's glasses. " +
            "Answer briefly in the user's language. When asked to take a photo or describe the view, " +
            "use the newest frame and read any clear text. Never claim a file was saved. " +
            "If no recent image is available, say so. Respond only to speech directed to you.",
        resumeHandle = liveHandle,
        fullSetup = true,
        bargeIn = true,
        inputDevice = AudioRouter.inputDevice(app),
        callAudio = AudioRouter.isRouted,
        feed = source,
        events = events,
    )
    events.owner = session
    live = session
    update { it.copy(phase = Phase.CONNECTING, requestStatus = "Connecting to Gemini Live") }
    liveTimer = scope.launch {
      delay(18_000)
      if (live === session && voiceActive) {
        session.stop()
        events.onClosed("Setup timed out", false)
      }
    }
    try {
      session.start()
    } catch (e: Exception) {
      fail("Gemini Live could not start. Check the saved key and audio settings.")
      shutdown()
    }
  }

  private class LiveEvents : GeminiLive.Events {
    lateinit var owner: GeminiLive

    private fun onMain(block: () -> Unit) {
      scope.launch { if (live === owner && voiceActive) block() }
    }

    override fun onReady() = onMain {
      liveTimer?.cancel()
      liveTurnDone = true
      update { it.copy(phase = Phase.LISTENING, error = null, requestStatus = "Sharing audio and video with Gemini Live") }
    }

    override fun onUserText(delta: String) = onMain {
      val heard = if (liveTurnDone) delta else _state.value.question + delta
      if (Commands.parse(heard).action == Commands.Action.STOP ||
          Commands.parse(delta).action == Commands.Action.STOP) {
        stop()
        return@onMain
      }
      update { it.copy(question = heard, answer = if (liveTurnDone) "" else it.answer) }
      liveTurnDone = false
    }

    override fun onModelText(delta: String) = onMain {
      if (liveTurnDone) update { it.copy(question = "", answer = delta) }
      else update { it.copy(answer = it.answer + delta) }
      liveTurnDone = false
    }

    override fun onModelSpeaking(speaking: Boolean) = onMain {
      update { it.copy(phase = if (speaking) Phase.SPEAKING else Phase.LISTENING) }
    }

    override fun onTurnComplete() = onMain { liveTurnDone = true; liveAttempt = 0 }
    override fun onResumeHandle(handle: String) = onMain { liveHandle = handle }

    override fun onGoAway() = onMain {
      val key = SecureStore.get(app, GEMINI_KEY)
      if (key != null) connectLive(key) else shutdown()
    }

    override fun onFrameSent(jpeg: ByteArray) {
      val preview = Frames.preview(jpeg)
      onMain { update { it.copy(frame = preview) } }
    }

    override fun onClosed(reason: String, wasReady: Boolean) = onMain {
      liveTimer?.cancel()
      live = null
      owner.stop()
      val key = SecureStore.get(app, GEMINI_KEY)
      val permanent = listOf("HTTP 400", "HTTP 401", "HTTP 403", "HTTP 429", "API key",
          "quota", "1008", "permission").any { reason.contains(it, ignoreCase = true) }
      if (permanent || key == null || liveAttempt >= 2) {
        fail("Gemini Live disconnected. $reason. Turn off Gemini Live to use standard Gemini.")
        shutdown()
      } else {
        liveAttempt++
        if (!wasReady) liveHandle = null
        update { it.copy(phase = Phase.CONNECTING, requestStatus = "Reconnecting Gemini Live · $liveAttempt/2") }
        liveTimer = scope.launch {
          delay(1000L * liveAttempt)
          if (voiceActive && live == null && _state.value.geminiLive) connectLive(key)
        }
      }
    }

    override fun onLog(message: String) = log(message)
  }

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
