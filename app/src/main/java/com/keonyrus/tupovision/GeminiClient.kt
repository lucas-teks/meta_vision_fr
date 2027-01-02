package com.keonyrus.tupovision

import java.net.UnknownHostException
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.Base64
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.random.Random
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

const val GEMINI_HOST = "generativelanguage.googleapis.com"
const val GEMINI_DNS_HELP = "Cannot reach Google’s Gemini server (DNS). Switch Wi-Fi or mobile data, check Private DNS or VPN settings, then refresh models."

data class GeminiModel(val id: String, val title: String, val standard: Boolean, val live: Boolean) {
  fun supports(isLive: Boolean) = if (isLive) live else standard

  companion object {
    /** Models known to hold a conversation come first. */
    fun liveOrder(ids: List<String>): List<String> =
        GeminiLive.KNOWN_MODELS.filter { it in ids } + ids.filter { it !in GeminiLive.KNOWN_MODELS }

    fun preferred(all: List<GeminiModel>, saved: String, live: Boolean): String {
      val compatible = all.filter { it.supports(live) }
      if (compatible.any { it.id == saved }) return saved
      if (live) GeminiLive.KNOWN_MODELS.firstOrNull { id -> compatible.any { it.id == id } }?.let { return it }
      return compatible.sortedBy { model ->
        val id = model.id
        (if ("flash" in id) 0 else 4) + (if ("preview" in id || "exp" in id) 2 else 0) +
            (if ("lite" in id) 1 else 0)
      }.firstOrNull()?.id ?: saved
    }
  }
}

/** A single prepared turn is reused on temporary server failures, including its original JPEG. */
class GeminiClient(
  private val client: OkHttpClient = OkHttpClient.Builder()
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(90, TimeUnit.SECONDS)
      .callTimeout(110, TimeUnit.SECONDS)
      .retryOnConnectionFailure(false)
      .followRedirects(false)
      .build(),
  private val wait: suspend (Long) -> Unit = { delay(it) },
  private val route: (OkHttpClient) -> OkHttpClient = { it },
) {
  private val endpoint = "https://$GEMINI_HOST/v1beta/models".toHttpUrl()

  // Reading a list twice is harmless, so an address that does not answer gives way to the next one.
  private val reader = client.newBuilder()
      .connectTimeout(6, TimeUnit.SECONDS)
      .retryOnConnectionFailure(true)
      .build()

  suspend fun listModels(apiKey: String, status: (String) -> Unit = {}): List<GeminiModel> {
    require(apiKey.isNotBlank()) { "Save a Gemini API key first." }
    val found = linkedMapOf<String, GeminiModel>()
    val seen = mutableSetOf<String>()
    var token = ""
    do {
      check(seen.add(token) && seen.size <= 100) { "Invalid Gemini model pagination. Refresh the list." }
      val url = endpoint.newBuilder().addQueryParameter("pageSize", "100")
      if (token.isNotEmpty()) url.addQueryParameter("pageToken", token)
      val request = Request.Builder().url(url.build()).header("x-goog-api-key", apiKey.trim()).build()
      val root = try {
        json(request, status)
      } catch (e: Temporary) {
        throw ApiException(e.status, "Google is busy. Refresh the model list shortly.")
      }
      val rows = root.optJSONArray("models") ?: JSONArray()
      for (i in 0 until rows.length()) {
        val row = rows.optJSONObject(i) ?: continue
        val name = row.optString("name")
        if (!name.startsWith("models/gemini", true)) continue
        val id = name.removePrefix("models/")
        if (!id.matches(Regex("[a-zA-Z0-9_.-]+"))) continue
        val methods = row.optJSONArray("supportedGenerationMethods") ?: JSONArray()
        val actions = (0 until methods.length()).map { methods.optString(it).lowercase() }
        // Live models that only translate or write down speech cannot hold a conversation.
        val live = "bidigeneratecontent" in actions &&
            !Regex("(^|-)(translate|transcribe)(-|$)").containsMatchIn(id)
        val standard = "generatecontent" in actions &&
            !Regex("(^|-)(tts|embedding|image|imagen|native-audio)(-|$)").containsMatchIn(id)
        found[id] = GeminiModel(id, row.optString("displayName").ifBlank { id }, standard, live)
      }
      token = root.optString("nextPageToken").trim()
    } while (token.isNotEmpty())
    return found.values.sortedBy { it.id }
  }

  private class Temporary(val status: Int, val retryAfterMs: Long?) : IOException()

  private fun retryAfter(value: String?): Long? {
    val raw = value?.trim() ?: return null
    raw.toLongOrNull()?.let { return it.coerceIn(0, 86_400) * 1000L }
    return runCatching {
      (ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() -
          System.currentTimeMillis()).coerceAtLeast(0L)
    }.getOrNull()
  }

  suspend fun generate(
      apiKey: String, model: String, instructions: String, history: List<Turn>,
      question: String, jpeg: ByteArray?, status: (String) -> Unit = {},
  ): String {
    val modelId = model.trim().removePrefix("models/")
    require(modelId.matches(Regex("[A-Za-z0-9_.-]+"))) { "Invalid Gemini model name" }
    val payload = withContext(Dispatchers.Default) {
      fun content(role: String, parts: JSONArray) =
          JSONObject().put("role", role).put("parts", parts)
      fun textPart(value: String) = JSONObject().put("text", value)
      val contents = JSONArray()
      for (turn in history) {
        contents.put(content("user", JSONArray().put(textPart(turn.question))))
        contents.put(content("model", JSONArray().put(textPart(turn.answer))))
      }
      val parts = JSONArray().put(textPart(question))
      if (jpeg != null) parts.put(JSONObject().put("inlineData", JSONObject()
          .put("mimeType", "image/jpeg")
          .put("data", Base64.getEncoder().encodeToString(jpeg))))
      contents.put(content("user", parts))
      val body = JSONObject().put("contents", contents)
          .put("systemInstruction", JSONObject().put("parts", JSONArray().put(textPart(instructions))))
      body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
    }
    val target = modelId
    for (attempt in 1..3) {
      val request = Request.Builder()
          .url("https://generativelanguage.googleapis.com/v1beta/models/" + target + ":generateContent")
          .header("x-goog-api-key", apiKey.trim())
          .post(payload)
          .build()
      try {
        return answer(json(request, status))
      } catch (e: Temporary) {
        val pause = maxOf(e.retryAfterMs ?: 0L, (1000L shl (attempt - 1)) + Random.nextLong(350L))
        if (attempt == 3 || pause > 15_000L) {
          throw ApiException(e.status, "Gemini is temporarily unavailable (HTTP ${e.status}). Try again later.")
        }
        status("Gemini busy · retry ${attempt}/2 · $target")
        wait(pause)
      }
    }
    error("Gemini retries exhausted")
  }

  // A DNS failure happens before any request body reaches Google. Retry the identical request
  // after re-evaluating the route. Never replay a timed-out POST on another connection.
  private suspend fun json(request: Request, status: (String) -> Unit): JSONObject {
    for (attempt in 0..2) {
      try {
        return send(request)
      } catch (e: UnknownHostException) {
        if (attempt == 2) throw e
        status("Reconnecting to Google · DNS retry ${attempt + 1}/2")
        wait(if (attempt == 0) 900L else 2300L)
      }
    }
    error("Could not reach Gemini")
  }

  private suspend fun send(request: Request): JSONObject =
      suspendCancellableCoroutine { cont ->
      val reading = request.method == "GET"
      val call = route(if (reading) reader else client).newCall(request)
      if (reading) call.timeout().timeout(25, TimeUnit.SECONDS)
      cont.invokeOnCancellation { call.cancel() }
      call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
          if (cont.isActive) cont.resumeWithException(e)
        }
        override fun onResponse(call: Call, response: Response) {
          try {
            val result = response.use { r ->
              if (r.code in setOf(500, 502, 503, 504)) {
                throw Temporary(r.code, retryAfter(r.header("Retry-After")))
              }
              if (!r.isSuccessful) {
                val hint = when (r.code) {
                  400 -> "Check the Gemini model and request."
                  401, 403 -> "Check the Gemini API key and its permissions."
                  404 -> "Select an available Gemini model in Settings."
                  429 -> "Gemini quota reached."
                  else -> "Try again later."
                }
                throw ApiException(r.code, "Gemini HTTP ${r.code}: $hint")
              }
              JSONObject(r.body?.string().orEmpty())
            }
            if (cont.isActive) cont.resume(result)
          } catch (e: Exception) {
            if (cont.isActive) cont.resumeWithException(e)
          }
        }
      })
    }

  private fun answer(root: JSONObject): String {
    val reply = root.optJSONArray("candidates")?.optJSONObject(0)
        ?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
    val out = StringBuilder()
    for (i in 0 until reply.length()) {
      val part = reply.optJSONObject(i) ?: continue
      if (!part.optBoolean("thought")) out.append(part.optString("text"))
    }
    return out.toString().trim().ifEmpty { error("Gemini returned no spoken answer.") }
  }
}
