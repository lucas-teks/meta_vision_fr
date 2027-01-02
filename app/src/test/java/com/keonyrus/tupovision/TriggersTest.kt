package com.keonyrus.tupovision

import com.keonyrus.tupovision.Arbiter.Decision
import org.junit.Assert.*
import org.junit.Test

class TriggersTest {
  @Test fun oneDoubleTapSeenByTwoChannelsCountsOnce() {
    val arbiter = Arbiter()
    assertEquals(Decision.START, arbiter.decide(Trigger.TAP, Talk.NONE, 10_000))
    assertEquals(Decision.IGNORE, arbiter.decide(Trigger.MEDIA, Talk.STARTING, 10_080))
    assertEquals(Decision.IGNORE, arbiter.decide(Trigger.MEDIA, Talk.NONE, 10_500))
  }

  @Test fun gesturesAreIgnoredWhileStartingOrStopping() {
    val arbiter = Arbiter()
    for (talk in listOf(Talk.STARTING, Talk.STOPPING)) for (trigger in Trigger.entries.filter { it.handsFree })
      assertEquals(Decision.IGNORE, arbiter.decide(trigger, talk, 100_000))
  }

  @Test fun manualControlsCanInterruptASlowStart() {
    for (trigger in listOf(Trigger.BUTTON, Trigger.NOTIFICATION)) {
      val arbiter = Arbiter()
      assertEquals(Decision.START, arbiter.decide(trigger, Talk.NONE, 1_000))
      assertEquals(Decision.IGNORE, arbiter.decide(trigger, Talk.STARTING, 1_200))
      assertEquals(Decision.STOP, arbiter.decide(trigger, Talk.STARTING, 3_000))
    }
  }

  @Test fun aGestureRightAfterAnAutomaticStopDoesNotRestart() {
    val arbiter = Arbiter()
    arbiter.changed(5_000)
    assertEquals(Decision.IGNORE, arbiter.decide(Trigger.TAP, Talk.NONE, 5_900))
    assertEquals(Decision.START, arbiter.decide(Trigger.TAP, Talk.NONE, 6_500))
  }

  @Test fun spokenStopNeverStartsAndSpokenStartNeverStops() {
    val arbiter = Arbiter()
    assertEquals(Decision.IGNORE, arbiter.decide(Trigger.VOICE, Talk.NONE, 1_000, want = false))
    assertEquals(Decision.IGNORE, arbiter.decide(Trigger.VOICE, Talk.LIVE, 9_000, want = true))
    assertEquals(Decision.STOP, arbiter.decide(Trigger.VOICE, Talk.LIVE, 9_100, want = false))
  }

  @Test fun readinessNeedsOneWorkingHandsFreeTrigger() {
    fun of(vararg pairs: Pair<Trigger, Availability>) =
        Triggers.readiness(pairs.associate { it.first to TriggerStatus(it.second) })
    assertEquals(Readiness.NONE, of())
    assertEquals(Readiness.NONE, of(Trigger.BUTTON to Availability.OPERATIONAL,
        Trigger.NOTIFICATION to Availability.OPERATIONAL))
    for (trigger in Trigger.entries.filter { it.handsFree }) {
      assertEquals(Readiness.OPERATIONAL, of(trigger to Availability.OPERATIONAL))
      assertEquals(Readiness.UNCONFIRMED, of(trigger to Availability.UNCONFIRMED))
      assertEquals(Readiness.NONE, of(trigger to Availability.UNAVAILABLE))
      assertEquals(Readiness.NONE, of(trigger to Availability.WAITING))
    }
    // A broken double-tap does not hide a working voice command.
    assertEquals(Readiness.OPERATIONAL, of(Trigger.TAP to Availability.UNAVAILABLE,
        Trigger.MEDIA to Availability.UNCONFIRMED, Trigger.VOICE to Availability.OPERATIONAL))
  }

  @Test fun delaysGrowStayBoundedAndRestart() {
    val backoff = Backoff()
    val first = List(20) { backoff.next() }
    assertEquals(first.sorted(), first)
    assertEquals(60_000L, first.last())
    backoff.reset()
    assertEquals(1_000L, backoff.next())
  }

  @Test fun journalRemovesPrivateValues() {
    val fakeKey = "AIza" + "SyD3adBeefD3adBeefD3adBeef"
    val samples = listOf(fakeKey, "someone@example.org", "AA:BB:CC:DD:EE:FF", "Bearer abcdef123456",
        "34b3ee38baa31586fc5deb5fcef67f70", "06 12 34 56 78")
    for (secret in samples) {
      val cleaned = Journal.clean("failed for $secret now")
      assertFalse(cleaned, secret in cleaned)
      assertTrue(cleaned, "[masqué]" in cleaned)
    }
    assertEquals("HTTP 429 code 1008, 720x1280", Journal.clean("HTTP 429  code 1008, 720x1280"))
    assertTrue(Journal.clean("x".repeat(900)).length <= 160)
  }

  @Test fun bluetoothKeysWithoutATimeAreAccepted() {
    assertTrue(freshKey(0L, 5_000_000L))
    assertTrue(freshKey(4_999_000L, 5_000_000L))
    assertFalse(freshKey(4_990_000L, 5_000_000L))
    assertFalse(freshKey(5_001_000L, 5_000_000L))
  }
}
