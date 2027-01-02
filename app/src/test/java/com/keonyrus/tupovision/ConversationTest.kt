package com.keonyrus.tupovision

import com.keonyrus.tupovision.Commands.Action
import com.keonyrus.tupovision.Commands.ImageSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ConversationTest {
  @Test fun photoCommandsUseCameraEvenWithoutConfidenceScores() {
    for (phrase in listOf("photo", "Take a photo.", "TAKE  A PHOTO!", "Please take a picture",
        "Click a photo", "can you take a photo?", "snap a photo please", "take a photo of this")) {
      val request = Commands.spoken(phrase, "", null)
      assertEquals(phrase, Action.PHOTO, request.action)
      assertEquals(ImageSource.STILL, request.source(false))
      assertEquals(ImageSource.STREAM_PHOTO, request.source(true))
      assertEquals(Commands.DEFAULT_PHOTO, request.prompt)
    }
  }

  @Test fun preserveActualQuestionAfterPhotoCommand() {
    val request = Commands.parse("Take a photo and read the label.")
    assertEquals(Action.PHOTO, request.action)
    assertEquals("read the label", request.prompt)
  }

  @Test fun directVisualRequestsAttachImage() {
    for (phrase in listOf("what's in front of me", "What’s in front of me?", "what is in front of me",
        "What can you see?", "read this page", "What am I looking at?")) {
      val request = Commands.spoken(phrase, "", 0.9f)
      assertEquals(phrase, Action.LOOK, request.action)
      assertEquals(ImageSource.STILL, request.source(false))
      assertEquals(ImageSource.FRAME, request.source(true))
    }
  }

  @Test fun ordinaryQuestionsDoNotStartTheCamera() {
    for (text in listOf("How do I take a photo?", "don't take a photo", "photosynthesis",
        "What is a photograph?", "What was in the last photo?", "Tell me a joke")) {
      val request = Commands.spoken(text, "", null)
      assertEquals(text, Action.QUESTION, request.action)
      assertEquals(ImageSource.NONE, request.source(false))
      assertEquals(ImageSource.FRAME, request.source(true))
    }
  }

  @Test fun wakeWordAndHandsFreeStop() {
    assertEquals(Action.IGNORE, Commands.spoken("take a photo", "Vision", null).action)
    assertEquals(Action.PHOTO, Commands.spoken("Vision, take a photo!", "vision", null).action)
    assertEquals(Action.STOP, Commands.spoken("Stop conversation.", "", null).action)
    assertEquals(Action.IGNORE, Commands.spoken("... ", "", null).action)
    assertEquals(Action.IGNORE, Commands.spoken("a a uh", "", 0.15f).action)
  }

  @Test fun chatGptGetsAnImageAndAnAnalysisPrompt() {
    val request = Commands.spoken("take a photo", "", null)
    val body = Responses.buildBody("test", "act", emptyList(), request.prompt, byteArrayOf(1,2,3), null)
    val parts = body.getJSONArray("input").getJSONObject(0).getJSONArray("content")
    assertEquals(Commands.DEFAULT_PHOTO, parts.getJSONObject(0).getString("text"))
    assertEquals("input_image", parts.getJSONObject(1).getString("type"))
    assertEquals("data:image/jpeg;base64,AQID", parts.getJSONObject(1).getString("image_url"))
  }

  @Test fun chatGptIncludesPreviousQuestionAndAnswerInOrder() {
    val body = Responses.buildBody("test", "instructions", listOf(Turn("My name is Sam", "Hello Sam")),
        "What is my name?", null, null)
    val input = body.getJSONArray("input")
    assertEquals(3, input.length())
    assertEquals("My name is Sam", input.getJSONObject(0).getJSONArray("content").getJSONObject(0).getString("text"))
    assertEquals("Hello Sam", input.getJSONObject(1).getJSONArray("content").getJSONObject(0).getString("text"))
    assertEquals("What is my name?", input.getJSONObject(2).getJSONArray("content").getJSONObject(0).getString("text"))
  }

  @Test fun geminiIncludesPreviousQuestionAndAnswerInOrder() = runBlocking {
    var sent = ""
    val http = OkHttpClient.Builder().addInterceptor {
      sent = Buffer().apply { it.request().body!!.writeTo(this) }.readUtf8()
      synthetic(it.request(), """{"candidates":[{"content":{"parts":[{"text":"Sam"}]}}]}""")
    }.build()
    assertEquals("Sam", GeminiClient(http).generate("key", "gemini-test", "instructions",
        listOf(Turn("My name is Sam", "Hello Sam")), "What is my name?", null))
    val contents = JSONObject(sent).getJSONArray("contents")
    assertEquals(3, contents.length())
    assertEquals("user", contents.getJSONObject(0).getString("role"))
    assertEquals("My name is Sam", contents.getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text"))
    assertEquals("model", contents.getJSONObject(1).getString("role"))
    assertEquals("Hello Sam", contents.getJSONObject(1).getJSONArray("parts").getJSONObject(0).getString("text"))
    assertEquals("What is my name?", contents.getJSONObject(2).getJSONArray("parts").getJSONObject(0).getString("text"))
  }

  @Test fun videoAndLiveSharingAreOffByDefault() {
    assertFalse(UiState().streaming)
    assertFalse(UiState(liveMode = true, streaming = true).geminiLive)
    assertFalse(UiState(liveMode = true, shareLive = true).geminiLive)
    assertFalse(UiState(streaming = true, shareLive = true).geminiLive)
    assertTrue(UiState(liveMode = true, streaming = true, shareLive = true).geminiLive)
  }

  // OkHttp interceptor returns synthetic responses locally. No connection to an external API.
  private class Fake(vararg val codes: Int, val after: String? = null) {
    val models = mutableListOf<String>()
    val bodies = mutableListOf<String>()
    val delays = mutableListOf<Long>()
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
      val req = chain.request()
      val i = models.size
      models += req.url.pathSegments.last().substringBefore(':')
      bodies += Buffer().apply { req.body!!.writeTo(this) }.readUtf8()
      val code = codes.getOrElse(i) { 400 }
      Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("synthetic")
          .apply { after?.let { header("Retry-After", it) } }
          .body((if (code == 200) """{"candidates":[{"content":{"parts":[{"text":"ok"}]}}]}""" else "{}").toResponseBody())
          .build()
    }.build()

    suspend fun generate(model: String = DEFAULT_GEMINI_MODEL, wait: suspend (Long) -> Unit = { delays.add(it) }): String =
        GeminiClient(http, wait).generate("test-key", model, "instructions", emptyList(),
            "read this", byteArrayOf(1,2,3))
  }

  @Test fun retries503WithoutRecapturingOrChangingRequest() = runBlocking {
    val fake = Fake(503, 503, 200)
    assertEquals("ok", fake.generate())
    assertEquals(listOf(DEFAULT_GEMINI_MODEL, DEFAULT_GEMINI_MODEL, DEFAULT_GEMINI_MODEL), fake.models)
    assertEquals(1, fake.bodies.distinct().size)
    assertEquals("AQID", JSONObject(fake.bodies.first()).getJSONArray("contents").getJSONObject(0)
        .getJSONArray("parts").getJSONObject(1).getJSONObject("inlineData").getString("data"))
    assertTrue(fake.delays[0] in 1000L..1350L)
    assertTrue(fake.delays[1] in 2000L..2350L)
  }

  @Test fun respectsRetryAfterAndCustomModel() = runBlocking {
    val fake = Fake(503, 503, 200, after = "5")
    assertEquals("ok", fake.generate("models/other-model"))
    assertEquals(listOf(5000L, 5000L), fake.delays)
    assertEquals(listOf("other-model"), fake.models.distinct())
  }

  @Test fun neverRetriesInvalidCredentialsOrQuota() = runBlocking {
    for (code in listOf(400,401,403,404,429)) {
      val fake = Fake(code, 200)
      val failure = runCatching { fake.generate() }.exceptionOrNull()
      assertEquals(code, (failure as ApiException).status)
      assertEquals(1, fake.models.size)
    }
  }

  @Test fun unavailableServiceHasBoundedRetries() = runBlocking {
    val fake = Fake(503, 503, 503, 200)
    val failure = runCatching { fake.generate() }.exceptionOrNull()
    assertEquals(503, (failure as ApiException).status)
    assertEquals(3, fake.models.size)
    val longWait = Fake(503, 200, after = "90")
    assertTrue(runCatching { longWait.generate() }.isFailure)
    assertEquals(1, longWait.models.size)
  }

  @Test fun stoppingDuringBackoffCancelsPendingRequest() = runBlocking {
    val fake = Fake(503, 200)
    val waiting = CompletableDeferred<Unit>()
    val job = launch { fake.generate { waiting.complete(Unit); awaitCancellation() } }
    withTimeout(5000) { waiting.await() }
    job.cancelAndJoin()
    assertEquals(1, fake.models.size)
  }

  private fun synthetic(request: okhttp3.Request, body: String, code: Int = 200) =
      Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("test")
          .body(body.toResponseBody()).build()

  @Test fun modelListPagesUseSavedKeyOnlyInHeader() = runBlocking {
    val requests = mutableListOf<okhttp3.Request>()
    val http = OkHttpClient.Builder().addInterceptor { chain ->
      requests += chain.request()
      synthetic(chain.request(), if (requests.size == 1)
          """{"models":[{"name":"models/gemini-flash","displayName":"Flash","supportedGenerationMethods":["generateContent"]},{"name":"models/other"}],"nextPageToken":"one+two/="}"""
          else """{"models":[{"name":"models/gemini-live","supportedGenerationMethods":["bidiGenerateContent"]},{"name":"models/gemini-embedding","supportedGenerationMethods":["embedContent"]}]}""")
    }.build()
    val rows = GeminiClient(http).listModels("saved-secret")
    assertEquals(2, requests.size)
    assertTrue(requests.all { it.method == "GET" && it.url.encodedPath == "/v1beta/models" &&
        it.header("x-goog-api-key") == "saved-secret" && !it.url.toString().contains("saved-secret") })
    assertEquals("one+two/=", requests.last().url.queryParameter("pageToken"))
    assertEquals(3, rows.size)
    assertEquals("Flash", rows.single { it.standard }.title)
    assertEquals("gemini-live", rows.single { it.live }.id)
    assertEquals("gemini-flash", GeminiModel.preferred(rows, "retired", false))
    assertEquals("gemini-live", GeminiModel.preferred(rows, "retired", true))
  }

  @Test fun keepValidSelectionAndHandleEmptyCatalog() {
    val rows = listOf(GeminiModel("gemini-pro","Pro",true,false),
        GeminiModel("gemini-flash","Flash",true,false))
    assertEquals("gemini-pro", GeminiModel.preferred(rows, "gemini-pro", false))
    assertEquals("gemini-flash", GeminiModel.preferred(rows, "old", false))
    assertEquals("saved", GeminiModel.preferred(emptyList(), "saved", false))
  }

  @Test fun provenLiveModelsComeFirstButAChoiceIsKept() {
    val ids = listOf("gemini-3.8-live", "gemini-4-live", "gemini-live-1", "gemini-other-live")
    val rows = ids.map { GeminiModel(it, it, false, true) }
    assertEquals("gemini-4-live", GeminiModel.preferred(rows, "retired", true))
    assertEquals("gemini-3.8-live", GeminiModel.preferred(rows, "gemini-3.8-live", true))
    assertEquals(listOf("gemini-4-live", "gemini-3.8-live", "gemini-live-1", "gemini-other-live"),
        GeminiModel.liveOrder(ids))
  }

  @Test fun repeatedPageTokenDoesNotLoop() = runBlocking {
    var count = 0
    val http = OkHttpClient.Builder().addInterceptor {
      count++
      synthetic(it.request(), """{"nextPageToken":"same"}""")
    }.build()
    assertTrue(runCatching { GeminiClient(http).listModels("key") }.isFailure)
    assertEquals(2, count)
  }

  @Test fun dnsReconnectUsesSameRequestAndImage() = runBlocking {
    val bodies = mutableListOf<String>()
    var routes = 0
    val http = OkHttpClient.Builder().addInterceptor {
      bodies += Buffer().apply { it.request().body!!.writeTo(this) }.readUtf8()
      if (bodies.size == 1) throw java.net.UnknownHostException()
      synthetic(it.request(), """{"candidates":[{"content":{"parts":[{"text":"answered"}]}}]}""")
    }.build()
    val answer = GeminiClient(http, {}, { routes++; it }).generate("k","gemini-test","read",
        emptyList(),"test",byteArrayOf(1,2,3))
    assertEquals("answered", answer)
    assertEquals(2, routes)
    assertEquals(1, bodies.distinct().size)
    assertTrue(bodies.first().contains("AQID"))
  }

  @Test fun permanentDnsFailureStopsAfterThreeAttempts() = runBlocking {
    var count = 0
    val http = OkHttpClient.Builder().addInterceptor {
      count++
      throw java.net.UnknownHostException()
    }.build()
    val failure = runCatching { GeminiClient(http, {}).listModels("k") }.exceptionOrNull()
    assertTrue(failure is java.net.UnknownHostException)
    assertEquals(3, count)
  }

  @Test fun rejectedKeyDoesNotCauseDnsRetries() = runBlocking {
    var count = 0
    val http = OkHttpClient.Builder().addInterceptor {
      count++
      synthetic(it.request(), "{}", 403)
    }.build()
    val failure = runCatching { GeminiClient(http).listModels("k") }.exceptionOrNull()
    assertEquals(403, (failure as ApiException).status)
    assertEquals(1, count)
  }
}
