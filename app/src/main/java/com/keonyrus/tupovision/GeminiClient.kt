package com.keonyrus.tupovision

import android.util.Base64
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

/** Standard Gemini multimodal turn. A request has zero or one still image, never live video. */
object GeminiClient {
  private val client = OkHttpClient.Builder()
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(90, TimeUnit.SECONDS)
      .callTimeout(110, TimeUnit.SECONDS)
      .build()

  suspend fun generate(
      apiKey: String, model: String, instructions: String, history: List<Turn>,
      question: String, jpeg: ByteArray?,
  ): String {
    val modelId = model.trim().removePrefix("models/")
    require(modelId.matches(Regex("[A-Za-z0-9_.-]+"))) { "Invalid Gemini model name" }
    fun content(role: String, parts: JSONArray) =
        JSONObject().put("role", role).put("parts", parts)
    fun textPart(value: String) = JSONObject().put("text", value)
    val contents = JSONArray()
    for (turn in history) {
      contents.put(content("user", JSONArray().put(textPart(turn.question))))
      contents.put(content("model", JSONArray().put(textPart(turn.answer))))
    }
    val parts = JSONArray().put(textPart(question))
    if (jpeg != null) parts.put(JSONObject().put("inline_data", JSONObject()
        .put("mime_type", "image/jpeg")
        .put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP))))
    contents.put(content("user", parts))
    val body = JSONObject().put("contents", contents)
        .put("system_instruction", JSONObject().put("parts", JSONArray().put(textPart(instructions))))
    val request = Request.Builder()
        .url("https://generativelanguage.googleapis.com/v1beta/models/" + modelId + ":generateContent")
        .header("x-goog-api-key", apiKey)
        .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        .build()
    return suspendCancellableCoroutine { cont ->
      val call = client.newCall(request)
      cont.invokeOnCancellation { call.cancel() }
      call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
          if (cont.isActive) cont.resumeWithException(e)
        }
        override fun onResponse(call: Call, response: Response) {
          try {
            val result = response.use { r ->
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
}
