package com.keonyrus.tupovision

import android.annotation.SuppressLint
import android.content.Context
import android.os.PowerManager

/**
 * Keeps the processor running only while something happens. Standby itself lets the phone sleep:
 * Bluetooth wakes it up when the glasses report something.
 */
@SuppressLint("WakelockTimeout")
object Awake {
  private const val TALK_LIMIT_MS = 3L * 60L * 60L * 1000L
  private var talk: PowerManager.WakeLock? = null
  private var brief: PowerManager.WakeLock? = null
  private var standby: PowerManager.WakeLock? = null

  fun attach(context: Context) {
    val power = context.getSystemService(PowerManager::class.java)
    fun lock(name: String) = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AssistantVisuel::$name")
        .apply { setReferenceCounted(false) }
    talk = lock("conversation")
    brief = lock("transition")
    standby = lock("veille")
  }

  fun talk(on: Boolean) { if (on) talk?.acquire(TALK_LIMIT_MS) else release(talk) }

  /** Enough for a reconnection or an announcement to finish with the screen off. */
  fun brief(ms: Long) { brief?.acquire(ms) }

  /** Optional fallback for phones that sleep through events. Uses noticeably more battery. */
  fun standby(on: Boolean) {
    val lock = standby ?: return
    if (on && !lock.isHeld) lock.acquire() else if (!on) release(lock)
  }

  private fun release(lock: PowerManager.WakeLock?) { if (lock?.isHeld == true) lock.release() }
}
