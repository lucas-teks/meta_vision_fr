package com.keonyrus.tupovision

/** Silence is measured from the last change, not from the last repeated hypothesis. */
class SpeechTurn {
  var text = ""
    private set
  private var changed = 0L

  fun update(raw: String, now: Long): Boolean {
    val next = raw.trim()
    if (next == text) return false
    text = next
    changed = now
    return true
  }

  fun due(now: Long) = text.isNotEmpty() && now - changed >= 2100L

  fun result(final: String): String {
    val value = final.trim()
    if (value.isBlank() || value.contains("[unk]") || value.none { it.isLetterOrDigit() }) return ""
    return value
  }
}

/** Limit recovery to one pass through each recognizer, even if the mic fails repeatedly. */
class SpeechRecovery {
  enum class Next { LOCAL_ENGLISH, ANDROID_DEVICE, RECONNECT, END }
  private var localAttempted = false
  private var deviceAttempted = false
  private var reconnected = false

  fun begin(local: Boolean) {
    localAttempted = local
    deviceAttempted = false
    reconnected = false
  }

  fun disconnected(english: Boolean, hasDeviceService: Boolean): Next {
    if (english && !localAttempted) {
      localAttempted = true
      return Next.LOCAL_ENGLISH
    }
    if (hasDeviceService && !deviceAttempted) {
      deviceAttempted = true
      return Next.ANDROID_DEVICE
    }
    if (!reconnected) {
      reconnected = true
      return Next.RECONNECT
    }
    return Next.END
  }

  companion object {
    fun subscriptionLimit(gemini: Boolean, message: String?): Boolean =
        !gemini && message?.contains("Subscription Sharing usage limit", ignoreCase = true) == true
  }
}
