package com.keonyrus.tupovision

import org.junit.Assert.*
import org.junit.Test

class RemoteControlTest {
  @Test fun voiceUsesOnlyTheSelectedMode() {
    assertTrue(RemoteControl.starts("Start with VIDEO.", true))
    assertTrue(RemoteControl.starts("Vision, start with video!", true))
    assertTrue(RemoteControl.starts("Start the conversation", false))
    assertFalse(RemoteControl.starts("Start with video", false))
    assertFalse(RemoteControl.starts("Start conversation", true))
  }

  @Test fun noPartialCommandsOrOrdinarySentences() {
    listOf("", "start", "start with", "video", "never start with video",
        "[unk] start with video", "start with video tomorrow", "restart with video",
        "how do I start with video?", "stop the conversation", "photo").forEach {
      assertFalse(it, RemoteControl.starts(it, true))
    }
    assertEquals(Commands.Action.QUESTION, Commands.parse("Please explain how to stop the conversation").action)
  }

  @Test fun stopWorksWithAndWithoutWakeWord() {
    listOf("stop the conversation", "Stop conversation.", "end the conversation!",
        "Vision, stop the conversation please", "Stop video", "Buddy stop the conversation").forEach {
      assertEquals(it, Commands.Action.STOP, Commands.spoken(it, "Buddy", 0.2f).action)
    }
  }

  @Test fun commandsAreNeverQuestionsInAnActiveSession() {
    assertEquals(Commands.Action.IGNORE, Commands.parse("Start with video").action)
    assertEquals(Commands.Action.IGNORE, Commands.parse("Start conversation").action)
    assertEquals(Commands.Action.STOP, Commands.parse("Stop the conversation.").action)
  }

  @Test fun remoteStartNeedsAllGuards() {
    for (bits in 0..15) {
      assertEquals(bits == 13, RemoteControl.mayStart(bits and 1 != 0, bits and 2 != 0,
          bits and 4 != 0, bits and 8 != 0))
    }
  }

  @Test fun duplicateEventsDoNotToggleTwice() {
    val gate = RemoteControl.Gate()
    assertTrue(gate.ready(0L))
    gate.changed(1L)
    assertFalse(gate.ready(120L))
    assertFalse(gate.ready(1400L))
    assertTrue(gate.ready(1401L))
    gate.changed(2000L)
    assertFalse(gate.ready(2050L))
  }

  @Test fun existingPlaybackAndBufferingNeverTrigger() {
    val edge = RemoteControl.PlaybackEdge()
    assertFalse(edge.update(true, false, baseline = true))
    assertFalse(edge.update(false, false))
    assertFalse(edge.update(true, false))
    assertFalse(edge.update(false, true))
    assertFalse(edge.update(false, false))
    assertTrue(edge.update(true, false))
    assertFalse(edge.update(true, false))
  }

  @Test fun brandNewPlayingSessionAndDelayedPlaybackAreAcceptedOnce() {
    assertTrue(RemoteControl.PlaybackEdge().update(true, false))
    val edge = RemoteControl.PlaybackEdge()
    assertFalse(edge.update(false, true))
    assertFalse(edge.update(false, false))
    assertTrue(edge.update(true, false))
    assertFalse(edge.update(true, false))
    assertFalse(edge.update(false, true))
    assertTrue(edge.update(true, false))
  }

  @Test fun dontGuessACarOrAnArbitraryHeadsetIsTheGlasses() {
    listOf("Ray-Ban Meta 1234", "RayBan", "Oakley Meta", "RW Meta", "Ray Ban").forEach {
      assertTrue(RemoteControl.glassesName(it))
    }
    listOf("Car", "My Earbuds", "Phone", "Metal speaker", "").forEach {
      assertFalse(RemoteControl.glassesName(it))
    }
  }
}
