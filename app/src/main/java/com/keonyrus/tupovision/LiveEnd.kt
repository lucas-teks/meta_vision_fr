package com.keonyrus.tupovision

/** What to do when a Gemini Live connection closes, decided from the reason alone. */
object LiveEnd {
  enum class Next {
    /** An ordinary end: Google closes a connection that stayed silent. */
    FINISH,
    /** Connect again with the same settings. */
    RETRY,
    /** Connect again without the optional settings the model may have refused. */
    RETRY_BASIC,
    /** This model cannot answer now; another one may. */
    OTHER_MODEL,
    FAIL,
  }

  data class Decision(val next: Next, val problem: Problem)

  const val MAX_RETRIES = 3
  private fun has(reason: String, vararg words: String) = words.any { reason.contains(it, ignoreCase = true) }

  /** [resumed] is true when the connection tried to continue an earlier session, which can expire. */
  fun decide(reason: String, wasReady: Boolean, retries: Int, basic: Boolean,
      resumed: Boolean = false): Decision = when {
    has(reason, "429", "quota", "RESOURCE_EXHAUSTED", "rate limit") -> Decision(Next.OTHER_MODEL, Problem.QUOTA)
    has(reason, "HTTP 401", "HTTP 403", "API key", "API_KEY", "PERMISSION_DENIED", "unregistered callers") ->
      Decision(Next.FAIL, Problem.KEY)
    has(reason, "microphone") -> Decision(Next.FAIL, Problem.MICROPHONE)
    resumed && !wasReady && retries < MAX_RETRIES -> Decision(Next.RETRY, Problem.SERVICE)
    has(reason, "HTTP 404", "not found", "not supported", "is not available") && !wasReady ->
      Decision(Next.OTHER_MODEL, Problem.MODEL)
    has(reason, "code 1008") -> if (wasReady) Decision(Next.FINISH, Problem.SERVICE)
        else Decision(Next.OTHER_MODEL, Problem.MODEL)
    has(reason, "code 1007", "HTTP 400", "invalid argument") && !wasReady ->
      if (basic) Decision(Next.OTHER_MODEL, Problem.MODEL) else Decision(Next.RETRY_BASIC, Problem.SERVICE)
    else -> {
      val service = has(reason, "HTTP 5", "code 1011", "code 1012", "code 1013", "code 1007")
      Decision(if (retries < MAX_RETRIES) Next.RETRY else Next.FAIL,
          if (service) Problem.SERVICE else Problem.NETWORK)
    }
  }
}
