package com.keonyrus.tupovision

/** What the user sees and hears about. Derived from [Standby], never stored. */
enum class Stage { OFF, WAITING, READY, STARTING, TALKING, STOPPING, ERROR }

enum class Talk { NONE, STARTING, LIVE, STOPPING }

/** Ordered from worst to best, so a later improvement can be announced. */
enum class Readiness { NONE, UNCONFIRMED, OPERATIONAL }

/** Causes worded for the user. Technical detail belongs in the journal. */
enum class Problem {
  NETWORK, QUOTA, KEY, MODEL, SERVICE,
  GLASSES, GLASSES_STUCK, VIDEO, CAMERA_ACCESS, MICROPHONE,
  PERMISSIONS, NOTIFICATIONS, NO_KEY, SIGN_IN, BACKGROUND, OTHER,
}

sealed interface StandbyEvent {
  data object Armed : StandbyEvent
  data object Disarmed : StandbyEvent
  data object LinkUp : StandbyEvent
  data object LinkDown : StandbyEvent
  data object StartAsked : StandbyEvent
  data object TalkReady : StandbyEvent
  data object StopAsked : StandbyEvent
  data object TalkClosed : StandbyEvent
  data object Dismissed : StandbyEvent
  data class Failed(val problem: Problem) : StandbyEvent
  data class Settled(val readiness: Readiness) : StandbyEvent
}

enum class Effect {
  OPEN_TRIGGERS, CLOSE_TRIGGERS, BEGIN_TALK, END_TALK,
  SIGN_STARTED, SIGN_STOPPED, SIGN_PROBLEM, SIGN_READY, SIGN_CONNECTED, SIGN_MANUAL,
}

/**
 * The hands-free state machine, with no Android inside. An event gives a new state and the effects
 * [Engine] must run, like a reducer. [armed] is the user's wish: only the user clears it, so losing
 * the glasses, the network or a conversation never turns standby off.
 */
data class Standby(
    val armed: Boolean = false,
    val link: Boolean = false,
    val talk: Talk = Talk.NONE,
    val problem: Problem? = null,
    val announced: Readiness? = null,
) {
  data class Step(val state: Standby, val effects: List<Effect> = emptyList())

  val talking: Boolean get() = talk == Talk.STARTING || talk == Talk.LIVE

  val stage: Stage
    get() = when {
      talk == Talk.STARTING -> Stage.STARTING
      talk == Talk.LIVE -> Stage.TALKING
      talk == Talk.STOPPING -> Stage.STOPPING
      problem != null -> Stage.ERROR
      !armed -> Stage.OFF
      !link -> Stage.WAITING
      else -> Stage.READY
    }

  fun on(event: StandbyEvent): Step = when (event) {
    StandbyEvent.Armed ->
      if (armed) Step(this)
      else Step(copy(armed = true, problem = null, announced = null),
          if (link && talk == Talk.NONE) listOf(Effect.OPEN_TRIGGERS) else emptyList())
    StandbyEvent.Disarmed ->
      end(copy(armed = false, problem = null, announced = null), Effect.CLOSE_TRIGGERS)
    StandbyEvent.LinkUp ->
      if (link) Step(this)
      else Step(copy(link = true, problem = null),
          if (armed && talk == Talk.NONE) listOf(Effect.OPEN_TRIGGERS) else emptyList())
    StandbyEvent.LinkDown ->
      // Glasses put away explain their own silence: that is waiting, not a problem.
      if (!link) Step(this) else end(copy(link = false, announced = null,
          problem = problem.takeUnless { it in AWAY }), Effect.CLOSE_TRIGGERS)
    StandbyEvent.StartAsked ->
      if (!link || talk != Talk.NONE) Step(this)
      else Step(copy(talk = Talk.STARTING, problem = null),
          listOf(Effect.CLOSE_TRIGGERS, Effect.BEGIN_TALK))
    // A reconnect inside one conversation reports ready again. Only the first one is announced.
    StandbyEvent.TalkReady ->
      if (talk != Talk.STARTING) Step(this)
      else Step(copy(talk = Talk.LIVE), listOf(Effect.SIGN_STARTED))
    StandbyEvent.StopAsked -> end(this)
    StandbyEvent.TalkClosed ->
      if (talk != Talk.STOPPING) Step(this)
      else Step(copy(talk = Talk.NONE), buildList {
        // Said once the microphone is released, or the glasses would not play it.
        add(if (problem != null) Effect.SIGN_PROBLEM else Effect.SIGN_STOPPED)
        if (armed && link) add(Effect.OPEN_TRIGGERS)
      })
    StandbyEvent.Dismissed -> Step(copy(problem = null))
    is StandbyEvent.Failed ->
      // Errors raised while stopping are only its consequences.
      if (talk == Talk.STOPPING) Step(this)
      else if (talking) end(copy(problem = event.problem))
      else Step(copy(problem = event.problem), listOf(Effect.SIGN_PROBLEM))
    is StandbyEvent.Settled -> {
      val better = announced == null || event.readiness > announced
      if (!armed || !link || talk != Talk.NONE || !better) Step(this)
      else Step(copy(announced = event.readiness), listOf(when (event.readiness) {
        Readiness.OPERATIONAL -> Effect.SIGN_READY
        Readiness.UNCONFIRMED -> Effect.SIGN_CONNECTED
        Readiness.NONE -> Effect.SIGN_MANUAL
      }))
    }
  }

  private companion object {
    val AWAY = setOf(Problem.VIDEO, Problem.GLASSES, Problem.GLASSES_STUCK)
  }

  private fun end(next: Standby, vararg first: Effect): Step =
      if (next.talking) Step(next.copy(talk = Talk.STOPPING), first.toList() + Effect.END_TALK)
      else Step(next, first.toList())
}
