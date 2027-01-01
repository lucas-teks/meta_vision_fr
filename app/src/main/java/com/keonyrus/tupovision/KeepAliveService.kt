package com.keonyrus.tupovision

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log

/**
 * Keeps the assistant alive with the screen off, and carries the notification that can start, stop
 * and restore it. The work itself lives in [Engine]. Android only lets this service use the
 * microphone if it was created by a visible app or a tap, so it stays up while the glasses are away.
 */
class KeepAliveService : Service() {

  /** Why the user is invited to switch the assistant on again. */
  enum class Invitation(val text: Int) {
    OFF(R.string.notification_off), LOST(R.string.notification_lost),
    REBOOT(R.string.notification_reboot), UPDATED(R.string.notification_updated),
  }

  companion object {
    private const val TAG = "AssistantVisuel"
    private const val CHANNEL_ID = "assistant"
    private const val NOTIFICATION_ID = 1001
    private const val INVITATION_ID = 1002
    private const val ACTION_RUN = "fr.mvfr.assistant.RUN"
    private const val ACTION_TALK = "fr.mvfr.assistant.TALK"
    private const val ACTION_STOP = "fr.mvfr.assistant.STOP"
    private const val ACTION_ENABLE = "fr.mvfr.assistant.ENABLE"
    private const val ACTION_DISABLE = "fr.mvfr.assistant.DISABLE"
    private var instance: KeepAliveService? = null
    val active: Boolean get() = instance != null

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    fun notificationsAllowed(context: Context): Boolean {
      val manager = manager(context)
      return manager.areNotificationsEnabled() &&
          manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    /** Silent, but visible on the lock screen: it is the permanent fallback for a start. */
    private fun channel(context: Context) {
      manager(context).createNotificationChannel(
          NotificationChannel(CHANNEL_ID, context.getString(R.string.notification_channel),
              NotificationManager.IMPORTANCE_DEFAULT).apply {
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
          })
    }

    private fun command(context: Context, action: String): PendingIntent =
        PendingIntent.getForegroundService(context, action.hashCode(),
            Intent(context, KeepAliveService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun open(context: Context): PendingIntent =
        PendingIntent.getActivity(context, 0,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun builder(context: Context, title: String, text: String): Notification.Builder {
      channel(context)
      return Notification.Builder(context, CHANNEL_ID)
          .setContentTitle(title)
          .setContentText(text)
          .setStyle(Notification.BigTextStyle().bigText(text))
          .setSmallIcon(R.drawable.ic_stat)
          .setOnlyAlertOnce(true)
          .setOngoing(true)
          .setVisibility(Notification.VISIBILITY_PUBLIC)
          .setCategory(Notification.CATEGORY_SERVICE)
    }

    private fun Notification.Builder.button(context: Context, text: Int, action: String) =
        addAction(Notification.Action.Builder(null, context.getString(text), command(context, action)).build())

    /** A plain notification: one tap creates the service again, microphone included. */
    fun invite(context: Context, why: Invitation) {
      val text = context.getString(why.text)
      manager(context).notify(INVITATION_ID,
          builder(context, context.getString(R.string.app_name), text)
              .setContentIntent(command(context, ACTION_ENABLE))
              .button(context, R.string.action_enable, ACTION_ENABLE)
              .build())
    }

    fun refresh() {
      val service = instance ?: return
      if (!Engine.needsService()) return
      runCatching { manager(service).notify(NOTIFICATION_ID, service.buildNotification()) }
    }

    fun start(context: Context) {
      if (instance != null) return
      context.startForegroundService(Intent(context, KeepAliveService::class.java).setAction(ACTION_RUN))
    }

    /**
     * Never calls stopService on a service that is still starting: Android crashes an app whose
     * service is stopped before it reached the foreground. Such a service stops itself instead.
     */
    fun stop(context: Context) {
      instance?.finish()
    }
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent == null) {
      // Android restarted us after killing the process. The microphone cannot be reopened from here.
      Journal.add(Ev.SERVICE_LOST, "restarted by Android")
      if (Engine.wanted()) invite(this, Invitation.LOST)
      stopSelf()
      return START_NOT_STICKY
    }
    // Every start must reach the foreground, even one that only carries a button press.
    if (!enterForeground()) return START_NOT_STICKY
    when (intent.action) {
      ACTION_ENABLE -> Engine.arm()
      ACTION_DISABLE -> Engine.disarm()
      ACTION_TALK -> Engine.press(Trigger.NOTIFICATION, want = true)
      ACTION_STOP -> Engine.press(Trigger.NOTIFICATION, want = false)
    }
    if (Engine.needsService()) refresh()
    else {
      finish()
      // Without this, a refused start would leave nothing to tap on.
      if (intent.action == ACTION_ENABLE) invite(this, Invitation.OFF)
    }
    return START_STICKY
  }

  private fun enterForeground(): Boolean {
    if (instance === this) return true
    return try {
      startForeground(NOTIFICATION_ID, buildNotification(), serviceTypes())
      instance = this
      manager(this).cancel(INVITATION_ID)
      Journal.add(Ev.SERVICE_START)
      true
    } catch (e: Exception) {
      Log.e(TAG, "Could not enter the foreground", e)
      Engine.serviceLost(e.javaClass.simpleName)
      stopSelf()
      false
    }
  }

  private fun finish() {
    if (instance === this) instance = null
    Journal.add(Ev.SERVICE_STOP)
    stopForeground(STOP_FOREGROUND_REMOVE)
    stopSelf()
  }

  override fun onDestroy() {
    if (instance === this) {
      instance = null
      Engine.serviceLost("destroyed")
    }
    super.onDestroy()
  }

  /** The microphone type is only legal once the user has granted the microphone. */
  private fun serviceTypes(): Int {
    val micGranted =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    return ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or Simulation.serviceType(this) or
        (if (micGranted) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
  }

  private fun buildNotification(): Notification {
    val state = Engine.state.value
    val (title, text) = when (state.stage) {
      Stage.OFF, Stage.WAITING -> R.string.stage_waiting to R.string.notification_waiting
      Stage.READY -> R.string.stage_ready to readyHint(state.triggers)
      Stage.STARTING -> R.string.stage_starting to R.string.notification_starting
      Stage.TALKING -> R.string.stage_talking to
          (if (state.geminiLive) R.string.notification_talking_live else R.string.notification_talking)
      Stage.STOPPING -> R.string.stage_stopping to R.string.notification_stopping
      Stage.ERROR -> R.string.stage_error to (state.problem ?: Problem.OTHER).text()
    }
    return builder(this, getString(title), getString(text))
        .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        .setContentIntent(open(this))
        .apply {
          when (state.stage) {
            Stage.READY -> button(this@KeepAliveService, R.string.action_talk, ACTION_TALK)
            Stage.ERROR -> button(this@KeepAliveService, R.string.action_retry, ACTION_TALK)
            Stage.STARTING, Stage.TALKING -> button(this@KeepAliveService, R.string.action_stop, ACTION_STOP)
            else -> Unit
          }
          if (state.standby && !state.running) button(this@KeepAliveService, R.string.action_disable, ACTION_DISABLE)
        }
        .build()
  }
}

/** After a restart or an update Android forbids reopening the microphone, so this only invites. */
class BootReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val why = when (intent.action) {
      Intent.ACTION_BOOT_COMPLETED -> KeepAliveService.Invitation.REBOOT
      Intent.ACTION_MY_PACKAGE_REPLACED -> KeepAliveService.Invitation.UPDATED
      else -> return
    }
    Journal.add(Ev.BOOT, why.name)
    if (Engine.wanted() && !KeepAliveService.active) KeepAliveService.invite(context, why)
  }
}
