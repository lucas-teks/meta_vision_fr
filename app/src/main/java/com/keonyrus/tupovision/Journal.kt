package com.keonyrus.tupovision

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** What happened, as a closed list. There is deliberately no event for speech, text or images. */
enum class Ev(val label: String) {
  APP_START("Application démarrée"),
  PREVIOUS_EXIT("Fermeture précédente"),
  CRASH("Erreur fatale"),
  ARMED("Veille activée"),
  DISARMED("Veille désactivée"),
  SERVICE_START("Service démarré"),
  SERVICE_STOP("Service arrêté"),
  SERVICE_LOST("Service fermé par Android"),
  BOOT("Téléphone redémarré"),
  SDK_READY("SDK Meta prêt"),
  SDK_FAILED("SDK Meta en échec"),
  SDK_RESET("SDK Meta réinitialisé"),
  REGISTRATION("Liaison Meta"),
  LINK_UP("Lunettes connectées"),
  LINK_DOWN("Lunettes déconnectées"),
  GLASSES("État des lunettes"),
  TRIGGER("Déclencheur"),
  KEY("Touche reçue"),
  GESTURE("Geste reçu"),
  GESTURE_IGNORED("Geste ignoré"),
  RETRY("Nouvel essai"),
  STAGE("État"),
  ANNOUNCE("Annonce"),
  TALK_BEGIN("Conversation demandée"),
  TALK_READY("Conversation active"),
  STOP_ASKED("Arrêt demandé"),
  TALK_END("Conversation terminée"),
  CAMERA("Caméra"),
  AUDIO("Audio"),
  GEMINI("Gemini"),
  NETWORK("Réseau"),
  CALL("Appel téléphonique"),
  PROBLEM("Problème"),
  TEST("Test"),
}

/** The simulation app is built together with the main one and would otherwise carry its name. */
val VARIANT: String = if (Simulation.ENABLED) "SIMULATION" else BuildConfig.VARIANT

/**
 * The exportable log. Kept across restarts because Android may kill the app before anyone looks.
 * [detail] is for technical values only; [clean] removes anything that identifies a person or a
 * device in case a library puts it in an error message.
 */
object Journal {
  private const val MAX_BYTES = 200_000L
  private val writer = Executors.newSingleThreadExecutor { Thread(it, "journal").apply { isDaemon = true } }
  private val clock = SimpleDateFormat("dd/MM HH:mm:ss", Locale.FRANCE)
  private var file: File? = null

  private val secrets = listOf(
      Regex("""AIza[\w-]{10,}"""), Regex("""\b(?:sk|ya29|eyJ)[\w.-]{12,}"""),
      Regex("""(?i)\b(?:key|token|bearer)\b[=: ]+\S+"""),
      Regex("""[\w.+-]+@[\w-]+\.[\w.]+"""),
      Regex("""\b(?:[0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}\b"""),
      Regex("""\b[0-9a-fA-F]{24,}\b"""),
      Regex("""\+?\d[\d ]{8,}\d"""))

  fun clean(detail: String): String {
    var text = detail.replace(Regex("\\s+"), " ").trim()
    for (pattern in secrets) text = pattern.replace(text, "[masqué]")
    return text.take(160)
  }

  fun attach(context: Context) {
    file = File(context.filesDir, "journal.txt")
    add(Ev.APP_START, "${BuildConfig.VERSION_CODE} $VARIANT ${BuildConfig.COMMIT}")
    previousExits(context)
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
      runCatching {
        val where = error.stackTrace.take(6).joinToString(" < ") { "${it.fileName}:${it.lineNumber}" }
        write(line(Ev.CRASH, "${error.javaClass.simpleName} $where"))
      }
      previous?.uncaughtException(thread, error)
    }
  }

  /**
   * Tells a battery manager kill from a crash, without ADB. Android keeps the last few ends of the
   * process with the words of whoever caused them, so those missed by an earlier version show too.
   */
  private fun previousExits(context: Context) {
    runCatching {
      val memory = context.getSharedPreferences("journal", Context.MODE_PRIVATE)
      val seen = memory.getLong("exit_seen", 0L)
      val exits = context.getSystemService(ActivityManager::class.java)
          .getHistoricalProcessExitReasons(context.packageName, 0, 12).filter { it.timestamp > seen }
      if (exits.isEmpty()) return
      memory.edit().putLong("exit_seen", exits.maxOf { it.timestamp }).apply()
      exits.sortedBy { it.timestamp }.forEach {
        add(Ev.PREVIOUS_EXIT, "${clock.format(Date(it.timestamp))}, ${exitReason(it)}, " +
            "priorité ${it.importance}" + (it.description?.takeIf(String::isNotBlank)?.let { words -> ", $words" } ?: ""))
      }
    }
  }

  private fun exitReason(exit: ApplicationExitInfo): String = when (exit.reason) {
    ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "plantage"
    ApplicationExitInfo.REASON_ANR -> "ne répondait plus"
    ApplicationExitInfo.REASON_LOW_MEMORY -> "mémoire insuffisante"
    ApplicationExitInfo.REASON_USER_REQUESTED -> "fermée par l'utilisateur ou le système"
    ApplicationExitInfo.REASON_USER_STOPPED -> "utilisateur arrêté"
    ApplicationExitInfo.REASON_SIGNALED -> "tuée, signal ${exit.status}"
    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "consommation excessive"
    ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "permission modifiée"
    ApplicationExitInfo.REASON_OTHER -> "fermée par le téléphone"
    16 -> "mise à jour"  // REASON_PACKAGE_UPDATED, newer than the oldest Android supported here.
    else -> "code ${exit.reason}"
  }

  fun add(event: Ev, detail: String = "") {
    val line = line(event, clean(detail))
    writer.execute { runCatching { write(line) } }
  }

  private fun line(event: Ev, detail: String): String = synchronized(clock) {
    "${clock.format(Date())}  ${event.label}" + if (detail.isEmpty()) "\n" else " · $detail\n"
  }

  @Synchronized private fun write(line: String) {
    val target = file ?: return
    if (target.length() > MAX_BYTES) {
      val kept = target.readLines().let { it.drop(it.size / 2) }
      target.writeText(kept.joinToString("\n", postfix = "\n"))
    }
    target.appendText(line)
  }

  fun read(lines: Int = Int.MAX_VALUE): String =
      runCatching { file?.readLines()?.takeLast(lines)?.joinToString("\n") }.getOrNull().orEmpty()
}
