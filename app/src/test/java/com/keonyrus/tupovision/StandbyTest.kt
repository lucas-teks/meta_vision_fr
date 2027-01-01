package com.keonyrus.tupovision

import com.keonyrus.tupovision.StandbyEvent.*
import org.junit.Assert.*
import org.junit.Test

class StandbyTest {
  private class Run(var state: Standby = Standby()) {
    val effects = ArrayList<Effect>()
    fun on(vararg events: StandbyEvent): Run {
      for (event in events) state.on(event).let { state = it.state; effects += it.effects }
      return this
    }
    fun clear(): Run { effects.clear(); return this }
  }

  private fun talking() = Run().on(LinkUp, Armed, Settled(Readiness.OPERATIONAL), StartAsked, TalkReady)

  @Test fun armingWithoutGlassesWaitsThenOpensTriggers() {
    val run = Run().on(Armed)
    assertEquals(Stage.WAITING, run.state.stage)
    assertTrue(run.effects.isEmpty())
    run.on(LinkUp)
    assertEquals(Stage.READY, run.state.stage)
    assertEquals(listOf(Effect.OPEN_TRIGGERS), run.effects)
  }

  @Test fun startIsSignedOnlyWhenTheAssistantReallyListens() {
    val run = Run().on(LinkUp, Armed, StartAsked)
    assertEquals(Stage.STARTING, run.state.stage)
    assertFalse(Effect.SIGN_STARTED in run.effects)
    run.on(TalkReady, TalkReady)
    assertEquals(Stage.TALKING, run.state.stage)
    assertEquals(1, run.effects.count { it == Effect.SIGN_STARTED })
  }

  @Test fun stopIsSignedOnlyAfterEverythingIsReleased() {
    val run = talking().clear().on(StopAsked)
    assertEquals(Stage.STOPPING, run.state.stage)
    assertEquals(listOf(Effect.END_TALK), run.effects)
    run.on(TalkClosed)
    assertEquals(listOf(Effect.END_TALK, Effect.SIGN_STOPPED, Effect.OPEN_TRIGGERS), run.effects)
    assertEquals(Stage.READY, run.state.stage)
  }

  @Test fun caseDuringConversationKeepsTheWishAndNeverRestartsTalking() {
    val run = talking().clear().on(LinkDown)
    assertEquals(listOf(Effect.CLOSE_TRIGGERS, Effect.END_TALK), run.effects)
    run.on(TalkClosed)
    assertTrue(run.state.armed)
    assertEquals(Stage.WAITING, run.state.stage)
    run.clear().on(LinkUp, Settled(Readiness.OPERATIONAL))
    assertEquals(listOf(Effect.OPEN_TRIGGERS, Effect.SIGN_READY), run.effects)
    assertEquals(Talk.NONE, run.state.talk)
  }

  @Test fun glassesPutAwayAreWaitedForNotReportedAsAProblem() {
    // The video breaks first, and the disconnection follows, before or after the cleanup.
    for (order in listOf(listOf(LinkDown, TalkClosed), listOf(TalkClosed, LinkDown))) {
      val run = talking().on(Failed(Problem.VIDEO), *order.toTypedArray())
      assertEquals(Stage.WAITING, run.state.stage)
    }
    assertEquals(Problem.QUOTA, talking().on(Failed(Problem.QUOTA), TalkClosed, LinkDown).state.problem)
  }

  @Test fun glassesBackBeforeCleanupEndsStillReopensTriggersOnce() {
    val run = talking().clear().on(LinkDown, LinkUp, TalkClosed)
    assertEquals(1, run.effects.count { it == Effect.OPEN_TRIGGERS })
    assertEquals(Stage.READY, run.state.stage)
  }

  @Test fun repeatedCutsAnnounceOncePerReturn() {
    val run = Run().on(LinkUp, Armed, Settled(Readiness.OPERATIONAL), Settled(Readiness.OPERATIONAL)).clear()
    repeat(5) { run.on(LinkDown, LinkDown, LinkUp, LinkUp, Settled(Readiness.OPERATIONAL)) }
    assertEquals(5, run.effects.count { it == Effect.SIGN_READY })
    assertEquals(5, run.effects.count { it == Effect.OPEN_TRIGGERS })
  }

  @Test fun announcementFollowsRealAvailabilityAndCanImprove() {
    val run = Run().on(LinkUp, Armed).clear().on(Settled(Readiness.NONE))
    assertEquals(listOf(Effect.SIGN_MANUAL), run.effects)
    run.clear().on(Settled(Readiness.UNCONFIRMED), Settled(Readiness.NONE), Settled(Readiness.OPERATIONAL))
    assertEquals(listOf(Effect.SIGN_CONNECTED, Effect.SIGN_READY), run.effects)
  }

  @Test fun manualStartWorksWithoutStandbyAndWithoutAnyTrigger() {
    val run = Run().on(LinkUp, StartAsked, TalkReady, StopAsked, TalkClosed)
    assertEquals(Stage.OFF, run.state.stage)
    assertFalse(Effect.OPEN_TRIGGERS in run.effects)
  }

  @Test fun failureIsSignedThenStandbyRecovers() {
    val run = Run().on(LinkUp, Armed, StartAsked).clear().on(Failed(Problem.QUOTA))
    run.on(Failed(Problem.NETWORK), TalkClosed)
    assertEquals(listOf(Effect.END_TALK, Effect.SIGN_PROBLEM, Effect.OPEN_TRIGGERS), run.effects)
    assertEquals(Stage.ERROR, run.state.stage)
    assertEquals(Problem.QUOTA, run.state.problem)
    run.on(StartAsked)
    assertEquals(Stage.STARTING, run.state.stage)
    assertNull(run.state.problem)
  }

  @Test fun disarmStopsEverythingAndOnlyTheUserDoesIt() {
    val run = talking().clear().on(Disarmed)
    assertEquals(listOf(Effect.CLOSE_TRIGGERS, Effect.END_TALK), run.effects)
    run.clear().on(TalkClosed)
    assertEquals(listOf(Effect.SIGN_STOPPED), run.effects)
    assertEquals(Stage.OFF, run.state.stage)
  }

  /** No order of events may start twice, leave a conversation unfinished or lose the wish. */
  @Test fun randomSequencesKeepInvariants() {
    val all = listOf(Armed, LinkUp, LinkDown, StartAsked, TalkReady, StopAsked, TalkClosed, Dismissed,
        Failed(Problem.NETWORK), Settled(Readiness.OPERATIONAL), Settled(Readiness.NONE))
    val random = java.util.Random(7)
    repeat(2000) {
      var state = Standby().on(Armed).state
      var open = 0
      repeat(40) {
        val step = state.on(all[random.nextInt(all.size)])
        for (effect in step.effects) {
          if (effect == Effect.BEGIN_TALK) open++
          if (effect == Effect.END_TALK) open--
          assertTrue(open in 0..1)
        }
        state = step.state
        assertTrue(state.armed)
        assertEquals(state.talking, open == 1)
      }
    }
  }
}
