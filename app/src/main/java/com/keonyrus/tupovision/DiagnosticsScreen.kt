package com.keonyrus.tupovision

import android.content.Context
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** How much a line can be trusted. Nothing is ever shown as working because it should be. */
private sealed interface Proof {
  data class Seen(val at: Long, val ok: Boolean?) : Proof
  data object Sdk : Proof
  data object Phone : Proof
  data object None : Proof
}

private class Line(val label: Int, val value: String, val proof: Proof)

private fun time(at: Long): String = SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE).format(Date(at))

private fun version(context: Context, name: String): String? =
    runCatching { context.packageManager.getPackageInfo(name, 0).versionName }.getOrNull()

private fun lines(context: Context, state: UiState): List<Line> {
  fun text(id: Int) = context.getString(id)
  fun yes(value: Boolean?) = text(when (value) { true -> R.string.yes; false -> R.string.no; null -> R.string.unknown })
  val glasses = state.glasses
  fun sdk(value: String?) = if (value.isNullOrBlank()) text(R.string.unknown) to Proof.None else value to Proof.Sdk
  fun told(label: Int, value: String?): Line = sdk(value).let { Line(label, it.first, it.second) }
  fun proven(label: Int, check: Check): Line = state.checks[check].let {
    Line(label, it?.detail ?: text(R.string.never_tested), if (it == null) Proof.None else Proof.Seen(it.at, it.ok))
  }
  return listOf(
      Line(R.string.diag_app, "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ${BuildConfig.VARIANT} ${BuildConfig.COMMIT}", Proof.Phone),
      Line(R.string.diag_phone, "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}", Proof.Phone),
      Line(R.string.diag_sdk, BuildConfig.MWDAT_VERSION, Proof.Phone),
      Line(R.string.diag_meta_ai, version(context, "com.facebook.stella") ?: text(R.string.absent), Proof.Phone),
      told(R.string.diag_firmware, glasses?.firmware),
      told(R.string.diag_compatible, glasses?.compatibility),
      Line(R.string.diag_permissions, yes(state.permissionsGranted), Proof.Phone),
      Line(R.string.diag_notifications, yes(state.notificationsAllowed), Proof.Phone),
      told(R.string.diag_registration, state.registration),
      Line(R.string.diag_connected, yes(state.hasActiveDevice), Proof.Sdk),
      told(R.string.diag_model, glasses?.model),
      Line(R.string.diag_worn, yes(glasses?.worn), if (glasses?.worn == null) Proof.None else Proof.Sdk),
      Line(R.string.diag_open, yes(glasses?.open), if (glasses?.open == null) Proof.None else Proof.Sdk),
      told(R.string.diag_battery, glasses?.battery?.let { "$it %" }),
      Line(R.string.diag_stage, text(state.stage.text()), Proof.Phone),
      Line(R.string.diag_service, yes(KeepAliveService.active), Proof.Phone),
      Line(R.string.diag_output, yes(MediaWatch.glassesOutput(context)), Proof.Phone),
      proven(R.string.diag_video, Check.VIDEO),
      proven(R.string.diag_photo, Check.PHOTO),
      proven(R.string.diag_microphone, Check.MICROPHONE),
      proven(R.string.diag_gemini, Check.GEMINI),
      Line(R.string.diag_problem, state.problem?.let { text(it.text()) + " " + state.problemDetail } ?: text(R.string.none), Proof.Phone),
  )
}

private fun proofText(context: Context, proof: Proof): String = when (proof) {
  is Proof.Seen -> context.getString(when (proof.ok) {
    true -> R.string.proof_seen; false -> R.string.proof_failed; null -> R.string.proof_by_ear
  }, time(proof.at))
  Proof.Sdk -> context.getString(R.string.proof_sdk)
  Proof.Phone -> context.getString(R.string.proof_phone)
  Proof.None -> context.getString(R.string.proof_none)
}

/** Header of the exported journal. Contains no name, key, image or conversation. */
fun diagnosticsText(context: Context, state: UiState): String = buildString {
  lines(context, state).forEach { appendLine("${context.getString(it.label)} : ${it.value} [${proofText(context, it.proof)}]") }
  state.triggers.forEach { (trigger, status) ->
    appendLine("${context.getString(trigger.text())} : ${context.getString(status.availability.text())}" +
        (status.why?.let { " · " + context.getString(it.text()) } ?: "") +
        (status.lastEvent?.let { " · " + time(it) } ?: ""))
  }
}.let { text -> text.lines().joinToString("\n") { Journal.clean(it) } }

@Composable
fun DiagnosticsScreen(state: UiState, actions: ScreenActions, back: () -> Unit) {
  val context = LocalContext.current
  var tick by remember { mutableIntStateOf(0) }
  var journal by remember { mutableStateOf("") }
  // Some values, such as the audio output, change without any event to observe.
  LaunchedEffect(Unit) { while (true) { delay(2_000); tick++ } }
  LaunchedEffect(tick) { journal = withContext(Dispatchers.IO) { Journal.read(40) } }
  Screen(stringResource(R.string.diagnostics_title), back) {
    Button(onClick = actions.shareJournal, Modifier.fillMaxWidth()) { Text(stringResource(R.string.share_journal)) }
    Hint(R.string.share_journal_help)
    Tests(state)
    TriggerPanel(state)
    Panel(stringResource(R.string.section_state)) {
      val shown = remember(state, tick) { lines(context, state) }
      shown.forEach { line ->
        Column(Modifier.fillMaxWidth()) {
          Text(stringResource(line.label), style = MaterialTheme.typography.labelMedium)
          Text(line.value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
          Text(proofText(context, line.proof), style = MaterialTheme.typography.bodySmall,
              color = when {
                line.proof is Proof.Seen && line.proof.ok == false -> MaterialTheme.colorScheme.error
                line.proof is Proof.Seen -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
              })
        }
      }
    }
    Panel(stringResource(R.string.section_repair)) {
      OutlinedButton(onClick = Engine::restartStandby, Modifier.fillMaxWidth(), enabled = !state.locked && state.standby) {
        Text(stringResource(R.string.repair_triggers))
      }
      OutlinedButton(onClick = Engine::resetSdk, Modifier.fillMaxWidth(), enabled = !state.locked) {
        Text(stringResource(R.string.repair_session))
      }
      Hint(R.string.repair_help)
    }
    Panel(stringResource(R.string.section_journal)) {
      Text(journal, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp)
    }
  }
}

@Composable
private fun TriggerPanel(state: UiState) {
  Panel(stringResource(R.string.section_triggers)) {
    if (!state.standby) Hint(R.string.tests_need_standby)
    Trigger.entries.forEach { trigger ->
      val status = state.triggers[trigger] ?: return@forEach
      Column(Modifier.fillMaxWidth()) {
        Text(stringResource(trigger.text()), style = MaterialTheme.typography.bodyLarge)
        TriggerLine(status)
        Text(status.lastEvent?.let { stringResource(R.string.last_event, time(it)) } ?: stringResource(R.string.no_event),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
  }
}

private fun Check.title(): Int = when (this) {
  Check.SOUND -> R.string.test_sound
  Check.VOICE -> R.string.test_voice
  Check.MICROPHONE -> R.string.test_microphone
  Check.GESTURES -> R.string.test_gestures
  Check.VIDEO -> R.string.test_video
  Check.PHOTO -> R.string.test_photo
  Check.GEMINI -> R.string.test_gemini
  Check.COMMANDS -> R.string.test_commands
}

@Composable
private fun Tests(state: UiState) {
  val context = LocalContext.current
  Panel(stringResource(R.string.section_tests)) {
    Hint(R.string.tests_help)
    if (state.testing != null) {
      LinearProgressIndicator(Modifier.fillMaxWidth())
      Text(stringResource(when (state.testing) {
        Check.GESTURES -> R.string.test_gestures_now
        Check.COMMANDS -> R.string.test_commands_now
        Check.MICROPHONE -> R.string.test_microphone_now
        else -> R.string.test_running
      }), style = MaterialTheme.typography.titleMedium)
    }
    Check.entries.forEach { check ->
      // These need glasses; the others work with the phone alone.
      val possible = when (check) {
        Check.VIDEO, Check.PHOTO -> state.hasActiveDevice
        Check.GESTURES -> state.standby && state.hasActiveDevice
        Check.GEMINI -> state.geminiKeySet
        Check.MICROPHONE, Check.COMMANDS -> state.permissionsGranted
        else -> true
      }
      OutlinedButton(onClick = { Probes.run(check) }, Modifier.fillMaxWidth(), enabled = possible && !state.locked) {
        Text(stringResource(check.title()))
      }
      state.checks[check]?.let {
        Text(proofText(context, Proof.Seen(it.at, it.ok)) + " · " + it.detail, style = MaterialTheme.typography.bodySmall,
            color = if (it.ok == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
      }
    }
    state.frame?.let {
      HorizontalDivider()
      Image(it.asImageBitmap(), contentDescription = stringResource(R.string.image_shared),
          modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp), contentScale = ContentScale.Fit)
    }
  }
}
