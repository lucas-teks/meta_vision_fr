package com.keonyrus.tupovision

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
) {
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
    var target = modelId
    for (attempt in 1..3) {
      val request = Request.Builder()
          .url("https://generativelanguage.googleapis.com/v1beta/models/" + target + ":generateContent")
          .header("x-goog-api-key", apiKey.trim())
          .post(payload)
          .build()
      try {
        return send(request)
      } catch (e: Temporary) {
        val pause = maxOf(e.retryAfterMs ?: 0L, (1000L shl (attempt - 1)) + Random.nextLong(350L))
        if (attempt == 3 || pause > 15_000L) {
          throw ApiException(e.status, "Gemini is temporarily unavailable (HTTP ${e.status}). Try again later.")
        }
        if (attempt == 2 && modelId == DEFAULT_GEMINI_MODEL && e.status == 503) {
          target = "gemini-3.5-flash-lite"
        }
        status("Gemini busy · retry ${attempt}/2 · $target")
        wait(pause)
      }
    }
    error("Gemini retries exhausted")
  }

  private suspend fun send(request: Request): String =
      suspendCancellableCoroutine { cont ->
      val call = client.newCall(request)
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
              val root = JSONObject(r.body?.string().orEmpty())
              val reply = root.optJSONArray("candidates")?.optJSONObject(0)
                  ?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
              val out = StringBuilder()
              for (i in 0 until reply.length()) {
                val part = reply.optJSONObject(i) ?: continue
                if (!part.optBoolean("thought")) out.append(part.optString("text"))
              }
              out.toString().trim().ifEmpty { error("Gemini returned no spoken answer.") }
            }
            if (cont.isActive) cont.resume(result)
          } catch (e: Exception) {
            if (cont.isActive) cont.resumeWithException(e)
          }
        }
      })
    }
}
