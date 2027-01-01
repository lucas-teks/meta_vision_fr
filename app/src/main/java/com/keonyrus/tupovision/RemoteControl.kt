package com.keonyrus.tupovision

import java.text.Normalizer

/** Only complete local commands can operate the start button. Never infer a change of camera mode. */
object RemoteControl {
  /** START is French, where one phrase starts whatever mode is selected. */
  enum class Command { VIDEO, VOICE, START, STOP, NONE }

  private val punctuation = Regex("""[\s,.!?…:;]+""")
  private val stop = Regex("""(?:(?:stop|end) (?:the )?conversation|stop (?:the )?video)""")

  // Matched without accents: speech recognition is inconsistent about them, and "arrête",
  // "arrêter" and "arrêté" sound the same.
  private const val OBJECT = "(?:la |cette |notre |une )?(?:conversation|discussion|video)"
  private const val POLITE = "(?: (?:s'il (?:te|vous) plait|maintenant|merci))?"
  private val frenchStart = Regex(
      "(?:demarr(?:e|er|ez|ee)|commenc(?:e|er|ez|ee)|lanc(?:e|er|ez|ee)|ouvr(?:e|ir|ez)) $OBJECT$POLITE")
  private val frenchStop = Regex(
      "(?:arret(?:e|er|ez|ee|es)|stop(?:pe|per|pez)?|termin(?:e|er|ez|ee)|coup(?:e|er|ez)|fin(?:i|is|ir)?(?: de)?) $OBJECT$POLITE")

  /** Lower case, no accents, straight apostrophes, no hyphen or punctuation. */
  fun fold(text: String): String =
      Normalizer.normalize(text.lowercase().replace('’', '\''), Normalizer.Form.NFD)
          .replace(Regex("""\p{M}+"""), "")
          .replace(Regex("""[\s,.!?…:;«»"-]+"""), " ").trim()

  fun command(text: String): Command {
    val clean = text.lowercase().replace(punctuation, " ").trim()
        .removePrefix("vision ").removePrefix("please ").removeSuffix(" please")
    val french = fold(text).removePrefix("assistant ").removePrefix("s'il te plait ").removePrefix("s'il vous plait ")
    return when {
      frenchStart.matches(french) -> Command.START
      frenchStop.matches(french) -> Command.STOP
      clean == "start with video" -> Command.VIDEO
      clean == "start conversation" || clean == "start the conversation" -> Command.VOICE
      stop.matches(clean) -> Command.STOP
      else -> Command.NONE
    }
  }

  fun starts(text: String, video: Boolean): Boolean =
      command(text).let { it == Command.START || it == if (video) Command.VIDEO else Command.VOICE }

  fun glassesName(name: String): Boolean =
      Regex("""\b(?:ray[ -]?ban|meta|oakley|wayfarer|skyler|headliner|r[wb] meta)\b""",
          RegexOption.IGNORE_CASE).containsMatchIn(name)

  /** The simulation has no glasses, so an ordinary headset takes their place for audio. */
  fun isGlasses(name: String): Boolean = Simulation.ENABLED || glassesName(name)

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
