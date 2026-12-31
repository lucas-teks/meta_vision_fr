package com.keonyrus.tupovision

/** Only complete local commands can operate the start button. Never infer a change of camera mode. */
object RemoteControl {
  enum class Command { VIDEO, VOICE, STOP, NONE }

  private val punctuation = Regex("""[\s,.!?…:;]+""")
  private val stop = Regex("""(?:(?:stop|end) (?:the )?conversation|stop (?:the )?video)""")

  fun command(text: String): Command {
    val clean = text.lowercase().replace(punctuation, " ").trim()
        .removePrefix("vision ").removePrefix("please ").removeSuffix(" please")
    return when {
      clean == "start with video" -> Command.VIDEO
      clean == "start conversation" || clean == "start the conversation" -> Command.VOICE
      stop.matches(clean) -> Command.STOP
      else -> Command.NONE
    }
  }

  fun starts(text: String, video: Boolean): Boolean =
      command(text) == if (video) Command.VIDEO else Command.VOICE

  fun mayStart(armed: Boolean, running: Boolean, connected: Boolean, allowed: Boolean) =
      armed && !running && connected && allowed

  fun glassesName(name: String): Boolean =
      Regex("""\b(?:ray[ -]?ban|meta|oakley|wayfarer|skyler|headliner|r[wb] meta)\b""",
          RegexOption.IGNORE_CASE).containsMatchIn(name)

  /** An SDK select or a Spotify launch can be reported more than once. */
  class Gate {
    private var lastChange: Long? = null
    fun changed(now: Long) { lastChange = now }
    fun ready(now: Long) = lastChange?.let { now - it >= 1400L } ?: true
  }

  /** Buffering, route changes and seeking during a track are not new play requests. */
  class PlaybackEdge {
    private var playing = false
    fun update(isPlaying: Boolean, isStopped: Boolean, baseline: Boolean = false): Boolean {
      if (isStopped) playing = false
      if (!isPlaying) return false
      val edge = !playing && !baseline
      playing = true
      return edge
    }
  }
}
