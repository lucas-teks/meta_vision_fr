package com.keonyrus.tupovision

import com.keonyrus.tupovision.LiveEnd.Next
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GeminiLiveTest {
  private fun decide(reason: String, ready: Boolean = true, retries: Int = 0, basic: Boolean = false) =
      LiveEnd.decide(reason, ready, retries, basic)

  @Test fun inactivityIsAnOrdinaryEnd() {
    assertEquals(Next.FINISH, decide("code 1008: The session was closed due to inactivity").next)
  }

  @Test fun quotaTriesAnotherModelAndIsNamedAsSuch() {
    for (reason in listOf("code 1011: You exceeded your current quota", "HTTP 429 Too Many Requests",
        "code 1011: RESOURCE_EXHAUSTED")) {
      assertEquals(reason, LiveEnd.Decision(Next.OTHER_MODEL, Problem.QUOTA), decide(reason))
    }
  }

  @Test fun refusedKeyIsNeverRetried() {
    for (reason in listOf("code 1007: API key not valid. Please pass a valid API key.", "HTTP 403 Forbidden",
        "HTTP 401 Unauthorized")) {
      for (ready in listOf(true, false)) {
        assertEquals(reason, LiveEnd.Decision(Next.FAIL, Problem.KEY), decide(reason, ready))
      }
    }
  }

  @Test fun retiredModelIsReplaced() {
    assertEquals(Next.OTHER_MODEL,
        decide("code 1008: models/old is not found for API version v1beta", ready = false).next)
  }

  @Test fun refusedOptionsAreDroppedOnce() {
    val reason = "code 1007: Request contains an invalid argument."
    assertEquals(Next.RETRY_BASIC, decide(reason, ready = false).next)
    assertEquals(Next.OTHER_MODEL, decide(reason, ready = false, basic = true).next)
  }

  @Test fun networkLossIsRetriedThenReported() {
    for (retry in 0 until LiveEnd.MAX_RETRIES) assertEquals(Next.RETRY, decide("Connection reset", retries = retry).next)
    assertEquals(LiveEnd.Decision(Next.FAIL, Problem.NETWORK),
        decide("Connection reset", retries = LiveEnd.MAX_RETRIES))
    assertEquals(LiveEnd.Decision(Next.FAIL, Problem.NETWORK),
        decide(GEMINI_DNS_HELP, ready = false, retries = LiveEnd.MAX_RETRIES))
    assertEquals(Problem.SERVICE, decide("HTTP 503 Service Unavailable", retries = LiveEnd.MAX_RETRIES).problem)
  }

  @Test fun setupAsksForFrenchAndCanBeReduced() {
    val full = JSONObject(GeminiLive.setupMessage("m", "consigne", "fr-FR", "h", true)).getJSONObject("setup")
    assertEquals("fr-FR", full.getJSONObject("generationConfig").getJSONObject("speechConfig").getString("languageCode"))
    assertEquals("h", full.getJSONObject("sessionResumption").getString("handle"))
    assertTrue(full.has("inputAudioTranscription"))
    val basic = JSONObject(GeminiLive.setupMessage("m", "consigne", "fr-FR", null, false)).getJSONObject("setup")
    assertEquals(setOf("model", "generationConfig", "systemInstruction"), basic.keys().asSequence().toSet())
    assertFalse(basic.getJSONObject("generationConfig").has("speechConfig"))
  }

  @Test fun speakingFirstIsAskedForOnlyWhenChosen() {
    fun setup(full: Boolean, watching: Boolean) =
        JSONObject(GeminiLive.setupMessage("m", "consigne", "fr-FR", null, full, watching)).getJSONObject("setup")
    assertFalse(setup(full = true, watching = false).has("proactivity"))
    assertFalse(setup(full = false, watching = true).has("proactivity"))
    val asked = setup(full = true, watching = true).getJSONObject("proactivity")
    assertTrue(asked.getBoolean("proactiveVideo"))
    assertTrue(asked.getBoolean("proactiveAudio"))
    assertTrue(GeminiLive.canWatch(GeminiLive.MODEL))
    assertFalse(GeminiLive.canWatch(GeminiLive.PREVIOUS_MODEL))
  }

  @Test fun theAssistantNeverPromisesToSpeakFirstWhenItCannot() {
    assertTrue("Tu ne peux pas parler en premier" in Prompts.live("fr-FR"))
    assertFalse("Tu ne peux pas parler en premier" in Prompts.live("fr-FR", watching = true))
    assertTrue("ne doit pas compter sur toi" in Prompts.live("fr-FR", watching = true))
  }

  @Test fun instructionsKeepTheSafetyLimits() {
    for (text in listOf(Prompts.live("fr-FR"), Prompts.live("fr-FR", watching = true), Prompts.turn("fr-FR", true), Prompts.turn("fr-FR", false))) {
      for (word in listOf("français", "N'invente jamais", "traverser une route", "médicament", "avis médical")) {
        assertTrue(word, word in text)
      }
    }
    assertTrue("medicine" in Prompts.live("en-GB"))
    assertNotEquals(Prompts.turn("fr-FR", true), Prompts.turn("fr-FR", false))
  }

  @Test fun announcementsAreNotRepeatedWhenTheConnectionFlickers() {
    val repeats = Repeats(30_000)
    assertTrue(repeats.allow("prêtes", 0))
    for (second in 5..100 step 5) assertFalse(repeats.allow("prêtes", second * 1000L))
    assertTrue(repeats.allow("batterie", 100_000))
    assertTrue(repeats.allow("prêtes", 131_000))
  }

  @Test fun theHintNamesAGestureThatWorks() {
    fun of(vararg pairs: Pair<Trigger, Availability>) = readyHint(pairs.associate { it.first to TriggerStatus(it.second) })
    assertEquals(R.string.hint_button, of())
    assertEquals(R.string.hint_button, of(Trigger.TAP to Availability.UNAVAILABLE, Trigger.MEDIA to Availability.UNCONFIRMED))
    assertEquals(R.string.hint_tap, of(Trigger.TAP to Availability.OPERATIONAL))
    assertEquals(R.string.hint_hold, of(Trigger.MUSIC to Availability.OPERATIONAL))
    assertEquals(R.string.hint_voice, of(Trigger.VOICE to Availability.OPERATIONAL, Trigger.TAP to Availability.WAITING))
  }

  @Test fun expiredSessionStartsAfreshBeforeBlamingTheModel() {
    val reason = "code 1008: session not found"
    assertEquals(Next.RETRY, LiveEnd.decide(reason, false, 0, false, resumed = true).next)
    assertEquals(Next.OTHER_MODEL, LiveEnd.decide(reason, false, 1, false, resumed = false).next)
    assertEquals(Next.FAIL, LiveEnd.decide("HTTP 403 Forbidden", false, 0, false, resumed = true).next)
  }
}
