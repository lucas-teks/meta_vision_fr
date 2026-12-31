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
