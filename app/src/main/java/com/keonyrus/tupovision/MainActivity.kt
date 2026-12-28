package com.keonyrus.tupovision

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.types.Permission
import com.meta.wearable.dat.core.types.PermissionStatus
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val DarkPalette = darkColorScheme(primary = Color(0xFFB7DCD3), onPrimary = Color(0xFF092C27),
    background = Color(0xFF101817), surface = Color(0xFF192522), surfaceVariant = Color(0xFF263631),
    secondary = Color(0xFFCCD5F7), onSurface = Color(0xFFE6F0EC))
private val LightPalette = lightColorScheme(primary = Color(0xFF17695B), onPrimary = Color.White,
    background = Color(0xFFF4F7F5), surface = Color(0xFFFFFFFF), surfaceVariant = Color(0xFFE2ECE7),
    secondary = Color(0xFF435C9B), onSurface = Color(0xFF14251E))

class MainActivity : ComponentActivity() {

  private val androidPermissions =
      registerForActivityResult(RequestMultiplePermissions()) { Engine.refreshEnvironment() }

  // Camera access on the glasses is granted in the Meta AI app, which this launcher opens.
  private val permissionMutex = Mutex()
  private var permissionContinuation: CancellableContinuation<PermissionStatus>? = null
  private val wearablesPermission =
      registerForActivityResult(Wearables.RequestPermissionContract()) { result ->
        val status = result.getOrDefault(PermissionStatus.Denied)
        permissionContinuation?.resume(status)
        permissionContinuation = null
      }

  private suspend fun requestWearablesPermission(permission: Permission): PermissionStatus =
      permissionMutex.withLock {
        suspendCancellableCoroutine { continuation ->
          permissionContinuation = continuation
          continuation.invokeOnCancellation { permissionContinuation = null }
          wearablesPermission.launch(permission)
        }
      }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      val state by Engine.state.collectAsStateWithLifecycle()
      MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkPalette else LightPalette) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          Screen(
              state = state,
              onGrantPermissions = ::requestAndroidPermissions,
              onInstallMetaAi = ::openMetaAiInStore,
              onRegister = { Engine.register(this) },
              onUnregister = { Engine.unregister(this) },
              onSignIn = { Engine.signIn(this) },
              onStart = { Engine.start(::requestWearablesPermission) },
              onCopyLog = ::copyLog,
              onNotificationAccess = ::openNotificationAccess,
          )
        }
      }
    }
  }

  override fun onResume() {
    super.onResume()
    Engine.refreshEnvironment()
  }

  private fun requestAndroidPermissions() {
    val wanted = ArrayList<String>()
    wanted.addAll(Engine.REQUIRED_PERMISSIONS)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      wanted.add(Manifest.permission.POST_NOTIFICATIONS)
    }
    androidPermissions.launch(wanted.toTypedArray())
  }

  private fun openMetaAiInStore() {
    val page = "details?id=com.facebook.stella"
    try {
      startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://$page")))
    } catch (e: Exception) {
      startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/$page")))
    }
  }

  private fun openNotificationAccess() {
    runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
  }

  private fun copyLog() {
    val clipboard = getSystemService(ClipboardManager::class.java)
    clipboard.setPrimaryClip(ClipData.newPlainText("Meta Vision log", Engine.logText()))
  }
}

@Composable
private fun Screen(
    state: UiState,
    onGrantPermissions: () -> Unit,
    onInstallMetaAi: () -> Unit,
    onRegister: () -> Unit,
    onUnregister: () -> Unit,
    onSignIn: () -> Unit,
    onStart: () -> Unit,
    onCopyLog: () -> Unit,
    onNotificationAccess: () -> Unit,
) {
  var settings by rememberSaveable { mutableStateOf(false) }
  val accountReady = if (state.liveMode) state.geminiKeySet else state.signedIn
  val connected = state.permissionsGranted && state.metaInstalled && state.registered && state.hasActiveDevice
  val ready = connected && accountReady
  Column(
      Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 18.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
      Column(Modifier.weight(1f)) {
        Text("Meta Vision", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(if (connected) "Glasses connected" else "Connect your glasses",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      OutlinedButton(onClick = { settings = !settings }) { Text(if (settings) "Home" else "Settings") }
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
      state.error?.let { error ->
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
          Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(error, color = MaterialTheme.colorScheme.onErrorContainer)
            TextButton(onClick = Engine::clearError) { Text("Dismiss") }
          }
        }
      }
      if (settings) {
        Devices(state, onGrantPermissions, onInstallMetaAi, onRegister, onUnregister)
        Provider(state, onSignIn)
        Preferences(state, onCopyLog, onNotificationAccess)
      } else {
        Conversation(state, ready, onStart, onSettings = { settings = true })
        if (!ready && !state.running) {
          if (!connected) Devices(state, onGrantPermissions, onInstallMetaAi, onRegister, onUnregister)
          if (!accountReady) Provider(state, onSignIn)
        }
      }
      Box(Modifier.height(12.dp))
    }
  }
}

@Composable
private fun Conversation(state: UiState, ready: Boolean, onStart: () -> Unit, onSettings: () -> Unit) {
  var draft by rememberSaveable { mutableStateOf("") }
  Panel {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
      Text(if (state.liveMode) "Gemini" else "ChatGPT",
          style = MaterialTheme.typography.titleMedium)
      Text("Still photos only", style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary)
    }
    Text(state.phase.label, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
    Text(state.cameraStatus, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (state.running) Text(state.audioStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (state.phase == Phase.CAPTURING || state.phase == Phase.CONNECTING || state.phase == Phase.THINKING) {
      LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    Button(onClick = { if (state.running) Engine.stop() else onStart() },
        enabled = state.running || ready, modifier = Modifier.fillMaxWidth().height(54.dp)) {
      Text(if (state.running) "Stop conversation" else "Start conversation")
    }
    if (!ready && !state.running) {
      Text("Finish setup below to start.", style = MaterialTheme.typography.bodySmall)
    }
    if (state.running) {
      val listening = state.phase == Phase.LISTENING
      if (state.phase == Phase.REVIEWING || state.pendingTranscript.isNotBlank()) {
        Text("Check what I heard", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(value = state.pendingTranscript, onValueChange = Engine::editPendingTranscript,
            label = { Text("Recognized question") }, modifier = Modifier.fillMaxWidth(),
            enabled = state.phase == Phase.REVIEWING, maxLines = 4)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(onClick = Engine::retryPending, modifier = Modifier.weight(1f),
              enabled = state.phase == Phase.REVIEWING) { Text("Repeat") }
          Button(onClick = Engine::confirmPending, modifier = Modifier.weight(1f),
              enabled = state.phase == Phase.REVIEWING && state.pendingTranscript.isNotBlank()) { Text("Send") }
        }
        Text("Say “send” to confirm or “repeat” to try again.", style = MaterialTheme.typography.bodySmall)
      }
      OutlinedTextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.fillMaxWidth(),
          label = { Text("Type a question (optional)") }, enabled = listening, maxLines = 3)
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { Engine.submit(draft, false); draft = "" },
            modifier = Modifier.weight(1f), enabled = listening && draft.isNotBlank()) { Text("Ask") }
        Button(onClick = { Engine.submit(draft, true); draft = "" },
            modifier = Modifier.weight(1.6f), enabled = listening) { Text("Ask with photo") }
      }
      Text("Say “photo” by itself, or tap Ask with photo. Ordinary questions never activate the camera. The glasses’ capture indicator remains active.",
          style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      if (state.wakeWord.isNotBlank()) Text("Start ordinary voice questions with “${state.wakeWord}”.",
          style = MaterialTheme.typography.bodySmall)
    }
  }
  if (state.partial.isNotBlank() || state.question.isNotBlank() || state.answer.isNotBlank() || state.frame != null) {
    Panel {
      if (state.partial.isNotBlank()) {
        Text("Listening", style = MaterialTheme.typography.labelLarge)
        Text(state.partial)
      }
      if (state.question.isNotBlank()) {
        Text("You", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(state.question)
      }
      state.frame?.let {
        Text("Photo attached", style = MaterialTheme.typography.labelMedium)
        Image(it.asImageBitmap(), contentDescription = "The requested still photo",
            modifier = Modifier.fillMaxWidth().heightIn(max = 250.dp), contentScale = ContentScale.Fit)
      }
      if (state.answer.isNotBlank()) {
        HorizontalDivider()
        Text(if (state.liveMode) "Gemini" else "ChatGPT", style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary)
        Text(state.answer, style = MaterialTheme.typography.bodyLarge)
      }
    }
  }
}

@Composable
private fun Devices(state: UiState, grant: () -> Unit, install: () -> Unit, link: () -> Unit, unlink: () -> Unit) {
  var help by rememberSaveable { mutableStateOf(false) }
  Panel("Glasses") {
    Status(state.permissionsGranted, "Nearby devices & microphone")
    if (!state.permissionsGranted) OutlinedButton(onClick = grant) { Text("Grant permissions") }
    Status(state.metaInstalled, "Meta AI installed")
    if (!state.metaInstalled) OutlinedButton(onClick = install) { Text("Get Meta AI") }
    Status(state.registered, "Glasses linked")
    if (!state.registered) Button(onClick = link, enabled = state.permissionsGranted && state.metaInstalled) { Text("Connect glasses") }
    else {
      Status(state.hasActiveDevice, if (state.hasActiveDevice) "Ready to use" else "Put on your glasses and check Bluetooth")
      TextButton(onClick = unlink, enabled = !state.running) { Text("Unlink") }
    }
    TextButton(onClick = { help = !help }) { Text(if (help) "Hide connection help" else "Connection help") }
    if (help) Text("In Meta AI, open Settings → App info. Enable Developer Mode by tapping App version five times, and install Device Access Toolkit if offered. Then return here to link. Camera permission is requested at start.",
        style = MaterialTheme.typography.bodySmall)
  }
}

@Composable
private fun Provider(state: UiState, onSignIn: () -> Unit) {
  Panel("Assistant") {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      FilterChip(selected = !state.liveMode, onClick = { Engine.setLiveMode(false) }, enabled = !state.running,
          label = { Text("ChatGPT") }, modifier = Modifier.weight(1f))
      FilterChip(selected = state.liveMode, onClick = { Engine.setLiveMode(true) }, enabled = !state.running,
          label = { Text("Gemini") }, modifier = Modifier.weight(1f))
    }
    if (state.liveMode) {
      Status(state.geminiKeySet, if (state.geminiKeySet) "API key saved" else "Gemini API key required")
      if (state.geminiKeySet) {
        TextButton(onClick = { Engine.clearGeminiKey() }, enabled = !state.running) { Text("Remove key") }
      } else {
        var key by remember { mutableStateOf("") }
        OutlinedTextField(value = key, onValueChange = { key = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), label = { Text("Gemini API key") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation())
        Button(onClick = { Engine.setGeminiKey(key); key = "" }, enabled = key.isNotBlank()) { Text("Save key") }
      }
      OutlinedTextField(value = state.geminiModel, onValueChange = Engine::setGeminiModel,
          label = { Text("Gemini model") }, singleLine = true, enabled = !state.running,
          modifier = Modifier.fillMaxWidth())
      Text("Uses your Google AI Studio API key. Each turn sends text and, only if requested, one still image.",
          style = MaterialTheme.typography.bodySmall)
    } else {
      Status(state.signedIn, if (state.signedIn) "ChatGPT plan connected" else "Connect your ChatGPT plan")
      if (!state.signedIn) {
        Button(onClick = onSignIn, enabled = !state.loginInProgress) { Text(if (state.loginInProgress) "Signing in…" else "Continue with ChatGPT") }
      } else {
        var modelMenu by remember { mutableStateOf(false) }
        Box {
          OutlinedButton(onClick = { modelMenu = true }, enabled = !state.running) { Text(state.model) }
          DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
            state.models.forEach { id ->
              DropdownMenuItem(text = { Text(id) }, onClick = { Engine.setModel(id); modelMenu = false })
            }
          }
        }
        TextButton(onClick = { Engine.signOut() }, enabled = !state.running) { Text("Sign out") }
      }
      Text("Requests use your eligible ChatGPT plan limits.", style = MaterialTheme.typography.bodySmall)
    }
  }
}

@Composable
private fun Preferences(state: UiState, copyLog: () -> Unit, notificationAccess: () -> Unit) {
  var advanced by rememberSaveable { mutableStateOf(false) }
  var diagnostics by rememberSaveable { mutableStateOf(false) }
  Panel("Voice & speech") {
    Toggle("Glasses microphone", state.glassesMic, !state.running, Engine::setGlassesMic)
    Text("If Bluetooth speech is inaccurate, turn this off to try your phone microphone.", style = MaterialTheme.typography.bodySmall)
    Toggle("Confirm voice questions before sending", state.reviewVoice, !state.running, Engine::setReviewVoice)
    Text("Uncertain transcripts still require confirmation. The exact command “photo” requests one still directly.", style = MaterialTheme.typography.bodySmall)
    Text("Speech speed: ${"%.2f".format(state.speechRate)}×", style = MaterialTheme.typography.bodyMedium)
    Slider(value = state.speechRate, onValueChange = Engine::setSpeechRate, valueRange = 0.5f..1.3f)
    OutlinedTextField(value = state.language, onValueChange = Engine::setLanguage, singleLine = true,
        enabled = !state.running, modifier = Modifier.fillMaxWidth(), label = { Text("Language (e.g. en-IN)") })
    OutlinedTextField(value = state.wakeWord, onValueChange = Engine::setWakeWord, singleLine = true,
        modifier = Modifier.fillMaxWidth(), label = { Text("Optional voice wake word") })
  }
  Panel("Camera") {
    Toggle("Full-resolution photos (slower)", state.fullResolution, !state.running, Engine::setFullResolution)
    Text("Standard resolution is the default for faster transfers. Both options capture a single still.", style = MaterialTheme.typography.bodySmall)
  }
  Panel("Advanced") {
    TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "Hide advanced options" else "Show advanced options") }
    if (advanced) {
      Toggle("Standby gesture (experimental)", state.standby, true, Engine::setStandby)
      if (!state.mediaAccess) OutlinedButton(onClick = notificationAccess) { Text("Allow notification access") }
      OutlinedTextField(value = state.triggerPackage, onValueChange = Engine::setTriggerPackage,
          enabled = !state.standby, singleLine = true, modifier = Modifier.fillMaxWidth(),
          label = { Text("Standby music app") })
      Text("Optional: starts/stops the voice conversation using your existing music gesture. It never starts the camera.",
          style = MaterialTheme.typography.bodySmall)
    }
    HorizontalDivider()
    TextButton(onClick = { diagnostics = !diagnostics }) { Text(if (diagnostics) "Hide diagnostics" else "Show diagnostics") }
    if (diagnostics) {
      Text("Session: ${state.sessionState}")
      TextButton(onClick = copyLog) { Text("Copy log") }
      Text(state.log.takeLast(40).joinToString("\n"), fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp)
    }
    Text("Independent open-source fork. Android 12+; standalone still capture requires compatible glasses firmware.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

@Composable
private fun Panel(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
  Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
  ) {
    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      if (title != null) Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
      content()
    }
  }
}

@Composable
private fun Status(ok: Boolean, text: String) {
  Text((if (ok) "✓  " else "○  ") + text, color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
      style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Toggle(title: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    Switch(checked = checked, onCheckedChange = change, enabled = enabled)
  }
}
