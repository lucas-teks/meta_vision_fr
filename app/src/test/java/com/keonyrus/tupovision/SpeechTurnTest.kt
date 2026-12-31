package com.keonyrus.tupovision

import org.junit.Assert.*
import org.junit.Test

class SpeechTurnTest {
  @Test fun repeatingPartialCannotExtendTheTurnForever() {
    val turn = SpeechTurn()
    assertTrue(turn.update("what is this", 1200))
    assertFalse(turn.update(" what is this ", 2800))
    assertFalse(turn.due(3299))
    assertTrue(turn.due(3300))
  }

  @Test fun continuingSpeechResetsTheDeadline() {
    val turn = SpeechTurn()
    turn.update("what", 0)
    turn.update("what is in front of me", 1700)
    assertFalse(turn.due(2100))
    assertTrue(turn.due(3800))
  }

  @Test fun silenceAndUnknownSpeechNeverSubmitAPartial() {
    val turn = SpeechTurn()
    assertFalse(turn.due(20000))
    turn.update("photo", 0)
    listOf("", "  ", " [unk] ", "[unk] photo", "...").forEach {
      assertEquals("", turn.result(it))
    }
    turn.update("", 2200)
    assertFalse(turn.due(5000))
  }

  @Test fun finalWordsOverrideAPartialAndUseCurrentVideo() {
    val turn = SpeechTurn()
    turn.update("stop", 10)
    val text = turn.result("  what is the capital of india ")
    val request = Commands.spoken(text, "", null)
    assertEquals(Commands.Action.QUESTION, request.action)
    assertEquals("what is the capital of india", request.prompt)
    assertEquals(Commands.ImageSource.FRAME, request.source(true))
  }

  @Test fun stopStillWorksAndAWakeWordStillProtectsQuestions() {
    val turn = SpeechTurn()
    assertEquals(Commands.Action.STOP, Commands.spoken(turn.result("stop the conversation"),"hello",null).action)
    assertEquals(Commands.Action.IGNORE, Commands.spoken(turn.result("read this"),"hello",null).action)
    assertEquals(Commands.Action.QUESTION, Commands.spoken(turn.result("hello who are you"),"hello",null).action)
  }

  @Test fun disconnectedSpeechCannotLoopForever() {
    val r = SpeechRecovery()
    r.begin(false)
    assertEquals(SpeechRecovery.Next.LOCAL_ENGLISH, r.disconnected(true, true))
    assertEquals(SpeechRecovery.Next.ANDROID_DEVICE, r.disconnected(true, true))
    assertEquals(SpeechRecovery.Next.RECONNECT, r.disconnected(true, true))
    repeat(5) { assertEquals(SpeechRecovery.Next.END, r.disconnected(true, true)) }
  }

  @Test fun dontRetryABrokenLocalModelOrSwitchLanguages() {
    val r = SpeechRecovery()
    r.begin(true)
    assertEquals(SpeechRecovery.Next.RECONNECT, r.disconnected(true, false))
    assertEquals(SpeechRecovery.Next.END, r.disconnected(true, false))
    r.begin(false)
    assertEquals(SpeechRecovery.Next.ANDROID_DEVICE, r.disconnected(false, true))
  }

  @Test fun distinguishSharingLimitFromOtherFailures() {
    val message = "The ChatGPT user has reached their Subscription Sharing usage limit."
    assertTrue(SpeechRecovery.subscriptionLimit(false, message))
    assertFalse(SpeechRecovery.subscriptionLimit(true, message))
    assertFalse(SpeechRecovery.subscriptionLimit(false, "Speech recognition error 11"))
    assertFalse(SpeechRecovery.subscriptionLimit(false, null))
  }
}
