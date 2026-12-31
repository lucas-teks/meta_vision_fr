package com.keonyrus.tupovision

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log

/**
 * Keeps the conversation alive with the screen off: a foreground service with a notification and a
 * partial wake lock. The work itself lives in [Engine].
 */
class KeepAliveService : Service() {

  companion object {
    private const val TAG = "TupoVision"
    private const val CHANNEL_ID = "conversation"
    private const val NOTIFICATION_ID = 1001
    private const val ACTION_END_SESSION = "com.keonyrus.tupovision.END_SESSION"
    private const val ACTION_DISABLE = "com.keonyrus.tupovision.DISABLE"
    private var instance: KeepAliveService? = null
    val active: Boolean get() = instance != null

    fun notificationsAllowed(context: Context): Boolean {
      val manager = context.getSystemService(NotificationManager::class.java)
      return manager.areNotificationsEnabled() &&
          manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun refresh() {
      val service = instance ?: return
      if (!Engine.state.value.running && !Engine.state.value.standby) return
      runCatching {
        service.getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, service.buildNotification())
      }
    }
    private const val WAKELOCK_TAG = "TupoVision::Conversation"
    // Backstop for a leaked lock; the normal release is in releaseWakeLock().
    private const val WAKELOCK_TIMEOUT_MS = 3L * 60L * 60L * 1000L

    fun start(context: Context) {
      context.startForegroundService(Intent(context, KeepAliveService::class.java))
    }

    fun stop(context: Context) {
      context.stopService(Intent(context, KeepAliveService::class.java))
    }
  }

  private var wakeLock: PowerManager.WakeLock? = null

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_END_SESSION -> Engine.stop()
      ACTION_DISABLE -> {
        Engine.disarm()
        Engine.stop()
      }
    }
    if (!Engine.state.value.standby && !Engine.state.value.running) {
      stopSelfResult(startId)
      return START_NOT_STICKY
    }
    if (instance !== this) {
      try {
        startForeground(NOTIFICATION_ID, buildNotification(), serviceTypes())
        instance = this
        acquireWakeLock()
      } catch (e: Exception) {
        Log.e(TAG, "Could not enter the foreground", e)
        instance = null
        Engine.serviceLost()
        stopSelf()
      }
    } else refresh()
    return START_NOT_STICKY
  }

  override fun onDestroy() {
    if (instance === this) {
      instance = null
      Engine.serviceLost()
    }
    releaseWakeLock()
    super.onDestroy()
  }

  /** The microphone type is only legal once the user has granted the microphone. */
  private fun serviceTypes(): Int {
    val micGranted =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    return if (micGranted) {
      ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
          ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
    } else {
      ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
    }
  }

  private fun buildNotification(): Notification {
    val manager = getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(
        NotificationChannel(CHANNEL_ID, "Conversation", NotificationManager.IMPORTANCE_LOW).apply {
          setShowBadge(false)
        },
    )
    val open =
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    val end = PendingIntent.getService(this, 1, Intent(this, KeepAliveService::class.java)
        .setAction(ACTION_END_SESSION), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val disable = PendingIntent.getService(this, 2, Intent(this, KeepAliveService::class.java)
        .setAction(ACTION_DISABLE), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val state = Engine.state.value
    val label = when {
      state.running && state.geminiLive -> "Sharing audio and video with Gemini Live"
      state.running && state.streaming -> "Glasses video stream active"
      state.running -> "Voice conversation active"
      state.voiceControl && state.streaming -> "Camera off · Listening for “start with video”"
      state.voiceControl -> "Camera off · Listening for “start conversation”"
      else -> "Camera off · Waiting for glasses controls"
    }
    return Notification.Builder(this, CHANNEL_ID)
        .setContentTitle(if (state.running) "Meta Vision" else "Meta Vision · Standby")
        .setContentText(label)
        .setOnlyAlertOnce(true)
        .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        .apply {
          if (state.running) addAction(Notification.Action.Builder(null, "Stop conversation", end).build())
          if (state.standby) addAction(Notification.Action.Builder(null, "Turn off all", disable).build())
        }
        .setSmallIcon(R.drawable.ic_stat)
        .setOngoing(true)
        .setContentIntent(open)
        .setCategory(Notification.CATEGORY_SERVICE)
        .build()
  }

  private fun acquireWakeLock() {
    if (wakeLock != null) return
    val power = getSystemService(Context.POWER_SERVICE) as PowerManager
    wakeLock =
        power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKELOCK_TAG).apply {
          acquire(WAKELOCK_TIMEOUT_MS)
        }
  }

  private fun releaseWakeLock() {
    wakeLock?.let { if (it.isHeld) it.release() }
    wakeLock = null
  }
}
