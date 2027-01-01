package com.keonyrus.tupovision

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.File
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer

/** One offline recognizer at a time. The microphone is always released before control changes hands. */
class OfflineCommands(private val context: Context) {
  companion object {
    private const val MODEL = "vosk-model-small-fr-0.22"

    /** Only a French model is bundled. */
    fun speaks(language: String): Boolean = language.substringBefore('-').equals("fr", ignoreCase = true)

    val STARTS = listOf("démarre la conversation", "démarrer la conversation", "commence la conversation",
        "commencer la conversation", "lance la conversation", "lancer la conversation",
        "démarre la vidéo", "assistant démarre la conversation")
    val STOPS = listOf("arrête la conversation", "arrêter la conversation", "termine la conversation",
        "terminer la conversation", "stop la conversation", "arrête la vidéo", "assistant arrête la conversation")

    /** Close sentences the recognizer must be able to hear, or it would force them into a command. */
    val DECOYS = listOf("ne démarre pas la conversation", "n'arrête pas la conversation",
        "comment démarrer la conversation", "comment arrêter la conversation", "je démarre la voiture",
        "on commence la réunion", "arrête la musique", "la conversation")
  }

  private val lock = Mutex()
  private var model: Model? = null

  suspend fun unload() = withContext(Dispatchers.IO) {
    lock.withLock {
      model?.close()
      model = null
    }
  }

  private suspend fun unpack(): File {
    val name = MODEL
    val target = File(context.noBackupFilesDir, name)
    if (File(target, "am/final.mdl").isFile) return target
    val temp = File(context.noBackupFilesDir, "$name.partial")
    temp.deleteRecursively()
    check(temp.mkdirs())
    ZipInputStream(context.assets.open("wake-model.zip").buffered()).use { stream ->
      while (true) {
        currentCoroutineContext().ensureActive()
        val entry = stream.nextEntry ?: break
        if (entry.isDirectory) continue
        require(entry.name.startsWith("$name/"))
        val file = File(temp, entry.name.removePrefix("$name/"))
        require(file.canonicalPath.startsWith(temp.canonicalPath + File.separator))
        file.parentFile?.mkdirs()
        file.outputStream().buffered().use { stream.copyTo(it) }
      }
    }
    check(File(temp, "am/final.mdl").isFile && File(temp, "conf/model.conf").isFile)
    check(temp.renameTo(target))
    return target
  }

  /** Only the complete command result leaves this loop. No raw audio or other speech is retained. */
  @SuppressLint("MissingPermission")
  suspend fun waitFor(
      video: Boolean,
      stopOnly: Boolean,
      headset: AudioDeviceInfo?,
      partial: ((String) -> Unit)? = null,
      ready: (Boolean?) -> Unit,
  ): String = withContext(Dispatchers.IO) {
    lock.withLock {
      val acoustic = model ?: Model(unpack().absolutePath).also { model = it }
      currentCoroutineContext().ensureActive()
      val grammar = JSONArray(STARTS + STOPS + DECOYS + "[unk]").toString()
      // Questions use the full vocabulary, never the command-only grammar.
      val recognizer = if (partial == null) Recognizer(acoustic, 16000f, grammar)
          else Recognizer(acoustic, 16000f)
      val turn = SpeechTurn()
      var answer = ""
      var checkedAt = 0L
      try {
        val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(min > 0)
        val source = if (headset != null) MediaRecorder.AudioSource.VOICE_COMMUNICATION
            else MediaRecorder.AudioSource.VOICE_RECOGNITION
        val mic = AudioRecord(source, 16000, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 2, 16384))
        try {
          currentCoroutineContext().ensureActive()
          check(mic.state == AudioRecord.STATE_INITIALIZED)
          if (headset != null) mic.setPreferredDevice(headset)
          mic.startRecording()
          check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING)
          val samples = ShortArray(1600)
          var previousRoute: Int? = null
          var silenced = false
          var announced = false
          var untilRouteCheck = 0
          var emptyReads = 0
          while (currentCoroutineContext().isActive) {
            val count = mic.read(samples, 0, samples.size, AudioRecord.READ_NON_BLOCKING)
            check(count >= 0) { "Microphone disconnected" }
            if (count == 0) {
              check(++emptyReads < 200) { "Microphone busy" }
              delay(20)
              continue
            }
            emptyReads = 0
            untilRouteCheck -= count
            if (untilRouteCheck <= 0) {
              untilRouteCheck = 8000
              val route = mic.routedDevice
              val muted = mic.activeRecordingConfiguration?.isClientSilenced == true
              if (!announced || previousRoute != route?.id || muted != silenced) {
                announced = true
                previousRoute = route?.id
                silenced = muted
                val bluetooth = route?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    route?.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                withContext(Dispatchers.Main.immediate) { ready(if (muted) null else bluetooth) }
              }
            }
            if (silenced) continue
            val complete = recognizer.acceptWaveForm(samples, count)
            if (partial != null) {
              val now = android.os.SystemClock.elapsedRealtime()
              if (!complete && now - checkedAt < 180L) continue
              checkedAt = now
              if (!complete) {
                val draft = JSONObject(recognizer.partialResult).optString("partial")
                if (turn.update(draft, now)) withContext(Dispatchers.Main.immediate) { partial(draft) }
                if (!turn.due(now)) continue
              }
              val result = if (complete) recognizer.result else recognizer.finalResult
              answer = turn.result(JSONObject(result).optString("text"))
              if (answer.isNotEmpty()) break
              if (!complete) recognizer.reset()
              if (turn.update("", now)) withContext(Dispatchers.Main.immediate) { partial("") }
              continue
            }
            if (!complete) continue
            val heard = JSONObject(recognizer.result).optString("text")
            val matched = if (stopOnly) RemoteControl.command(heard) == RemoteControl.Command.STOP
                else RemoteControl.starts(heard, video)
            if (matched) break
          }
          currentCoroutineContext().ensureActive()
          answer
        } finally {
          runCatching { mic.stop() }
          mic.release()
        }
      } finally {
        recognizer.close()
      }
    }
  }
}
