package com.keonyrus.tupovision

import android.Manifest
import android.app.Activity
import android.app.Application
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.ContextCompat
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.selectors.AutoDeviceSelector
import com.meta.wearable.dat.core.selectors.DeviceSelector
import com.meta.wearable.dat.core.types.ChargingState
import com.meta.wearable.dat.core.types.Device
import com.meta.wearable.dat.core.types.DonState
import com.meta.wearable.dat.core.types.HingeState
import com.meta.wearable.dat.core.types.Permission
import com.meta.wearable.dat.core.types.PermissionStatus
import com.meta.wearable.dat.core.types.RegistrationState
import com.meta.wearable.dat.core.types.WearablesError
import com.meta.wearable.dat.inputs.types.InputSource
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
import kotlinx.coroutines.flow.collectLatest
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

/** What the glasses report about themselves. Null means the SDK did not say. */
data class GlassesInfo(
    val model: String = "",
    val firmware: String = "",
    val battery: Int? = null,
    val charging: Boolean = false,
    val worn: Boolean? = null,
    val open: Boolean? = null,
    val link: String = "",
    val compatibility: String = "",
    val thermal: String = "",
)

/** Things that can be proven on site, by a test or by real use. */
enum class Check { SOUND, VOICE, MICROPHONE, GESTURES, VIDEO, PHOTO, GEMINI, COMMANDS }

/** [ok] is null when only a person can tell, such as whether a sound was heard. */
data class Checked(val at: Long, val ok: Boolean?, val detail: String)

data class UiState(
    /** Where the assistant stands, for the screen and the notification. */
    val stage: Stage = Stage.OFF,
    val problem: Problem? = null,
    /** Technical cause of [problem], shown only in the advanced screens. */
    val problemDetail: String = "",
    val triggers: Map<Trigger, TriggerStatus> = emptyMap(),
    val glasses: GlassesInfo? = null,
    val checks: Map<Check, Checked> = emptyMap(),
    /** The test in progress. It has the glasses and the microphone for itself. */
    val testing: Check? = null,
    /** Once true, the daily screen replaces the installation steps for good. */
    val setupDone: Boolean = false,
    val mediaControl: Boolean = true,
    val captureControl: Boolean = false,
    val soundSigns: Boolean = true,
    val voiceSigns: Boolean = true,
    val phoneSpeaker: Boolean = false,
    val keepHistory: Boolean = false,
    val keepAwake: Boolean = false,
    /** Gemini Live may speak first when it sees what it was asked to look out for. */
    val watchVideo: Boolean = false,
    /** Minutes without speech before a live conversation ends by itself. 0 never ends it. */
    val silenceMinutes: Int = 3,
    /** Restores how the original app behaved, should an improvement cause trouble on site. */
    val compatibility: Boolean = false,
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
    val language: String = "fr-FR",
    val audioStatus: String = "Microphone idle",
    val streaming: Boolean = false,
    val shareLive: Boolean = false,
    val requestStatus: String = "",
    val quickSnapshot: Boolean = false,
    val fullResolution: Boolean = false,
    /** True for the Gemini provider. Live audio/video also requires both opt-in switches. */
    val liveMode: Boolean = false,
    val geminiKeySet: Boolean = false,
    /** A gesture on the glasses starts and stops the conversation. */
    val standby: Boolean = false,
    val arming: Boolean = false,
    val voiceControl: Boolean = false,
    val localQuestions: Boolean = false,
    val phoneStandby: Boolean = false,
    val speechHint: String = "",
    val touchControl: Boolean = true,
    val musicControl: Boolean = false,
    val notificationsAllowed: Boolean = true,
    /** Whether the user has granted the access needed to watch other apps' media sessions. */
    val mediaAccess: Boolean = false,
    val triggerPackage: String = MediaWatch.DEFAULT_TRIGGER,
    val log: List<String> = emptyList(),
) {
  /** Settings that shape a conversation cannot change under it. Standby is no obstacle. */
  val locked: Boolean get() = arming || running || stage == Stage.STOPPING || testing != null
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
  private const val WANTED = "standby_wanted"
  /** How long triggers may take to open before the announcement stops waiting for them. */
  private const val SETTLE_MS = 12_000L
  private const val TAP_RECOVERY_MS = 180_000L
  /** A connection that comes back later than this after a reset is a new one. */
  private const val RESET_EPISODE_MS = 300_000L
  private const val START_BEAT_MS = 7_000L
  private const val START_LIMIT_MS = 49_000L

  val REQUIRED_PERMISSIONS: Array<String> =
      arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN,
          Manifest.permission.RECORD_AUDIO) + Simulation.PERMISSIONS

  private lateinit var app: Application
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val _state = MutableStateFlow(UiState())
  val state: StateFlow<UiState> = _state.asStateFlow()

  private val logLines = ArrayDeque<String>()
  private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)

  // Glasses
  private var wearablesReady = false
  private var picker: DeviceSelector? = null
  /** Created on first use: the SDK must not be touched before it is initialized. */
  internal val selector: DeviceSelector get() = picker ?: AutoDeviceSelector().also { picker = it }
  private var sdkJob: Job? = null
  private var watchJob: Job? = null
  private var refusals = 0
  private var resetUsed = false
  private var resetAt = 0L
  private var stuckTold = false
  private var tapLostAt = 0L
  private var batteryTold = false
  private var startJob: Job? = null
  private var cleanup: Job? = null
  private var armJob: Job? = null
  private var tapJob: Job? = null
  private var voiceJob: Job? = null
  private var settleJob: Job? = null
  private var silenceJob: Job? = null
  private var patienceJob: Job? = null
  private var photoTouch: Job? = null
  private var stopListener: Job? = null
  private var openedAt = 0L
  internal val offline by lazy { OfflineCommands(app) }
  internal val signals by lazy { Signals(app, scope) }

  // Hands-free state. Only [send] changes it.
  private var machine = Standby()
  private val events = ArrayDeque<StandbyEvent>()
  private var draining = false
  private val arbiter = Arbiter()
  private var pendingRequest: (suspend (Permission) -> PermissionStatus)? = null

  var visible = false
    private set
  internal var feed: VideoFeed? = null
    private set
  private val googleNetwork by lazy { GeminiNetwork(app) }
  internal val gemini by lazy { GeminiClient(route = googleNetwork::route) }
  private var catalogJob: Job? = null
  private var live: GeminiLive? = null
  private var liveTimer: Job? = null
  private var liveHandle: String? = null
  private var liveAttempt = 0
  private var liveBasic = false
  /** Google refused the setting that lets the model speak first; the others may still be fine. */
  private var liveWatchRefused = false
  private var liveAnswers = 0
  private var liveTokens = 0
  private var liveModel: String? = null
  private val liveTried = mutableSetOf<String>()
  private var liveTurnDone = true
  private var liveStop: Job? = null
  private var lastVoice = 0L
  private var focus: AudioFocusRequest? = null
  private var listenJob: Job? = null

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
    val saved = if (prefs().getBoolean("keep_history", false)) SecureStore.get(app, HISTORY_KEY) else null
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
    if (!_state.value.keepHistory) {
      update { it.copy(historyCount = history.size) }
      return
    }
    val entries = JSONArray()
    history.forEach { entries.put(JSONObject().put("question", it.question).put("answer", it.answer)) }
    runCatching { SecureStore.put(app, HISTORY_KEY, if (history.isEmpty()) null else entries.toString()) }
        .onFailure { log("Could not save conversation history on this phone.") }
    update { it.copy(historyCount = history.size) }
  }

  private fun clearHistoryInternal() {
    history.clear()
    saveHistory()
    SecureStore.put(app, HISTORY_KEY, null)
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
    Journal.attach(app)
    Awake.attach(app)
    writeDefaults()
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
          language = prefs.getString("language", "fr-FR") ?: "fr-FR",
          streaming = prefs.getBoolean("continuous_video", true),
          shareLive = prefs.getBoolean("gemini_live_video", true),
          quickSnapshot = prefs.getBoolean("quick_snapshot", false),
          fullResolution = prefs.getBoolean("full_resolution", false),
          geminiKeySet = SecureStore.get(app, GEMINI_KEY) != null,
          liveMode = prefs.getBoolean("live_mode", true),
          localQuestions = prefs.getBoolean("local_questions", false),
          phoneStandby = prefs.getBoolean("phone_standby", false),
          voiceControl = prefs.getBoolean("voice_control", false),
          touchControl = prefs.getBoolean("touch_control", true),
          mediaControl = prefs.getBoolean("media_control", true),
          captureControl = prefs.getBoolean("capture_control", false),
          soundSigns = prefs.getBoolean("sound_signals", true),
          voiceSigns = prefs.getBoolean("voice_signals", true),
          phoneSpeaker = prefs.getBoolean("phone_speaker", Simulation.ENABLED),
          keepHistory = prefs.getBoolean("keep_history", false),
          keepAwake = prefs.getBoolean("keep_awake", false),
          watchVideo = prefs.getBoolean("watch_video", false),
          silenceMinutes = prefs.getInt("silence_minutes", 3),
          compatibility = prefs.getBoolean("compatibility_mode", false),
          setupDone = prefs.getBoolean("setup_done", false),
          musicControl = prefs.getBoolean("music_control", false),
          triggerPackage =
              prefs.getString("trigger_package", null) ?: MediaWatch.DEFAULT_TRIGGER,
      )
    }
    signals.language = ::speechLanguage
    signals.rate = { _state.value.speechRate }
    // With the screen on and this app open, sound from the phone surprises nobody.
    signals.phoneAllowed = { visible || _state.value.phoneSpeaker }
    watchAudio()
    refreshEnvironment()
    if (_state.value.signedIn && !_state.value.liveMode) refreshModels()
    if (_state.value.liveMode && _state.value.geminiKeySet) refreshGeminiModels()
  }

  /**
   * The original app has other defaults: English, photos only, microphone always open. Written down,
   * ours still hold if that version is installed over this one as a fallback.
   */
  private fun writeDefaults() {
    val prefs = prefs()
    val edit = prefs.edit()
    if (!prefs.contains("language")) edit.putString("language", "fr-FR")
    mapOf("continuous_video" to true, "gemini_live_video" to true, "live_mode" to true,
        "local_questions" to false, "voice_control" to false)
        .forEach { (key, value) -> if (!prefs.contains(key)) edit.putBoolean(key, value) }
    // Once only: the former default may have been saved without anyone choosing it.
    if (!prefs.contains("live_default_4")) {
      edit.putBoolean("live_default_4", true)
      if (prefs.getString("gemini_live_model", null) == GeminiLive.PREVIOUS_MODEL) edit.remove("gemini_live_model")
    }
    edit.apply()
  }

  /** Re-reads what can change while the app is in the background: installs and permissions. */
  fun refreshEnvironment() {
    val metaInstalled = Simulation.ENABLED ||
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
    if (granted) openSdk()
    checkSetup()
    if (musicEnabled() && MediaWatch.isOn != _state.value.mediaAccess) setupMusic()
  }

  private fun checkSetup() {
    val state = _state.value
    if (state.setupDone || missing() != null || !state.metaInstalled || !state.registered ||
        !state.notificationsAllowed) return
    prefs().edit().putBoolean("setup_done", true).apply()
    update { it.copy(setupDone = true) }
  }

  fun onVisible() {
    visible = true
    refreshEnvironment()
    // The wish survives a restart, but Android only lets a visible app or a tap reopen the microphone.
    if (wanted() && !machine.armed && missing() == null) arm()
  }

  fun onHidden() { visible = false }

  fun wanted(): Boolean = prefs().getBoolean(WANTED, false)

  /** The SDK may only be touched after Bluetooth permission is granted. */
  private fun openSdk() {
    if (wearablesReady || sdkJob?.isActive == true) return
    sdkJob = scope.launch {
      val wait = Backoff()
      while (!wearablesReady) {
        var failure: String? = null
        try {
          Simulation.prepare(app)
          Wearables.initialize(app).onFailure { error, _ ->
            if (error != WearablesError.ALREADY_INITIALIZED) failure = error.description
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          failure = e.javaClass.simpleName + " " + e.message
        }
        if (failure == null) {
          wearablesReady = true
          Journal.add(Ev.SDK_READY, BuildConfig.MWDAT_VERSION)
          watchSdk()
        } else {
          Journal.add(Ev.SDK_FAILED, failure.orEmpty())
          log("Glasses SDK failed to start: $failure")
          delay(wait.next())
        }
      }
    }
  }

  private fun watchSdk() {
    watchJob?.cancel()
    watchJob = scope.launch {
      launch {
        Wearables.registrationState.collect { value ->
          Journal.add(Ev.REGISTRATION, value.toString())
          update {
            it.copy(registration = value.toString(), registered = value == RegistrationState.REGISTERED)
          }
          linkChanged()
          checkSetup()
        }
      }
      launch {
        Wearables.registrationErrorStream.collect { Journal.add(Ev.REGISTRATION, "erreur $it") }
      }
      launch {
        Wearables.devices.collect { devices -> update { it.copy(deviceCount = devices.size) } }
      }
      launch {
        selector.activeDeviceFlow().collectLatest { device ->
          update { it.copy(hasActiveDevice = device != null) }
          linkChanged()
          if (device == null) return@collectLatest
          // The description can arrive a little after the device itself.
          val details = withTimeoutOrNull(5_000L) {
            var found = Wearables.devicesMetadata[device]
            while (found == null) { delay(200); found = Wearables.devicesMetadata[device] }
            found
          }
          details?.collect { glassesChanged(it) }
        }
      }
    }
  }

  private fun linkChanged() {
    val link = _state.value.registered && _state.value.hasActiveDevice
    if (link == machine.link) return
    Journal.add(if (link) Ev.LINK_UP else Ev.LINK_DOWN)
    if (link) {
      refusals = 0
      stuckTold = false
      tapLostAt = 0L
      if (SystemClock.elapsedRealtime() - resetAt > RESET_EPISODE_MS) resetUsed = false
      Awake.brief(60_000)
    } else {
      update { it.copy(glasses = it.glasses?.copy(link = "DISCONNECTED", worn = null)) }
    }
    val armed = machine.armed
    send(if (link) StandbyEvent.LinkUp else StandbyEvent.LinkDown)
    // The original app gave up on the first disconnection.
    if (!link && armed && _state.value.compatibility) disarm()
  }

  private fun glassesChanged(device: Device) {
    val before = _state.value.glasses
    val now = GlassesInfo(
        model = device.deviceType.toString(),
        firmware = device.firmwareInfo.orEmpty(),
        battery = device.batteryLevel.takeIf { it in 0..100 },
        charging = device.chargingState == ChargingState.CHARGING,
        worn = when (device.donState) { DonState.DONNED -> true; DonState.DOFFED -> false; else -> null },
        open = when (device.hingeState) { HingeState.OPEN -> true; HingeState.CLOSED -> false; else -> null },
        link = device.linkState.toString(),
        compatibility = device.compatibility.toString(),
        thermal = device.thermalLevel.toString(),
    )
    update { it.copy(glasses = now) }
    if (before?.copy(battery = now.battery) != now) {
      Journal.add(Ev.GLASSES, "${now.link} porté=${now.worn} ouvert=${now.open} batterie=${now.battery} " +
          "${now.compatibility} ${now.thermal}")
    }
    // Known defect: gestures can stop after the glasses were taken off and put back on.
    if (before?.worn == false && now.worn == true && machine.armed && machine.talk == Talk.NONE) openTap()
    val battery = now.battery ?: return
    if (battery in 1..15 && !now.charging && !batteryTold) {
      batteryTold = true
      if (_state.value.voiceSigns) signals.say(app.getString(R.string.say_battery))
    } else if (battery > 25) batteryTold = false
  }

  /** One attempt per connection: some links stay stuck while reported as connected. */
  fun resetSdk() {
    Journal.add(Ev.SDK_RESET)
    scope.launch {
      send(StandbyEvent.StopAsked)
      closeTriggers(true)
      cleanup?.join()
      sdkJob?.cancelAndJoin()
      watchJob?.cancelAndJoin()
      update { it.copy(hasActiveDevice = false, glasses = null) }
      linkChanged()
      resetUsed = true
      resetAt = SystemClock.elapsedRealtime()
      Awake.brief(60_000)
      wearablesReady = false
      runCatching { Wearables.reset() }
      delay(800)
      picker = null
      openSdk()
    }
  }

  fun register(activity: Activity) {
    if (!wearablesReady) return fail(Problem.PERMISSIONS, "SDK not ready")
    update { it.copy(problem = null) }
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
    update { it.copy(loginInProgress = true) }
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
            checkSetup()
            log("ChatGPT connected")
            bringToFront()
            refreshModels()
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            val offline = e is java.net.UnknownHostException || e is java.net.ConnectException
            // Measured before returning to the screen, so it shows what the app saw.
            if (offline) log("Network as the app sees it: " + NetDiag.report(app))
            fail(if (offline) Problem.NETWORK else Problem.SIGN_IN, "ChatGPT sign-in: ${e.message}")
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
    if (_state.value.voiceControl) reopenTriggers()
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

  fun setWatchVideo(value: Boolean) {
    if (_state.value.locked) return
    setFlag("watch_video", value) { it.copy(watchVideo = value) }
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
      update { it.copy(loadingGemini = true, modelNotice = app.getString(R.string.models_loading)) }
      try {
        val key = SecureStore.get(app, GEMINI_KEY) ?: error("Save a Gemini key first.")
        val choices = withTimeoutOrNull(35_000L) {
          gemini.listModels(key) { message -> log(message) }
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
          choices.isEmpty() -> app.getString(R.string.models_none)
          adjusted -> app.getString(R.string.models_adjusted)
          else -> app.getString(R.string.models_found, choices.size)
        }
        Journal.add(Ev.GEMINI, "liste lue, ${choices.size} modèles")
        update { it.copy(geminiModels = choices, geminiModel = normal, geminiLiveModel = liveId,
            modelNotice = message) }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        val message = if (e is ApiException) {
          Journal.add(Ev.GEMINI, "liste refusée, HTTP ${e.status}")
          app.getString(when (e.status) {
            401, 403, 400 -> R.string.problem_key
            429 -> R.string.problem_quota
            else -> R.string.problem_service
          })
        } else {
          val cause = e.javaClass.simpleName
          val seen = NetDiag.google(app)
          Journal.add(Ev.NETWORK, "liste non lue, $cause")
          Journal.add(Ev.NETWORK, seen)
          app.getString(when (netFault(e)) {
            NetFault.NAME -> R.string.fault_name
            NetFault.SECURITY -> R.string.fault_security
            NetFault.SILENCE -> R.string.fault_silence
            NetFault.OTHER -> R.string.problem_other
          }) + "\n" + app.getString(R.string.fault_detail, "$cause · $seen")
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
    val before = OfflineCommands.speaks(_state.value.language)
    update { it.copy(language = value) }
    prefs().edit().putString("language", value).apply()
    if (_state.value.voiceControl && before != OfflineCommands.speaks(value)) reopenTriggers()
  }

  fun setLiveMode(value: Boolean) {
    if (_state.value.locked || _state.value.liveMode == value) return
    val share = value && _state.value.streaming
    update { it.copy(liveMode = value, shareLive = share, question = "", answer = "", frame = null) }
    prefs().edit().putBoolean("live_mode", value).putBoolean("gemini_live_video", share).apply()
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
    checkSetup()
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
    setupMusic()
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
    if (_state.value.voiceControl) reopenTriggers()
  }

  /** Changing a trigger during standby reopens them, so that it can be tried at once. */
  private fun setTriggerFlag(key: String, value: Boolean, change: (UiState) -> UiState) {
    if (_state.value.locked) return
    update(change)
    prefs().edit().putBoolean(key, value).apply()
    reopenTriggers()
  }

  fun setVoiceControl(value: Boolean) = setTriggerFlag("voice_control", value) { it.copy(voiceControl = value) }

  fun setMediaControl(value: Boolean) = setTriggerFlag("media_control", value) { it.copy(mediaControl = value) }

  /** Holding the temple for Spotify ends the Meta session, so these two exclude each other. */
  fun setTouchControl(value: Boolean) {
    if (value && _state.value.musicControl) setMusicControl(false)
    setTriggerFlag("touch_control", value) { it.copy(touchControl = value) }
  }

  fun setCaptureControl(value: Boolean) {
    if (value && _state.value.musicControl) setMusicControl(false)
    setTriggerFlag("capture_control", value) { it.copy(captureControl = value) }
  }

  fun setMusicControl(value: Boolean) {
    if (_state.value.locked) return
    if (value) {
      update { it.copy(touchControl = false, captureControl = false) }
      prefs().edit().putBoolean("touch_control", false).putBoolean("capture_control", false).apply()
    }
    setTriggerFlag("music_control", value) { it.copy(musicControl = value) }
  }

  private fun setFlag(key: String, value: Boolean, change: (UiState) -> UiState) {
    update(change)
    prefs().edit().putBoolean(key, value).apply()
    KeepAliveService.refresh()
  }

  fun setSoundSigns(value: Boolean) = setFlag("sound_signals", value) { it.copy(soundSigns = value) }
  fun setVoiceSigns(value: Boolean) = setFlag("voice_signals", value) { it.copy(voiceSigns = value) }
  fun setPhoneSpeaker(value: Boolean) = setFlag("phone_speaker", value) { it.copy(phoneSpeaker = value) }

  fun setKeepAwake(value: Boolean) {
    setFlag("keep_awake", value) { it.copy(keepAwake = value) }
    publish()
  }

  fun setCompatibility(value: Boolean) {
    if (_state.value.locked) return
    setFlag("compatibility_mode", value) { it.copy(compatibility = value) }
    reopenTriggers()
    publish()
  }

  fun setKeepHistory(value: Boolean) {
    if (_state.value.locked) return
    setFlag("keep_history", value) { it.copy(keepHistory = value) }
    if (value) saveHistory() else clearHistoryInternal()
  }

  fun setSilenceMinutes(value: Int) {
    update { it.copy(silenceMinutes = value) }
    prefs().edit().putInt("silence_minutes", value).apply()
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

  // ---- hands-free: state machine ----

  /** The only way to change [machine]. Events raised by an effect wait for the current one to finish. */
  private fun send(event: StandbyEvent) {
    events.addLast(event)
    if (draining) return
    draining = true
    try {
      while (events.isNotEmpty()) {
        val before = machine.stage
        val step = machine.on(events.removeFirst())
        machine = step.state
        if (machine.stage != before) Journal.add(Ev.STAGE, "$before > ${machine.stage}")
        publish()
        step.effects.forEach(::perform)
      }
    } finally {
      draining = false
    }
    settleService()
  }

  private fun publish() {
    update {
      it.copy(stage = machine.stage, problem = machine.problem, standby = machine.armed,
          running = machine.talking,
          problemDetail = if (machine.problem == null) "" else it.problemDetail)
    }
    Awake.standby(machine.armed && (_state.value.keepAwake || _state.value.compatibility))
    KeepAliveService.refresh()
  }

  /** True while the background service has a reason to exist. */
  fun needsService(): Boolean =
      machine.armed || machine.talk != Talk.NONE || _state.value.arming

  private fun settleService() {
    if (!needsService()) KeepAliveService.stop(app)
  }

  private fun perform(effect: Effect) {
    val settings = _state.value
    val sounds = settings.soundSigns && !settings.compatibility
    val voice = settings.voiceSigns && !settings.compatibility
    fun say(text: Int, always: Boolean = false) {
      Journal.add(Ev.ANNOUNCE, effect.name)
      if (voice) signals.say(app.getString(text), always = always)
    }
    when (effect) {
      Effect.OPEN_TRIGGERS -> openTriggers()
      // A conversation still needs the keys and Spotify to be stopped. Nothing else does.
      Effect.CLOSE_TRIGGERS -> closeTriggers(!machine.armed || !machine.link)
      Effect.BEGIN_TALK -> beginTalk()
      Effect.END_TALK -> shutdown()
      Effect.SIGN_STARTED -> {
        Journal.add(Ev.TALK_READY)
        refusals = 0
        resetUsed = false
        if (sounds) signals.play(Sound.STARTED)
      }
      Effect.SIGN_STOPPED -> if (sounds) signals.play(Sound.STOPPED, 4_000L)
      Effect.SIGN_PROBLEM -> {
        machine.problem?.let { say(it.text(), always = true) }
        dismissLater()
      }
      Effect.SIGN_READY -> say(R.string.say_ready)
      Effect.SIGN_CONNECTED -> say(R.string.say_connected)
      Effect.SIGN_MANUAL -> say(R.string.say_manual)
    }
  }

  /** A double-tap works again right after a failure, so the message must not stay for hours. */
  private fun dismissLater() {
    val shown = machine.problem
    scope.launch {
      delay(60_000)
      if (machine.armed && machine.talk == Talk.NONE && machine.problem == shown) send(StandbyEvent.Dismissed)
    }
  }

  fun clearProblem() = send(StandbyEvent.Dismissed)

  /** Ends whatever runs, keeps standby, and tells the user in plain words. */
  private fun fail(problem: Problem, detail: String = "") {
    log("$problem · $detail")
    Journal.add(Ev.PROBLEM, "$problem $detail")
    if (problem == Problem.NETWORK) scope.launch { Journal.add(Ev.NETWORK, NetDiag.google(app)) }
    update { it.copy(problemDetail = detail) }
    send(StandbyEvent.Failed(problem))
  }

  /** A failed question. The conversation itself goes on. */
  private fun notice(problem: Problem, detail: String) {
    log("$problem · $detail")
    Journal.add(Ev.PROBLEM, "$problem $detail")
    update { it.copy(phase = Phase.SPEAKING, requestStatus = "", problemDetail = detail) }
    tts?.speak(app.getString(problem.text()))
  }

  // ---- hands-free: arming ----

  /** What prevents any use at all, or null. Connected glasses are not required to wait for them. */
  private fun missing(): Problem? {
    val state = _state.value
    return when {
      !state.permissionsGranted -> Problem.PERMISSIONS
      state.liveMode && !state.geminiKeySet -> Problem.NO_KEY
      !state.liveMode && !state.signedIn -> Problem.SIGN_IN
      else -> null
    }
  }

  /**
   * Starts waiting for the glasses. Needs a visible app or a tap on the notification, because
   * Android forbids a background app to create a service that uses the microphone. [request] asks
   * for camera access in Meta AI and needs the activity.
   */
  fun arm(request: (suspend (Permission) -> PermissionStatus)? = null) {
    if (machine.armed || _state.value.arming) return
    missing()?.let { return fail(it, "arm") }
    if (!KeepAliveService.notificationsAllowed(app)) return fail(Problem.NOTIFICATIONS, "arm")
    update { it.copy(arming = true) }
    armJob = scope.launch(start = CoroutineStart.LAZY) {
      try {
        if (request != null && machine.link) {
          val status = Wearables.checkPermissionStatus(Permission.CAMERA).getOrNull()
          if (status != PermissionStatus.Granted && !askCamera(request)) {
            fail(Problem.CAMERA_ACCESS, "arm")
            return@launch
          }
          withTimeoutOrNull(4000L) { while (!visible) delay(50) }
        }
        KeepAliveService.start(app)
        prefs().edit().putBoolean(WANTED, true).apply()
        Journal.add(Ev.ARMED)
        send(StandbyEvent.Armed)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        fail(Problem.BACKGROUND, e.message ?: e.javaClass.simpleName)
      } finally {
        update { it.copy(arming = false) }
        settleService()
        KeepAliveService.refresh()
      }
    }
    armJob?.start()
  }

  /** Bounded, because the answer is lost if Android recreates the screen behind Meta AI. */
  private suspend fun askCamera(request: suspend (Permission) -> PermissionStatus): Boolean =
      withTimeoutOrNull(180_000L) { request(Permission.CAMERA) } == PermissionStatus.Granted

  /** The only way to lose the wish to be on standby. */
  fun disarm() {
    armJob?.cancel()
    armJob = null
    update { it.copy(arming = false) }
    prefs().edit().putBoolean(WANTED, false).apply()
    Journal.add(Ev.DISARMED)
    send(StandbyEvent.Disarmed)
    KeepAliveService.invite(app, KeepAliveService.Invitation.OFF)
  }

  /** Android or the phone maker removed the service. The wish stays, for the next tap or opening. */
  fun serviceLost(detail: String) {
    Journal.add(Ev.SERVICE_LOST, detail)
    armJob?.cancel()
    armJob = null
    update { it.copy(arming = false, problemDetail = detail) }
    send(StandbyEvent.Disarmed)
    send(StandbyEvent.Failed(Problem.BACKGROUND))
    KeepAliveService.invite(app, KeepAliveService.Invitation.LOST)
  }

  // ---- hands-free: triggers ----

  private fun enabled(trigger: Trigger): Boolean = _state.value.let {
    when (trigger) {
      Trigger.TAP -> it.touchControl
      Trigger.MEDIA -> it.mediaControl
      Trigger.MUSIC -> it.musicControl
      Trigger.CAPTURE -> it.captureControl
      Trigger.VOICE -> it.voiceControl
      Trigger.NOTIFICATION, Trigger.BUTTON -> true
    }
  }

  private fun lastSeen(trigger: Trigger): Long? =
      prefs().getLong("seen_${trigger.name}", 0L).takeIf { it > 0L }

  private fun mark(trigger: Trigger, availability: Availability, why: Why? = null) {
    val seen = lastSeen(trigger)
    val real = if (availability == Availability.OPERATIONAL && Triggers.needsProof(trigger) && seen == null)
        Availability.UNCONFIRMED else availability
    val next = TriggerStatus(real, why, seen)
    val before = _state.value.triggers[trigger]
    if (before == next) return
    update { it.copy(triggers = it.triggers + (trigger to next)) }
    if (before?.availability != real || before.why != why) {
      Journal.add(Ev.TRIGGER, "$trigger $real ${why ?: ""}")
      KeepAliveService.refresh()
    }
    settle()
  }

  /** Announces availability once it is known, without waiting for a trigger that keeps failing. */
  private fun settle() {
    if (!machine.armed || !machine.link || machine.talk != Talk.NONE) return
    val own = _state.value.triggers
    val readiness = Triggers.readiness(own)
    val pending = own.any { it.key.handsFree && it.value.availability == Availability.WAITING }
    val early = SystemClock.elapsedRealtime() - openedAt < SETTLE_MS
    if (readiness != Readiness.OPERATIONAL && pending && early) return
    send(StandbyEvent.Settled(readiness))
  }

  private fun openTriggers() {
    Awake.brief(30_000)
    openedAt = SystemClock.elapsedRealtime()
    update { state ->
      state.copy(triggers = Trigger.entries.associateWith {
        TriggerStatus(when {
          !enabled(it) -> Availability.OFF
          it.handsFree -> Availability.WAITING
          else -> Availability.OPERATIONAL
        }, null, lastSeen(it))
      })
    }
    openTap()
    openVoice()
    if (_state.value.mediaControl && !_state.value.compatibility) openMedia()
    setupMusic()
    settleJob?.cancel()
    settleJob = scope.launch {
      delay(SETTLE_MS + 100)
      settle()
    }
  }

  private fun closeTriggers(all: Boolean) {
    retire(tapJob, voiceJob, settleJob)
    tapJob = null
    voiceJob = null
    settleJob = null
    if (!all) return
    MediaWatch.releaseKeys()
    MediaWatch.stop()
    scope.launch { offline.unload() }
    val away = if (machine.armed) Why.GLASSES_AWAY else null
    update { state ->
      state.copy(triggers = state.triggers.mapValues { (trigger, status) ->
        if (!trigger.handsFree || status.availability == Availability.OFF) status
        else status.copy(availability = Availability.UNAVAILABLE, why = away)
      })
    }
  }

  private fun reopenTriggers() {
    if (!machine.armed || !machine.link || machine.talk != Talk.NONE) return
    closeTriggers(true)
    openTriggers()
  }

  private fun inputSources(): Set<InputSource> = buildSet {
    if (_state.value.touchControl) add(InputSource.CAPTOUCH)
    if (_state.value.captureControl) add(InputSource.CAPTURE_BUTTON)
  }

  private fun openTap() {
    val sources = inputSources()
    if (sources.isEmpty()) return
    retire(tapJob)
    val old = cleanup
    tapJob = scope.launch(start = CoroutineStart.LAZY) {
      old?.join()
      TouchInput.standalone(selector, sources,
          if (_state.value.compatibility) 3 else Int.MAX_VALUE, ::tapReport) { gesture(it) }
    }
    tapJob?.start()
  }

  private fun tapReport(report: TouchInput.Report) {
    val now = SystemClock.elapsedRealtime()
    if (report.link == TouchInput.Link.ACTIVE) tapLostAt = 0L
    else {
      if (tapLostAt == 0L) tapLostAt = now
      // Delays stop while the phone sleeps. Stay awake for the first tries, not for a lost cause.
      if (now - tapLostAt < TAP_RECOVERY_MS) Awake.brief(45_000)
    }
    val availability = when (report.link) {
      TouchInput.Link.WAITING -> Availability.WAITING
      TouchInput.Link.ACTIVE -> Availability.OPERATIONAL
      TouchInput.Link.FAILED -> Availability.UNAVAILABLE
    }
    if (enabled(Trigger.TAP)) mark(Trigger.TAP, availability, report.why)
    if (enabled(Trigger.CAPTURE)) mark(Trigger.CAPTURE, availability, report.why)
    if (report.link == TouchInput.Link.WAITING) return
    if (_state.value.compatibility && _state.value.mediaControl) {
      // As in the original: Android keys only take over when direct touch is unavailable.
      if (report.link == TouchInput.Link.FAILED) openMedia() else MediaWatch.releaseKeys()
    }
    if (!report.noSession) {
      refusals = 0
      resetUsed = false
      return
    }
    // Glasses lying on a table, or busy with a call, refuse a session without being stuck.
    if (_state.value.glasses?.worn == false || phoneCall()) return
    refusals++
    if (refusals < 3 || _state.value.compatibility) return
    refusals = 0
    if (!resetUsed) resetSdk()
    else if (!stuckTold && machine.problem == null) {
      stuckTold = true
      fail(Problem.GLASSES_STUCK, "no session after reset")
    }
  }

  private fun openMedia() {
    val listening = MediaWatch.listenForNext(app)
    if (listening && !_state.value.compatibility) MediaWatch.claimKeys(app)
    refreshMedia(listening)
    // After a conversation, Bluetooth music audio can take a few seconds to come back.
    scope.launch {
      delay(4_000)
      if (MediaWatch.keysOpen && machine.talk == Talk.NONE) refreshMedia()
    }
  }

  private fun refreshMedia(listening: Boolean = MediaWatch.keysOpen) {
    if (!machine.armed || !machine.link || !_state.value.mediaControl) return
    when {
      !listening -> mark(Trigger.MEDIA, Availability.UNAVAILABLE, Why.KEYS_REFUSED)
      MediaWatch.glassesOutput(app) || AudioRouter.onGlasses -> mark(Trigger.MEDIA, Availability.OPERATIONAL)
      else -> mark(Trigger.MEDIA, Availability.UNAVAILABLE, Why.AUDIO_ROUTE)
    }
  }

  fun musicEnabled() = _state.value.let { it.standby && it.musicControl && it.hasActiveDevice }

  fun musicProblem(why: Why) {
    if (musicEnabled()) mark(Trigger.MUSIC, Availability.UNAVAILABLE, why)
  }

  private fun setupMusic() {
    if (!musicEnabled()) return
    if (!_state.value.mediaAccess || !MediaWatch.start(app, _state.value.triggerPackage)) {
      MediaWatch.stop()
      musicProblem(Why.NOTIFICATION_ACCESS)
    } else refreshMusic()
  }

  private fun refreshMusic() {
    if (!musicEnabled() || !MediaWatch.isOn) return
    if (MediaWatch.glassesOutput(app)) mark(Trigger.MUSIC, Availability.OPERATIONAL)
    else mark(Trigger.MUSIC, Availability.UNAVAILABLE, Why.AUDIO_ROUTE)
  }

  private fun openVoice() {
    val settings = _state.value
    if (!settings.voiceControl) return
    if (!OfflineCommands.speaks(settings.language)) {
      return mark(Trigger.VOICE, Availability.UNAVAILABLE, Why.LANGUAGE)
    }
    retire(voiceJob)
    val old = cleanup
    voiceJob = scope.launch(start = CoroutineStart.LAZY) {
      old?.join()
      // The glasses refuse a session while their microphone is in use, so touch goes first.
      withTimeoutOrNull(SETTLE_MS) {
        while (_state.value.triggers[Trigger.TAP]?.availability == Availability.WAITING) delay(100)
      }
      listenForStart(settings)
    }
    voiceJob?.start()
  }

  private suspend fun listenForStart(settings: UiState) {
    val backoff = Backoff(listOf(1_200, 3_000, 8_000, 20_000, 60_000))
    while (true) {
      try {
        val routed = settings.glassesMic && !settings.phoneStandby && AudioRouter.enable(app)
        val device = if (routed) AudioRouter.inputDevice(app) else null
        offline.waitFor(settings.streaming, false, device) { bluetooth ->
          backoff.reset()
          if (bluetooth == null) mark(Trigger.VOICE, Availability.UNAVAILABLE, Why.MIC_PAUSED)
          else mark(Trigger.VOICE, Availability.OPERATIONAL)
        }
        // The microphone is released before the glasses are asked for a session.
        AudioRouter.disable(app)
        gesture(Trigger.VOICE, want = true)
        // A start closes this job. Still being here means that it was refused.
        delay(1_500)
        continue
      } catch (e: CancellationException) {
        throw e
      } catch (e: LinkageError) {
        log("Speech library unavailable: ${e.javaClass.simpleName}")
        mark(Trigger.VOICE, Availability.UNAVAILABLE, Why.MIC_ERROR)
        return
      } catch (e: Exception) {
        log("Standby microphone: ${e.message}")
        mark(Trigger.VOICE, Availability.UNAVAILABLE, Why.MIC_ERROR)
      } finally {
        AudioRouter.disable(app)
      }
      delay(backoff.next())
    }
  }

  /** A real event from a trigger. Returns true when it started or stopped something. */
  fun gesture(trigger: Trigger, want: Boolean? = null): Boolean {
    val now = System.currentTimeMillis()
    prefs().edit().putLong("seen_${trigger.name}", now).apply()
    Journal.add(Ev.GESTURE, trigger.name)
    log("Gesture · $trigger")
    val status = _state.value.triggers[trigger] ?: TriggerStatus()
    val availability = if (status.availability == Availability.UNCONFIRMED) Availability.OPERATIONAL
        else status.availability
    update { it.copy(triggers = it.triggers + (trigger to status.copy(availability = availability, lastEvent = now))) }
    if (_state.value.testing == Check.GESTURES) return false
    return press(trigger, want)
  }

  internal fun checked(check: Check, ok: Boolean?, detail: String) {
    Journal.add(Ev.TEST, "$check ${ok ?: "à l'oreille"} $detail")
    update { it.copy(checks = it.checks + (check to Checked(System.currentTimeMillis(), ok, detail))) }
  }

  /** Runs a test. Unless it is about gestures, triggers are closed meanwhile and reopened after. */
  internal fun test(check: Check, body: suspend () -> Unit) {
    if (_state.value.locked) return
    update { it.copy(testing = check) }
    scope.launch {
      val alone = check != Check.GESTURES && check != Check.GEMINI
      try {
        if (alone) {
          closeTriggers(false)
          cleanup?.join()
        }
        body()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        checked(check, false, e.message ?: e.javaClass.simpleName)
      } finally {
        if (alone) AudioRouter.disable(app)
        update { it.copy(testing = null, sessionState = "—", cameraStatus = "Camera off") }
        if (alone && machine.armed && machine.link && machine.talk == Talk.NONE) openTriggers()
      }
    }
  }

  internal fun context(): Context = app
  internal fun geminiKey(): String? = SecureStore.get(app, GEMINI_KEY)
  internal fun show(frame: Bitmap?) = update { it.copy(frame = frame) }

  /** Same as switching standby off and on, without losing the wish if it cannot restart. */
  fun restartStandby() {
    if (_state.value.locked || !machine.armed) return
    reopenTriggers()
  }

  /** Every start and stop goes through here, whatever asked for it. */
  fun press(trigger: Trigger, want: Boolean? = null,
      request: (suspend (Permission) -> PermissionStatus)? = null): Boolean {
    Awake.brief(15_000)
    val now = SystemClock.elapsedRealtime()
    val decision = arbiter.decide(trigger, machine.talk, now, want)
    if (decision == Arbiter.Decision.IGNORE || _state.value.arming || _state.value.testing != null) {
      Journal.add(Ev.GESTURE_IGNORED, "$trigger ${machine.talk}")
      return false
    }
    val settings = _state.value
    if (decision == Arbiter.Decision.STOP) {
      Journal.add(Ev.STOP_ASKED, trigger.name)
      if (settings.compatibility && settings.soundSigns) signals.play(Sound.STOPPED)
      send(StandbyEvent.StopAsked)
      return true
    }
    if (trigger.handsFree && !machine.armed) return false
    if (phoneCall()) {
      Journal.add(Ev.CALL, "départ refusé, $trigger")
      return false
    }
    val problem = missing() ?: if (!wearablesReady || !machine.link) Problem.GLASSES else null
    if (problem != null) {
      fail(problem, "start refused, $trigger")
      return false
    }
    Journal.add(Ev.TALK_BEGIN, trigger.name)
    if (settings.soundSigns) signals.play(if (settings.compatibility) Sound.STARTED else Sound.HEARD, 300L)
    pendingRequest = request
    send(StandbyEvent.StartAsked)
    return true
  }

  // A single tap, or taking the glasses off, pauses the camera: the user is done.
  private fun pausedOnGlasses() {
    if (!machine.talking) return
    log("Glasses paused the camera. Ending the session.")
    Journal.add(Ev.CAMERA, "pause demandée par les lunettes")
    send(StandbyEvent.StopAsked)
  }

  private fun watchPhotoTouch() {
    val state = _state.value
    val sources = inputSources()
    if (!state.running || state.streaming || sources.isEmpty() || !state.standby) return
    photoTouch = scope.launch {
      TouchInput.standalone(selector, sources, 3, ::tapReport) { gesture(it) }
    }
  }

  private fun listenForStop() {
    val settings = _state.value
    if (!settings.standby || !settings.voiceControl || settings.geminiLive ||
        !OfflineCommands.speaks(settings.language)) return
    stopListener = scope.launch {
      try {
        offline.waitFor(settings.streaming, true, AudioRouter.inputDevice(app)) {}
        gesture(Trigger.VOICE, want = false)
      } catch (e: CancellationException) {
        throw e
      } catch (e: LinkageError) {
        log("Offline stop unavailable")
      } catch (e: Exception) {
        log("Voice stop will resume when listening: ${e.message}")
      }
    }
  }

  // ---- calls and audio devices ----

  /**
   * For a headset, a conversation is a phone call, and its gesture to hang up only closes the sound
   * link. Without this, the assistant would go on with the microphone of the phone, in a pocket.
   */
  private fun watchHangUp() {
    var connected = false
    ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
      override fun onReceive(context: Context, intent: Intent) {
        val link = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
        connected = link == BluetoothHeadset.STATE_AUDIO_CONNECTED
        if (link != BluetoothHeadset.STATE_AUDIO_DISCONNECTED || !machine.talking || !AudioRouter.onGlasses ||
            _state.value.compatibility) return
        scope.launch {
          // A weak link may come back by itself, and glasses put away are reported by Meta instead.
          delay(700)
          if (connected || !machine.talking || !AudioRouter.onGlasses) return@launch
          Journal.add(Ev.AUDIO, "liaison du micro fermée")
          if (MediaWatch.bluetoothOutputs(app).isNotEmpty()) press(Trigger.MEDIA, want = false)
        }
      }
    }, IntentFilter(BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED)
  }

  private fun watchAudio() {
    watchHangUp()
    val audio = app.getSystemService(AudioManager::class.java)
    audio.addOnModeChangedListener(app.mainExecutor) { mode ->
      if (mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL) interrupted("appel")
    }
    audio.registerAudioDeviceCallback(object : AudioDeviceCallback() {
      override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = changed()
      override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = changed()
      private fun changed() {
        scope.launch {
          // The selected output settles a little after the device list.
          delay(800)
          if (machine.talk != Talk.NONE) return@launch
          if (MediaWatch.keysOpen) refreshMedia()
          refreshMusic()
        }
      }
    }, null)
  }

  private fun phoneCall(): Boolean =
      app.getSystemService(AudioManager::class.java).mode.let {
        it == AudioManager.MODE_RINGTONE || it == AudioManager.MODE_IN_CALL
      }

  /** A phone call always wins. Standby stays on for afterwards. */
  private fun interrupted(cause: String) {
    if (!machine.talking) return
    Journal.add(Ev.CALL, cause)
    send(StandbyEvent.StopAsked)
  }

  private fun holdFocus() {
    if (_state.value.compatibility) return
    val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setOnAudioFocusChangeListener { change ->
          if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
              interrupted("audio pris par une autre application")
        }
        .build()
    focus = request
    app.getSystemService(AudioManager::class.java).requestAudioFocus(request)
  }

  private fun dropFocus() {
    focus?.let { app.getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
    focus = null
  }

  fun logText(): String = synchronized(logLines) { logLines.joinToString("\n") }

  // ---- conversation: glasses side ----

  /** The gesture only asks. The start signal is played when the assistant really listens. */
  private fun beginTalk() {
    val request = pendingRequest
    pendingRequest = null
    val old = cleanup
    Awake.talk(true)
    update { it.copy(phase = Phase.CONNECTING, question = "", answer = "", requestStatus = "",
        cameraStatus = if (it.streaming) "Connecting video" else "Camera off") }
    if (!_state.value.keepHistory) history.clear()
    startJob = scope.launch(start = CoroutineStart.LAZY) {
      try {
        old?.join()
        begin(request)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        // A disconnection also ends the video with an error. It is not a second problem.
        if (!machine.talking) return@launch
        if (_state.value.glasses?.open == false) {
          Journal.add(Ev.CAMERA, "lunettes pliées")
          send(StandbyEvent.StopAsked)
        } else fail(if (feedSeen) Problem.VIDEO else Problem.GLASSES, e.message ?: e.javaClass.simpleName)
      }
    }
    startJob?.start()
    patienceJob = scope.launch { waitForStart() }
  }

  /** Connecting can take a while. Silence would sound like a failure, and it must not last forever. */
  private suspend fun waitForStart() {
    var waited = 0L
    while (waited < START_LIMIT_MS) {
      delay(START_BEAT_MS)
      if (machine.talk != Talk.STARTING) return
      // Somebody is reading the permission screen of Meta AI. That takes the time it takes.
      if (askingPermission) continue
      waited += START_BEAT_MS
      val settings = _state.value
      if (settings.soundSigns && !settings.compatibility) signals.play(Sound.HEARD, 300L)
    }
    fail(if (feedSeen) Problem.NETWORK else Problem.GLASSES, "start took too long")
  }

  private var askingPermission = false

  /** Whether this conversation received video, to tell a lost camera from glasses that never answered. */
  private var feedSeen = false
  private var feedSince = 0L

  private suspend fun begin(requestPermission: (suspend (Permission) -> PermissionStatus)?) {
    feedSeen = false
    var granted = false
    Wearables.checkPermissionStatus(Permission.CAMERA)
        .onSuccess { status -> granted = status == PermissionStatus.Granted }
        .onFailure { error, _ -> log("Camera permission check: ${error.description}") }
    if (!granted && requestPermission != null) {
      askingPermission = true
      try {
        granted = askCamera(requestPermission)
      } finally {
        askingPermission = false
      }
      // Meta AI covered this app. Android gives the microphone back once it is visible again.
      withTimeoutOrNull(4000L) { while (!visible) delay(50) }
    }
    if (!machine.talking) return
    if (!granted) return fail(Problem.CAMERA_ACCESS, "no standing camera access")
    if (!KeepAliveService.active) {
      try {
        KeepAliveService.start(app)
      } catch (e: Exception) {
        log("Could not start background mode: ${e.message}")
        if (!visible) return fail(Problem.BACKGROUND, e.message.orEmpty())
      }
    }
    if (_state.value.streaming) {
      val source = VideoFeed()
      feed = source
      source.run(selector, { stage ->
        log(stage)
        Journal.add(Ev.CAMERA, stage)
        update { it.copy(cameraStatus = stage, sessionState = stage) }
      }, ::pausedOnGlasses, { session ->
        val sources = inputSources()
        if (sources.isNotEmpty()) TouchInput.attach(session, sources, ::tapReport) { gesture(it) }
      }) {
        feedSeen = true
        feedSince = SystemClock.elapsedRealtime()
        if (_state.value.geminiLive) startLive() else startVoice()
      }
    } else {
      watchPhotoTouch()
      startVoice()
    }
  }

  fun stop() = send(StandbyEvent.StopAsked)

  private fun shutdown() {
    Awake.brief(15_000)
    voiceActive = false
    liveTimer?.cancel()
    liveTimer = null
    liveStop?.cancel()
    liveStop = null
    live?.stop()
    live = null
    liveAttempt = 0
    liveHandle = null
    liveModel = null
    liveBasic = false
    liveWatchRefused = false
    liveTried.clear()
    if (liveAnswers > 0) Journal.add(Ev.GEMINI, "$liveAnswers réponses, $liveTokens jetons")
    liveAnswers = 0
    liveTokens = 0
    // A low rate here means that the microphone starves the video on the shared Bluetooth link.
    if (feedSeen) feed?.takeIf { it.count > 0 }?.let {
      Journal.add(Ev.CAMERA, "${it.count} images en ${(SystemClock.elapsedRealtime() - feedSince) / 1000} s, ${it.info}")
    }
    feed = null
    arbiter.changed(SystemClock.elapsedRealtime())
    retire(startJob, turnJob, listenJob, photoTouch, stopListener, silenceJob, patienceJob)
    startJob = null
    listenJob = null
    turnJob = null
    photoTouch = null
    stopListener = null
    silenceJob = null
    patienceJob = null
    stt?.destroy()
    stt = null
    tts?.stop()
    AudioRouter.disable(app)
    dropFocus()
    update {
      it.copy(
          speechHint = "",
          phase = Phase.IDLE,
          partial = "",
          sessionState = "—",
          cameraStatus = "Camera off",
          audioStatus = "Microphone idle",
          requestStatus = "",
          frame = null,
      )
    }
    val released = cleanup
    scope.launch {
      released?.join()
      Journal.add(Ev.TALK_END)
      Awake.talk(false)
      arbiter.changed(SystemClock.elapsedRealtime())
      send(StandbyEvent.TalkClosed)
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
    localSpeech = _state.value.localQuestions && OfflineCommands.speaks(speechLanguage())
    recovery.begin(localSpeech)
    deviceOnly = false
    errorStreak = 0
    log("Question recognition · " + if (localSpeech) "on device" else "Android")
    val recognizer = stt ?: Stt(app, sttCallbacks).also { stt = it }
    if (!localSpeech && !recognizer.isAvailable()) {
      fail(Problem.MICROPHONE, "no speech recognition service")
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
    send(StandbyEvent.TalkReady)
    if (localSpeech) {
      listenJob = scope.launch(start = CoroutineStart.LAZY) {
        val heard = try {
          offline.waitFor(_state.value.streaming, false, AudioRouter.inputDevice(app),
              partial = { value -> update { it.copy(partial = value, speechHint = "") } }) { bluetooth ->
            update { it.copy(audioStatus = when (bluetooth) {
              true -> "Bluetooth microphone · on device"
              false -> "Phone microphone · on device"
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
      fail(Problem.MICROPHONE, "no speech recognizer")
    } else {
      update { it.copy(speechHint = app.getString(R.string.hint_repeat)) }
      listenAfter(350)
    }
  }

  private fun recoverRecognition() {
    if (!voiceActive || _state.value.geminiLive) return
    stt?.destroy()
    val local = OfflineCommands.speaks(speechLanguage())
    val available = runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(app) }.getOrDefault(false)
    val next = recovery.disconnected(local, available)
    log("Recognition recovery · $next")
    when (next) {
      SpeechRecovery.Next.LOCAL -> {
        localSpeech = true
        deviceOnly = false
      }
      SpeechRecovery.Next.ANDROID_DEVICE -> deviceOnly = true
      SpeechRecovery.Next.RECONNECT -> deviceOnly = false
      SpeechRecovery.Next.END -> {
        fail(Problem.MICROPHONE, "speech service disconnected repeatedly")
        return
      }
    }
    update { it.copy(partial = "", speechHint = app.getString(R.string.hint_repeat)) }
    listenAfter(600)
  }

  private fun speechLanguage(): String =
      _state.value.language.ifBlank { "fr-FR" }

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
              fail(Problem.MICROPHONE, "no microphone permission")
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
      val hint = app.getString(R.string.hint_repeat)
      log("Question skipped")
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
    update { it.copy(speechHint = "", partial = "", requestStatus = "") }
    turnJob = scope.launch(start = CoroutineStart.LAZY) {
      try {
        previous?.join()
        runTurn(intent, heard)
      } catch (e: Exception) {
        if (!currentCoroutineContext().isActive || !voiceActive) throw e
        stopListener?.cancelAndJoin()
        stopListener = null
        tts?.stop()
        notice(Problem.OTHER, "question interrupted: ${e.javaClass.simpleName}")
        awaitSpeechEnd()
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
      } ?: error("Pas de photo. Essayez le réglage « Photo par courte vidéo »")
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
          latencyMs = null, requestStatus = "",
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
        notice(Problem.VIDEO, e.message ?: e.javaClass.simpleName)
        update { it.copy(cameraStatus = cameraIdle()) }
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
          val reply = gemini.generate(key, settings.geminiModel, Prompts.turn(speechLanguage(), jpeg != null), history.toList(), question, jpeg) { status ->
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
                      instructions = Prompts.turn(speechLanguage(), jpeg != null),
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
      update { it.copy(signedIn = ChatGptAuth.isSignedIn(app)) }
      fail(Problem.SIGN_IN, e.message.orEmpty())
      return
    } catch (e: Exception) {
      val status = (e as? ApiException)?.status
      notice(when {
        SpeechRecovery.subscriptionLimit(_state.value.liveMode, e.message) || status == 429 -> Problem.QUOTA
        status == 401 || status == 403 -> Problem.KEY
        status == 404 -> Problem.MODEL
        e is java.io.IOException && status == null -> Problem.NETWORK
        else -> Problem.SERVICE
      }, "${if (_state.value.liveMode) "Gemini" else "ChatGPT"}: ${e.message}")
      awaitSpeechEnd()
    }
    stopListener?.cancelAndJoin()
    stopListener = null
    if (voiceActive) listen()
  }

  /** Listening must not start while the answer is still playing, or it would hear itself. */
  private suspend fun awaitSpeechEnd() {
    val speech = tts ?: return
    delay(200)
    if (withTimeoutOrNull(180_000L) { while (speech.isSpeaking) delay(100); true } != true) speech.stop()
    delay(350)
  }

  private fun cleanForSpeech(text: String): String =
      text.replace(Regex("[*#`_>|]"), "").replace(Regex("\\s+"), " ").trim()

  private suspend fun startLive() {
    val key = SecureStore.get(app, GEMINI_KEY) ?: return fail(Problem.NO_KEY)
    val routed = AudioRouter.enableCall(app, _state.value.glassesMic)
    holdFocus()
    voiceActive = true
    Journal.add(Ev.AUDIO, if (routed) "micro des lunettes" else "micro du téléphone")
    update { it.copy(audioStatus = if (routed) "Glasses audio connected" else "Phone microphone") }
    lastVoice = SystemClock.elapsedRealtime()
    silenceJob = scope.launch {
      while (true) {
        delay(10_000)
        // A long reading is not silence.
        if (_state.value.phase == Phase.SPEAKING) lastVoice = SystemClock.elapsedRealtime()
        val limit = _state.value.silenceMinutes * 60_000L
        if (limit > 0 && SystemClock.elapsedRealtime() - lastVoice > limit) {
          Journal.add(Ev.GEMINI, "silence")
          send(StandbyEvent.StopAsked)
        }
      }
    }
    connectLive(key)
  }

  private fun connectLive(key: String) {
    val source = feed ?: return
    liveTimer?.cancel()
    live?.stop()
    val events = LiveEvents()
    val model = liveModel ?: _state.value.geminiLiveModel
    liveTried += model
    val watching = _state.value.watchVideo && !_state.value.compatibility && !liveBasic &&
        !liveWatchRefused && GeminiLive.canWatch(model)
    val session = GeminiLive(
        network = googleNetwork,
        selectedModel = model,
        apiKey = key,
        instructions = Prompts.live(speechLanguage(), watching),
        language = speechLanguage(),
        resumeHandle = liveHandle,
        fullSetup = !liveBasic,
        watching = watching,
        bargeIn = true,
        inputDevice = AudioRouter.inputDevice(app),
        callAudio = AudioRouter.isRouted,
        feed = source,
        events = events,
    )
    events.owner = session
    live = session
    Journal.add(Ev.GEMINI, "connexion $model" + if (watching) ", peut parler en premier" else "")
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
      fail(Problem.SERVICE, "Gemini Live could not start: ${e.javaClass.simpleName}")
    }
  }

  /** Quotas and retirements are per model, so another Live model may still answer. */
  private fun nextLiveModel(): String? =
      GeminiModel.liveOrder(_state.value.geminiModels.filter { it.live }.map { it.id }
          .ifEmpty { GeminiLive.KNOWN_MODELS })
          .firstOrNull { it !in liveTried }

  private class LiveEvents : GeminiLive.Events {
    lateinit var owner: GeminiLive

    private fun onMain(block: () -> Unit) {
      scope.launch { if (live === owner && voiceActive) block() }
    }

    override fun onReady() = onMain {
      liveTimer?.cancel()
      liveTurnDone = true
      lastVoice = SystemClock.elapsedRealtime()
      send(StandbyEvent.TalkReady)
      checked(Check.GEMINI, true, "Live ${liveModel ?: _state.value.geminiLiveModel}")
      update { it.copy(phase = Phase.LISTENING, requestStatus = "Sharing audio and video with Gemini Live") }
    }

    override fun onUserText(delta: String) = onMain {
      lastVoice = SystemClock.elapsedRealtime()
      val heard = if (liveTurnDone) delta else _state.value.question + delta
      liveStop?.cancel()
      if (Commands.endsWithStop(heard)) liveStop = scope.launch {
        // The sentence may go on: "arrête la conversation" can become something else.
        delay(800)
        if (live === owner) gesture(Trigger.VOICE, want = false)
      }
      update { it.copy(question = heard, answer = if (liveTurnDone) "" else it.answer) }
      liveTurnDone = false
    }

    override fun onModelText(delta: String) = onMain {
      if (liveTurnDone && owner.watching) Journal.add(Ev.GEMINI, "réponse sans question entendue")
      if (liveTurnDone) update { it.copy(question = "", answer = delta) }
      else update { it.copy(answer = it.answer + delta) }
      liveTurnDone = false
    }

    override fun onModelSpeaking(speaking: Boolean) = onMain {
      lastVoice = SystemClock.elapsedRealtime()
      update { it.copy(phase = if (speaking) Phase.SPEAKING else Phase.LISTENING) }
    }

    override fun onTurnComplete() = onMain { liveTurnDone = true; liveAttempt = 0 }
    override fun onTokens(count: Int) = onMain { liveAnswers++; liveTokens += count }
    override fun onResumeHandle(handle: String) = onMain { liveHandle = handle }

    override fun onGoAway() = onMain {
      val key = SecureStore.get(app, GEMINI_KEY)
      if (key != null) connectLive(key) else fail(Problem.NO_KEY)
    }

    override fun onFrameSent(jpeg: ByteArray) {
      val preview = Frames.preview(jpeg)
      onMain {
        if (_state.value.frame == null) checked(Check.VIDEO, true, feed?.info.orEmpty())
        update { it.copy(frame = preview) }
      }
    }

    override fun onMicrophone(bluetooth: Boolean, peak: Int) = onMain {
      // A live microphone is never perfectly silent. Zero means that Android muted it.
      checked(Check.MICROPHONE, peak > 0, "${if (bluetooth) "Bluetooth" else "téléphone"}, niveau $peak")
    }

    override fun onClosed(reason: String, wasReady: Boolean) = onMain {
      liveTimer?.cancel()
      live = null
      owner.stop()
      val key = SecureStore.get(app, GEMINI_KEY) ?: return@onMain fail(Problem.NO_KEY)
      val decision = LiveEnd.decide(reason, wasReady, liveAttempt, liveBasic, liveHandle != null)
      Journal.add(Ev.GEMINI, "fermeture $reason, ${decision.next}")
      fun again(waitMs: Long) {
        update { it.copy(phase = Phase.CONNECTING, requestStatus = "Reconnecting Gemini Live") }
        liveTimer = scope.launch {
          delay(waitMs)
          if (voiceActive && live == null && _state.value.geminiLive) connectLive(key)
        }
      }
      when (decision.next) {
        LiveEnd.Next.FINISH -> {
          Journal.add(Ev.STOP_ASKED, "Gemini, $reason")
          send(StandbyEvent.StopAsked)
        }
        LiveEnd.Next.FAIL -> fail(decision.problem, reason)
        LiveEnd.Next.RETRY -> {
          liveAttempt++
          if (!wasReady) liveHandle = null
          again(1000L * liveAttempt)
        }
        LiveEnd.Next.RETRY_BASIC -> {
          if (owner.watching) liveWatchRefused = true else liveBasic = true
          liveHandle = null
          again(300)
        }
        LiveEnd.Next.OTHER_MODEL -> {
          val next = nextLiveModel()
          if (next == null) fail(decision.problem, reason)
          else {
            liveModel = next
            liveHandle = null
            liveBasic = false
            again(300)
          }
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
