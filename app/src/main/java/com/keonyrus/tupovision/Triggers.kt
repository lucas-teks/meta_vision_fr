package com.keonyrus.tupovision

/** Independent ways to start and stop. One failing must never affect another. */
enum class Trigger(val handsFree: Boolean) {
  TAP(true), MEDIA(true), MUSIC(true), CAPTURE(true), VOICE(true),
  NOTIFICATION(false), BUTTON(false),
}

enum class Availability { OFF, UNAVAILABLE, WAITING, UNCONFIRMED, OPERATIONAL }

/** Why a trigger cannot be used. The user-facing wording is in Texts.kt. */
enum class Why {
  GLASSES_AWAY, NO_SESSION, NOT_ACTIVE, DENIED, PAUSED, AUDIO_ROUTE, NOTIFICATION_ACCESS,
  MUSIC_IGNORED, KEYS_REFUSED, MIC_PAUSED, MIC_ERROR, LANGUAGE,
}

/** [lastEvent] is wall-clock time of the last real event, or null if none was ever received. */
data class TriggerStatus(
    val availability: Availability = Availability.OFF,
    val why: Why? = null,
    val lastEvent: Long? = null,
)

object Triggers {
  /** Real availability of whatever hands-free trigger is selected, not of one SDK in particular. */
  fun readiness(all: Map<Trigger, TriggerStatus>): Readiness {
    val own = all.filterKeys { it.handsFree }.values.map { it.availability }
    return when {
      Availability.OPERATIONAL in own -> Readiness.OPERATIONAL
      Availability.UNCONFIRMED in own -> Readiness.UNCONFIRMED
      else -> Readiness.NONE
    }
  }

  /** Android cannot tell whether a gesture will reach us through these, so one must have been seen. */
  fun needsProof(trigger: Trigger): Boolean =
      trigger == Trigger.MEDIA || trigger == Trigger.MUSIC || trigger == Trigger.CAPTURE
}

/**
 * The only place where a gesture becomes a start or a stop. The glasses can report one double-tap
 * through two channels, so hands-free triggers share one window.
 */
class Arbiter(private val windowMs: Long = 1400L, private val manualMs: Long = 600L) {
  enum class Decision { START, STOP, IGNORE }

  private var last: Long? = null

  /** Also called when a conversation starts or ends by itself. */
  fun changed(now: Long) { last = now }

  /** [want] is set by commands that only start (true) or only stop (false). */
  fun decide(trigger: Trigger, talk: Talk, now: Long, want: Boolean? = null): Decision {
    val age = last?.let { now - it } ?: Long.MAX_VALUE
    val decision = when {
      talk == Talk.STOPPING -> Decision.IGNORE
      // The manual controls can always interrupt a start that takes too long.
      !trigger.handsFree -> if (age < manualMs) Decision.IGNORE
          else if (talk == Talk.NONE) Decision.START else Decision.STOP
      talk == Talk.STARTING || age < windowMs -> Decision.IGNORE
      talk == Talk.LIVE -> Decision.STOP
      else -> Decision.START
    }
    if ((decision == Decision.START && want == false) || (decision == Decision.STOP && want == true))
      return Decision.IGNORE
    if (decision != Decision.IGNORE) last = now
    return decision
  }
}

/** Bounded growing delays, restarted after a success. */
class Backoff(private val steps: List<Long> = listOf(1_000, 2_000, 4_000, 8_000, 15_000, 30_000, 60_000)) {
  var failures = 0
    private set

  fun next(): Long = steps[minOf(failures++, steps.size - 1)]
  fun reset() { failures = 0 }
}
