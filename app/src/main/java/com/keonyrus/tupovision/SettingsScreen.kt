package com.keonyrus.tupovision

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/** Title bar and scrolling body shared by every screen meant for the person who installs the app. */
@Composable
fun Screen(title: String, back: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
  Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 18.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
      Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall,
          fontWeight = FontWeight.Bold)
      if (back != null) OutlinedButton(onClick = back) { Text(stringResource(R.string.action_back)) }
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
  }
}

@Composable
fun SetupScreen(state: UiState, actions: ScreenActions, onSettings: () -> Unit) {
  Screen(stringResource(R.string.setup_title), null) {
    Hint(R.string.setup_intro)
    ProblemCard(state)
    Connection(state, actions)
    Provider(state, actions.signIn)
    OutlinedButton(onClick = onSettings, Modifier.fillMaxWidth()) { Text(stringResource(R.string.settings_title)) }
  }
}

@Composable
fun SettingsScreen(state: UiState, actions: ScreenActions, onDiagnostics: () -> Unit, back: () -> Unit) {
  Screen(stringResource(R.string.settings_title), back) {
    ProblemCard(state)
    Panel(stringResource(R.string.section_standby)) {
      Text(stringResource(state.stage.text()), style = MaterialTheme.typography.titleMedium)
      Toggle(R.string.set_standby, state.standby || state.arming, state.testing == null && !state.arming) {
        if (it) actions.arm() else Engine.disarm()
      }
      Hint(R.string.set_standby_help)
      if (state.locked) Hint(R.string.settings_locked)
    }
    Button(onClick = onDiagnostics, Modifier.fillMaxWidth()) { Text(stringResource(R.string.diagnostics_title)) }
    Connection(state, actions)
    Provider(state, actions.signIn)
    TriggerSettings(state, actions)
    SignalSettings(state)
    CameraSettings(state)
    ReliabilitySettings(state, actions)
    Conversation(state, actions)
    if (Simulation.ENABLED) Panel("Simulation") { Simulation.Panel() }
    Hint(R.string.about)
  }
}

@Composable
private fun ProblemCard(state: UiState) {
  val problem = state.problem ?: return
  Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
    Column(Modifier.fillMaxWidth().padding(14.dp)) {
      Text(stringResource(problem.text()), color = MaterialTheme.colorScheme.onErrorContainer)
      if (state.problemDetail.isNotBlank()) Text(state.problemDetail, style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onErrorContainer)
      if (problem == Problem.NETWORK) InternetSettingsButton()
      TextButton(onClick = Engine::clearProblem) { Text(stringResource(R.string.action_dismiss)) }
    }
  }
}

@Composable
private fun Connection(state: UiState, actions: ScreenActions) {
  var help by rememberSaveable { mutableStateOf(false) }
  Panel(stringResource(R.string.section_connection)) {
    Status(state.permissionsGranted, R.string.setup_permissions)
    if (!state.permissionsGranted) Button(onClick = actions.grantPermissions) { Text(stringResource(R.string.setup_permissions_do)) }
    Status(state.notificationsAllowed, R.string.setup_notifications)
    if (!state.notificationsAllowed) OutlinedButton(onClick = actions.notificationSettings) {
      Text(stringResource(R.string.setup_notifications_do))
    }
    Status(state.metaInstalled, R.string.setup_meta)
    if (!state.metaInstalled) OutlinedButton(onClick = actions.installMetaAi) { Text(stringResource(R.string.setup_meta_do)) }
    Status(state.registered, R.string.setup_linked)
    if (!state.registered) Button(onClick = actions.link, enabled = state.permissionsGranted && state.metaInstalled) {
      Text(stringResource(R.string.setup_link_do))
    } else {
      Status(state.hasActiveDevice, if (state.hasActiveDevice) R.string.setup_present else R.string.setup_absent)
      var confirm by remember { mutableStateOf(false) }
      if (!confirm) TextButton(onClick = { confirm = true }, enabled = !state.locked) { Text(stringResource(R.string.setup_unlink)) }
      else {
        Hint(R.string.setup_unlink_warning)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(onClick = { confirm = false }) { Text(stringResource(R.string.action_cancel)) }
          TextButton(onClick = { confirm = false; actions.unlink() }) { Text(stringResource(R.string.setup_unlink)) }
        }
      }
    }
    TextButton(onClick = { help = !help }) { Text(stringResource(R.string.setup_help)) }
    if (help) Hint(R.string.setup_help_text)
  }
}

@Composable
private fun InternetSettingsButton() {
  val context = LocalContext.current
  TextButton(onClick = {
    runCatching { context.startActivity(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)) }
        .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } }
  }) { Text(stringResource(R.string.action_internet)) }
}

@Composable
private fun Provider(state: UiState, signIn: () -> Unit) {
  Panel(stringResource(R.string.section_assistant)) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      FilterChip(selected = state.liveMode, onClick = { Engine.setLiveMode(true) }, enabled = !state.locked,
          label = { Text("Gemini") }, modifier = Modifier.weight(1f))
      FilterChip(selected = !state.liveMode, onClick = { Engine.setLiveMode(false) }, enabled = !state.locked,
          label = { Text("ChatGPT") }, modifier = Modifier.weight(1f))
    }
    if (state.liveMode) {
      Status(state.geminiKeySet, if (state.geminiKeySet) R.string.key_saved else R.string.key_missing)
      if (state.geminiKeySet) {
        GeminiPicker(state)
        TextButton(onClick = { Engine.clearGeminiKey() }, enabled = !state.locked) { Text(stringResource(R.string.key_remove)) }
      } else {
        var key by remember { mutableStateOf("") }
        OutlinedTextField(value = key, onValueChange = { key = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.key_label)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation())
        Button(onClick = { Engine.setGeminiKey(key); key = "" }, enabled = key.isNotBlank()) {
          Text(stringResource(R.string.key_save))
        }
        Hint(R.string.key_help)
      }
    } else {
      Status(state.signedIn, if (state.signedIn) R.string.chatgpt_connected else R.string.chatgpt_missing)
      if (!state.signedIn) {
        Button(onClick = signIn, enabled = !state.loginInProgress) { Text(stringResource(R.string.chatgpt_sign_in)) }
      } else {
        Picker(state.model, state.models.map { it to it }, !state.locked, Engine::setModel)
        TextButton(onClick = { Engine.signOut() }, enabled = !state.locked) { Text(stringResource(R.string.chatgpt_sign_out)) }
      }
    }
  }
}

@Composable
private fun GeminiPicker(state: UiState) {
  val live = state.geminiLive
  val options = state.geminiModels.filter { it.supports(live) }
  Text(stringResource(if (live) R.string.model_live else R.string.model_standard),
      style = MaterialTheme.typography.titleMedium)
  Picker(if (live) state.geminiLiveModel else state.geminiModel, options.map { it.id to "${it.title}\n${it.id}" },
      !state.locked && options.isNotEmpty(), Engine::setGeminiModel)
  if (state.loadingGemini) LinearProgressIndicator(Modifier.fillMaxWidth())
  if (state.modelNotice.isNotBlank()) Text(state.modelNotice, style = MaterialTheme.typography.bodySmall)
  Hint(R.string.model_help)
  TextButton(onClick = Engine::refreshGeminiModels, enabled = !state.loadingGemini) { Text(stringResource(R.string.model_refresh)) }
}

@Composable
private fun Picker(selected: String, options: List<Pair<String, String>>, enabled: Boolean, pick: (String) -> Unit) {
  var expanded by remember { mutableStateOf(false) }
  Box(Modifier.fillMaxWidth()) {
    OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth(), enabled = enabled) { Text("$selected  ▾") }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.heightIn(max = 390.dp)) {
      options.forEach { (id, title) ->
        DropdownMenuItem(text = { Text((if (selected == id) "✓  " else "") + title) },
            onClick = { pick(id); expanded = false })
      }
    }
  }
}

@Composable
private fun TriggerSettings(state: UiState, actions: ScreenActions) {
  @Composable fun entry(trigger: Trigger, on: Boolean, help: Int, change: (Boolean) -> Unit) {
    Toggle(trigger.text(), on, !state.locked, change)
    Hint(help)
    val status = state.triggers[trigger]
    if (on && state.standby && status != null) TriggerLine(status)
  }
  Panel(stringResource(R.string.section_triggers)) {
    Hint(R.string.triggers_help)
    entry(Trigger.TAP, state.touchControl, R.string.trigger_tap_help, Engine::setTouchControl)
    entry(Trigger.MEDIA, state.mediaControl, R.string.trigger_media_help, Engine::setMediaControl)
    HorizontalDivider()
    entry(Trigger.MUSIC, state.musicControl, R.string.trigger_music_help, Engine::setMusicControl)
    if (state.musicControl) {
      Status(state.mediaAccess, R.string.music_access)
      if (!state.mediaAccess) OutlinedButton(onClick = actions.notificationAccess) { Text(stringResource(R.string.music_access_do)) }
      OutlinedTextField(value = state.triggerPackage, onValueChange = Engine::setTriggerPackage,
          enabled = !state.locked, singleLine = true, modifier = Modifier.fillMaxWidth(),
          label = { Text(stringResource(R.string.music_package)) })
    }
    entry(Trigger.CAPTURE, state.captureControl, R.string.trigger_capture_help, Engine::setCaptureControl)
    entry(Trigger.VOICE, state.voiceControl, R.string.trigger_voice_help, Engine::setVoiceControl)
    if (state.voiceControl) Toggle(R.string.set_phone_standby, state.phoneStandby, !state.locked, Engine::setPhoneStandby)
  }
}

@Composable
private fun SignalSettings(state: UiState) {
  Panel(stringResource(R.string.section_voice)) {
    Toggle(R.string.set_sound_signs, state.soundSigns, true, Engine::setSoundSigns)
    Toggle(R.string.set_voice_signs, state.voiceSigns, true, Engine::setVoiceSigns)
    Toggle(R.string.set_phone_speaker, state.phoneSpeaker, true, Engine::setPhoneSpeaker)
    Hint(R.string.set_phone_speaker_help)
    Toggle(R.string.set_glasses_mic, state.glassesMic, !state.locked, Engine::setGlassesMic)
    Hint(R.string.set_glasses_mic_help)
    Text(stringResource(R.string.set_speech_rate, "%.2f".format(state.speechRate)))
    Slider(value = state.speechRate, onValueChange = Engine::setSpeechRate, valueRange = 0.5f..1.3f)
    OutlinedTextField(value = state.language, onValueChange = Engine::setLanguage, singleLine = true,
        enabled = !state.locked, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.set_language)) })
    if (!state.geminiLive) {
      Toggle(R.string.set_local_questions, state.localQuestions, !state.locked, Engine::setLocalQuestions)
      OutlinedTextField(value = state.wakeWord, onValueChange = Engine::setWakeWord, singleLine = true,
          enabled = !state.locked, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.set_wake_word)) })
    }
  }
}

@Composable
private fun CameraSettings(state: UiState) {
  Panel(stringResource(R.string.section_camera)) {
    Toggle(R.string.set_streaming, state.streaming, !state.locked, Engine::setStreaming)
    Hint(R.string.set_streaming_help)
    if (state.streaming) {
      if (state.liveMode) {
        Toggle(R.string.set_live, state.shareLive, !state.locked, Engine::setShareLive)
        Hint(R.string.set_live_help)
        if (state.shareLive) {
          Toggle(R.string.set_watch, state.watchVideo, !state.locked, Engine::setWatchVideo)
          Hint(R.string.set_watch_help)
        }
      }
    } else {
      Toggle(R.string.set_snapshot, state.quickSnapshot, !state.locked, Engine::setQuickSnapshot)
      Hint(R.string.set_snapshot_help)
      if (!state.quickSnapshot) Toggle(R.string.set_full_resolution, state.fullResolution, !state.locked, Engine::setFullResolution)
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReliabilitySettings(state: UiState, actions: ScreenActions) {
  Panel(stringResource(R.string.section_reliability)) {
    Text(stringResource(R.string.set_silence), style = MaterialTheme.typography.bodyMedium)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      listOf(0, 2, 3, 5, 10).forEach { minutes ->
        FilterChip(selected = state.silenceMinutes == minutes, onClick = { Engine.setSilenceMinutes(minutes) },
            label = { Text(if (minutes == 0) stringResource(R.string.silence_never) else stringResource(R.string.silence_minutes, minutes)) })
      }
    }
    Toggle(R.string.set_keep_awake, state.keepAwake, true, Engine::setKeepAwake)
    Hint(R.string.set_keep_awake_help)
    Toggle(R.string.set_compatibility, state.compatibility, !state.locked, Engine::setCompatibility)
    Hint(R.string.set_compatibility_help)
    Toggle(R.string.set_history, state.keepHistory, !state.locked, Engine::setKeepHistory)
    Hint(R.string.set_history_help)
    HorizontalDivider()
    Text(stringResource(R.string.phone_title), style = MaterialTheme.typography.titleMedium)
    Hint(R.string.phone_help)
    OutlinedButton(onClick = actions.autostartSettings, Modifier.fillMaxWidth()) { Text(stringResource(R.string.phone_autostart)) }
    OutlinedButton(onClick = actions.batterySettings, Modifier.fillMaxWidth()) { Text(stringResource(R.string.phone_battery)) }
  }
}

/** The running conversation in writing, for whoever helps the user. */
@Composable
private fun Conversation(state: UiState, actions: ScreenActions) {
  var draft by rememberSaveable { mutableStateOf("") }
  Panel(stringResource(R.string.section_conversation)) {
    Button(onClick = { if (state.running) Engine.press(Trigger.BUTTON, want = false) else actions.talk() },
        enabled = state.testing == null, modifier = Modifier.fillMaxWidth()) {
      Text(stringResource(if (state.running) R.string.action_stop else R.string.action_talk))
    }
    if (state.running && !state.geminiLive) {
      val listening = state.phase == Phase.LISTENING
      OutlinedTextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.fillMaxWidth(),
          label = { Text(stringResource(R.string.type_question)) }, enabled = listening, maxLines = 3)
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { Engine.submit(draft, false); draft = "" }, modifier = Modifier.weight(1f),
            enabled = listening && draft.isNotBlank()) { Text(stringResource(R.string.ask)) }
        OutlinedButton(onClick = { Engine.submit(draft, true); draft = "" }, modifier = Modifier.weight(1.4f),
            enabled = listening) { Text(stringResource(R.string.ask_photo)) }
      }
    }
    if (state.speechHint.isNotBlank()) Text(state.speechHint, style = MaterialTheme.typography.bodySmall)
    if (state.partial.isNotBlank()) Text("… ${state.partial}")
    if (state.question.isNotBlank()) Text(stringResource(R.string.you_said, state.question))
    if (state.answer.isNotBlank()) Text(stringResource(R.string.it_said, state.answer))
    state.frame?.let {
      Image(it.asImageBitmap(), contentDescription = stringResource(R.string.image_shared),
          modifier = Modifier.fillMaxWidth().heightIn(max = 250.dp), contentScale = ContentScale.Fit)
    }
    if (state.historyCount > 0) TextButton(onClick = Engine::clearHistory, enabled = !state.locked) {
      Text(stringResource(R.string.clear_history, state.historyCount))
    }
  }
}

@Composable
fun Panel(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
  Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      if (title != null) Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.SemiBold)
      content()
    }
  }
}

@Composable
fun Hint(text: Int) {
  Text(stringResource(text), style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun TriggerLine(status: TriggerStatus) {
  val why = status.why?.let { " · " + stringResource(it.text()) }.orEmpty()
  Text(stringResource(status.availability.text()) + why, style = MaterialTheme.typography.bodySmall,
      color = when (status.availability) {
        Availability.OPERATIONAL -> MaterialTheme.colorScheme.primary
        Availability.UNAVAILABLE -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.secondary
      })
}

@Composable
private fun Status(ok: Boolean, text: Int) {
  Text((if (ok) "✓  " else "○  ") + stringResource(text), style = MaterialTheme.typography.bodyMedium,
      color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Toggle(title: Int, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
  Row(Modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = change)
      .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(stringResource(title), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    Switch(checked = checked, onCheckedChange = null, enabled = enabled)
  }
}
