package com.keonyrus.tupovision

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaRouter
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService

/**
 * Exists only so the user can grant this app "notification access", which Android requires before
 * an app may see other apps' media sessions. It reads no notifications.
 */
class MediaWatchService : NotificationListenerService()

/** Android passes on Bluetooth keys without a time, which reads as zero. Only a dated key can be old. */
internal fun freshKey(eventTime: Long, now: Long): Boolean = eventTime == 0L || now - eventTime in 0L..1800L

/** Optional music shortcut. Android reports playback, not the identity of the person who asked. */
object MediaWatch {
  const val DEFAULT_TRIGGER = "com.spotify.music"
  private val handler = Handler(Looper.getMainLooper())
  private var manager: MediaSessionManager? = null
  private var context: Context? = null
  private var trigger = DEFAULT_TRIGGER
  private var generation = 0
  private var baseline = true
  private var expected = ""
  private var expectedRoute: String? = null
  private var candidate = 0
  private var previousPlayback = false
  private val edges = RemoteControl.PlaybackEdge()
  private val watched = HashMap<MediaSession.Token, Pair<MediaController, MediaController.Callback>>()
  private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener {
    if (manager != null) sync(it.orEmpty())
  }

  val isOn: Boolean get() = manager != null

  fun hasAccess(context: Context): Boolean {
    val enabled =
        Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            ?: return false
    return enabled.split(":").any {
      ComponentName.unflattenFromString(it)?.packageName == context.packageName
    }
  }

  /** Bluetooth devices that music can play through right now, by name. */
  fun bluetoothOutputs(context: Context): List<String> {
    val audio = context.getSystemService(AudioManager::class.java)
    return runCatching {
          audio
              .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
              .filter {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
              }
              .map { it.productName?.toString().orEmpty() }
              .filter { it.isNotBlank() }
              .distinct()
        }
        .getOrDefault(emptyList())
  }

  /** The Bluetooth device Android has selected for music, or null when it is not Bluetooth. */
  private fun bluetoothRoute(context: Context): String? {
    // On newer phones MediaRouter sometimes just says “This phone” while audio uses Bluetooth.
    if (Build.VERSION.SDK_INT >= 33) {
      val devices = runCatching {
        context.getSystemService(AudioManager::class.java).getAudioDevicesForAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
      }.getOrNull()
      if (!devices.isNullOrEmpty()) {
        val device = devices.singleOrNull() ?: return null
        return when (device.type) {
          AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET,
          AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> device.productName?.toString()
          else -> null
        }
      }
    }
    return runCatching {
            val route =
                context
                    .getSystemService(MediaRouter::class.java)
                    .getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO)
            if (route.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH) {
              route.name?.toString()
            } else {
              null
            }
          }
          .getOrNull()
  }

  /** Whether ordinary media sound, such as an announcement, would be heard in the glasses. */
  fun glassesOutput(app: Context): Boolean {
    val route = bluetoothRoute(app) ?: return false
    if (RemoteControl.isGlasses(route)) return true
    // Some phones only report a generic Bluetooth route. Renamed glasses are still recognizable
    // when they are the only Bluetooth audio device and Meta reports them as connected.
    return Engine.state.value.hasActiveDevice && bluetoothOutputs(app).size == 1
  }

  /** A music fallback needs an identifiable glasses route, never just the first paired device. */
  private fun bindGlasses(app: Context): Boolean {
    val names = bluetoothOutputs(app)
    val route = bluetoothRoute(app)
    val known = names.filter(RemoteControl::isGlasses)
    expected = known.firstOrNull { it == route }
        ?: known.singleOrNull() ?: route?.takeIf(RemoteControl::isGlasses) ?: return false
    expectedRoute = route?.takeIf { it == expected || (names.size == 1 && it !in names &&
        it.lowercase() in setOf("bluetooth", "bluetooth audio", "bluetooth headset")) }
    return true
  }

  private fun callRoute(app: Context): String? = runCatching {
    val current = app.getSystemService(AudioManager::class.java).communicationDevice
    current?.takeIf { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }?.productName?.toString()
  }.getOrNull()

  // The media route may disappear while the glasses own the call microphone.
  private fun correctRoute(app: Context): Boolean {
    if (expected.isEmpty() && !bindGlasses(app)) return false
    val names = bluetoothOutputs(app)
    val route = bluetoothRoute(app)
    if (route == null) return AudioRouter.isRouted && callRoute(app) == expected &&
        names.none { it != expected }
    return route == expected || (route == expectedRoute && names.singleOrNull() == expected)
  }

  private var keys: MediaSession? = null
  val keysOpen: Boolean get() = keys != null
  private val keyHandler = Handler(Looper.getMainLooper())

  fun releaseKeys() {
    val session = keys
    keys = null
    keyHandler.removeCallbacksAndMessages(null)
    runCatching { session?.release() }
  }

  /**
   * Android hands media keys to the app that made a sound last, which may be a video player. An
   * unheard moment of silence puts this app first. Music that is playing keeps its own keys.
   */
  fun claimKeys(app: Context) {
    if (keys == null || app.getSystemService(AudioManager::class.java).isMusicActive) return
    Thread {
      runCatching {
        val silence = ShortArray(16_000 * 3 / 10)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(16_000)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(silence.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        try {
          track.write(silence, 0, silence.size)
          track.play()
          Thread.sleep(500)
        } finally {
          track.release()
        }
      }.onFailure { Engine.log("Could not claim the media keys: ${it.javaClass.simpleName}") }
    }.start()
  }

  private fun ignored(why: String): Boolean {
    Journal.add(Ev.GESTURE_IGNORED, "MEDIA $why")
    return false
  }

  /** Only accept a physical Next key. Never treat phone transport UI, focus loss or pause as a tap. */
  @Suppress("DEPRECATION")
  fun listenForNext(app: Context): Boolean {
    if (keys != null) return true
    return try {
      val remote = MediaSession(app, "MetaVisionGlasses")
      keys = remote
      remote.setCallback(object : MediaSession.Callback() {
        override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
          if (keys !== remote || mediaButtonIntent.action != Intent.ACTION_MEDIA_BUTTON) return false
          val key = mediaButtonIntent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return false
          if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) {
            Journal.add(Ev.KEY, KeyEvent.keyCodeToString(key.keyCode).removePrefix("KEYCODE_"))
          }
          if (key.keyCode != KeyEvent.KEYCODE_MEDIA_NEXT) return false
          if (key.action != KeyEvent.ACTION_DOWN || key.repeatCount != 0) return true
          val state = Engine.state.value
          if (!state.standby || !state.mediaControl || !state.hasActiveDevice) return ignored("inactif")
          if (!freshKey(key.eventTime, SystemClock.uptimeMillis())) return ignored("trop ancien")
          val call = callRoute(app)
          // Stopping is always allowed: the sound may already have left the glasses by then.
          if (!state.running && !glassesOutput(app) && (call == null || !RemoteControl.isGlasses(call))) {
            return ignored("son hors des lunettes")
          }
          return Engine.gesture(Trigger.MEDIA)
        }
      }, keyHandler)
      remote.setPlaybackState(PlaybackState.Builder()
          .setActions(PlaybackState.ACTION_SKIP_TO_NEXT)
          .setState(PlaybackState.STATE_PAUSED, 0L, 0f).build())
      remote.isActive = true
      true
    } catch (e: Exception) {
      Engine.log("Android media keys unavailable: ${e.javaClass.simpleName}")
      releaseKeys()
      false
    }
  }

  fun start(app: Context, packageName: String): Boolean {
    stop()
    if (!hasAccess(app)) return false
    context = app.applicationContext
    trigger = packageName.trim().ifEmpty { DEFAULT_TRIGGER }
    bindGlasses(app)
    val sessions = app.getSystemService(MediaSessionManager::class.java)
    val listener = ComponentName(app, MediaWatchService::class.java)
    return try {
      manager = sessions
      sessions.addOnActiveSessionsChangedListener(sessionsListener, listener, handler)
      sync(sessions.getActiveSessions(listener))
      baseline = false
      // A few Android builds omit a callback when a suspended music process is restored.
      val token = generation
      val refresh = object : Runnable {
        override fun run() {
          if (generation != token || manager == null) return
          try {
            sync(sessions.getActiveSessions(listener))
            handler.postDelayed(this, 1000)
          } catch (_: SecurityException) {
            stop()
            Engine.musicProblem(Why.NOTIFICATION_ACCESS)
          }
        }
      }
      handler.postDelayed(refresh, 1000)
      true
    } catch (_: SecurityException) {
      stop()
      false
    }
  }

  fun stop() {
    generation++
    candidate++
    handler.removeCallbacksAndMessages(null)
    val old = manager
    manager = null
    runCatching { old?.removeOnActiveSessionsChangedListener(sessionsListener) }
    watched.values.forEach { (controller, callback) -> runCatching { controller.unregisterCallback(callback) } }
    watched.clear()
    context = null
    expected = ""
    expectedRoute = null
    baseline = true
    previousPlayback = false
    edges.update(false, true)
  }

  private fun sync(controllers: List<MediaController>) {
    val selected = controllers.filter { it.packageName == trigger }
    val current = selected.map { it.sessionToken }.toSet()
    for (token in watched.keys.filter { it !in current }) {
      watched.remove(token)?.let { (c, callback) -> runCatching { c.unregisterCallback(callback) } }
    }
    for (controller in selected) {
      if (controller.sessionToken in watched) continue
      val token = generation
      val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
          if (token == generation && watched[controller.sessionToken]?.second === this) {
            evaluate(controller, state)
          }
        }
        override fun onAudioInfoChanged(info: MediaController.PlaybackInfo) {
          if (token == generation) evaluate()
        }
      }
      controller.registerCallback(callback, handler)
      watched[controller.sessionToken] = controller to callback
    }
    evaluate()
  }

  private fun evaluate(changed: MediaController? = null, event: PlaybackState? = null) {
    val controllers = watched.values.map { it.first }
    fun code(c: MediaController) = if (c === changed && event != null) event.state else c.playbackState?.state
    val active = controllers.firstOrNull { code(it) == PlaybackState.STATE_PLAYING }
    val stopped = controllers.all {
      when (code(it)) {
        PlaybackState.STATE_PAUSED, PlaybackState.STATE_STOPPED, PlaybackState.STATE_ERROR,
        PlaybackState.STATE_NONE, null -> true
        else -> false
      }
    }
    if (stopped && previousPlayback) {
      candidate++
      previousPlayback = false
    }
    if (active != null) previousPlayback = true
    if (edges.update(active != null, stopped, baseline) && active != null) {
      val id = ++candidate
      if (!Engine.musicEnabled()) return
      Engine.log("Selected music app started playback")
      if (!allowedScreen()) {
        Engine.log("Music ignored · the phone is in use")
        return
      }
      // Spotify takes the sound before it reports playing, which may already have ended the talk.
      val wasTalking = Engine.state.value.let { it.running || it.stage == Stage.STOPPING }
      tryPlayback(id, active, wasTalking, 0)
    }
  }

  private fun allowedScreen(): Boolean {
    val app = context ?: return false
    return Engine.visible || !app.getSystemService(PowerManager::class.java).isInteractive ||
        app.getSystemService(KeyguardManager::class.java).isKeyguardLocked
  }

  private fun tryPlayback(id: Int, controller: MediaController, wasTalking: Boolean, attempt: Int) {
    val app = context ?: return
    if (id != candidate || !allowedScreen() || !Engine.musicEnabled() ||
        (!wasTalking && Engine.state.value.running) || controller.sessionToken !in watched) return
    if (controller.playbackInfo?.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE) {
      Engine.musicProblem(Why.AUDIO_ROUTE)
      return
    }
    if (controller.playbackState?.state != PlaybackState.STATE_PLAYING ||
        controller.playbackInfo?.playbackType != MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL ||
        !correctRoute(app)) {
      // Bluetooth routing and Spotify's local playback flag can settle after PLAYING arrives.
      if (attempt < 15) handler.postDelayed({ tryPlayback(id, controller, wasTalking, attempt + 1) }, 200)
      else Engine.musicProblem(Why.AUDIO_ROUTE)
      return
    }
    Engine.gesture(Trigger.MUSIC, want = !wasTalking)
    // The gesture only meant the assistant, even when it came too early to count.
    runCatching { controller.transportControls.pause() }
  }
}
