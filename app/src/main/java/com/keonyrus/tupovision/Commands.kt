package com.keonyrus.tupovision

/** Final transcripts and typed questions share one camera-intent parser. */
object Commands {
  enum class Action { IGNORE, STOP, QUESTION, PHOTO, LOOK }
  enum class ImageSource { NONE, STILL, STREAM_PHOTO, FRAME }
  data class Request(val action: Action, val prompt: String = "") {
    fun source(streaming: Boolean): ImageSource = when (action) {
      Action.PHOTO -> if (streaming) ImageSource.STREAM_PHOTO else ImageSource.STILL
      Action.LOOK -> if (streaming) ImageSource.FRAME else ImageSource.STILL
      Action.QUESTION -> if (streaming) ImageSource.FRAME else ImageSource.NONE
      Action.STOP, Action.IGNORE -> ImageSource.NONE
    }
  }

  const val DEFAULT_PHOTO = "Describe what is visible in the attached image and read any clear text accurately."
  private val punctuation = Regex("""[\s,.!?…:;]+$""")
  private val spaces = Regex("""\s+""")
  private val capture = Regex(
      """^(?:(?:can|could|would|will) you )?(?:please[ ,]+)?""" +
      """(?:(?:take|snap|click|capture) (?:me )?(?:(?:a|one|the|another) )?)?""" +
      """(?:photo|photograph|picture|pic|snapshot)""" +
      """(?: (?:for me|of (?:this|that|what(?:'s| is) in front of me)))?""" +
      """(?:[ ,]+please)?(?:[,.!? ]+(?:and |then |and then )?((?:read|describe|tell|answer|translate|explain|identify|summarize|analyse|analyze|solve|what|which|how|can you)\b.*))?$""",
      RegexOption.IGNORE_CASE)
  private val look = Regex(
      """^(?:please )?(?:(?:what(?:'s| is) (?:right )?in front of me(?: right now)?)|""" +
      """what (?:do|can) you see(?: (?:in front of me|right now))?|what am i looking at|""" +
      """(?:look at|read|describe) (?:this|what(?:'s| is) in front of me)(?: (?:page|sign|text|label|document))?)$""",
      RegexOption.IGNORE_CASE)

  fun parse(raw: String, wakeWord: String = ""): Request {
    // Ending a session must always work, even when ordinary questions need a wake word.
    if (RemoteControl.command(raw) == RemoteControl.Command.STOP) return Request(Action.STOP)
    var heard = raw.trim().replace(spaces, " ")
    val wake = wakeWord.trim()
    if (wake.isNotEmpty()) {
      val prefix = Regex("^" + Regex.escape(wake) + """(?:[\s,.!?]+|$)""", RegexOption.IGNORE_CASE)
      val match = prefix.find(heard) ?: return Request(Action.IGNORE)
      heard = heard.substring(match.range.last + 1).trim()
    }
    val clean = heard.replace('’', '\'').replace(punctuation, "")
    if (clean.isBlank() || clean.none { it.isLetterOrDigit() }) return Request(Action.IGNORE)
    when (RemoteControl.command(clean)) {
      RemoteControl.Command.STOP -> return Request(Action.STOP)
      RemoteControl.Command.VIDEO, RemoteControl.Command.VOICE -> return Request(Action.IGNORE)
      RemoteControl.Command.NONE -> Unit
    }
    val photo = capture.matchEntire(clean)
    if (photo != null) return Request(Action.PHOTO, photo.groupValues[1].trim().ifEmpty { DEFAULT_PHOTO })
    if (look.matches(clean)) return Request(Action.LOOK, heard)
    return Request(Action.QUESTION, heard)
  }

  // Android may omit confidence entirely. Low scores discard ordinary noise without a review prompt.
  fun spoken(text: String, wakeWord: String, confidence: Float?): Request {
    val request = parse(text, wakeWord)
    if (request.action != Action.QUESTION || confidence == null) return request
    if (confidence < 0.35f) return Request(Action.IGNORE)
    return request
  }
}
