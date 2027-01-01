package com.keonyrus.tupovision

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.types.Permission
import com.meta.wearable.dat.core.types.PermissionStatus
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val DarkPalette = darkColorScheme(primary = Color(0xFF9CC4FF), onPrimary = Color(0xFF062A55),
    background = Color(0xFF0E1218), surface = Color(0xFF1A212B), surfaceVariant = Color(0xFF263140),
    secondary = Color(0xFFFFD54A), onSurface = Color(0xFFEEF2F7))
private val LightPalette = lightColorScheme(primary = Color(0xFF0B3D91), onPrimary = Color.White,
    background = Color(0xFFF3F5F9), surface = Color(0xFFFFFFFF), surfaceVariant = Color(0xFFE1E7F0),
    secondary = Color(0xFF7A5A00), onSurface = Color(0xFF10151C))

/** What the screens can ask that needs the activity. */
class ScreenActions(
    val grantPermissions: () -> Unit,
    val installMetaAi: () -> Unit,
    val link: () -> Unit,
    val unlink: () -> Unit,
    val signIn: () -> Unit,
    val arm: () -> Unit,
    val talk: () -> Unit,
    val notificationSettings: () -> Unit,
    val notificationAccess: () -> Unit,
    val batterySettings: () -> Unit,
    val autostartSettings: () -> Unit,
    val shareJournal: () -> Unit,
)

enum class Page { HOME, SETTINGS, DIAGNOSTICS }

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
    val actions = ScreenActions(
        grantPermissions = ::requestAndroidPermissions,
        installMetaAi = ::openMetaAiInStore,
        link = { Engine.register(this) },
        unlink = { Engine.unregister(this) },
        signIn = { Engine.signIn(this) },
        arm = { Engine.arm(::requestWearablesPermission) },
        talk = { Engine.press(Trigger.BUTTON, want = true, request = ::requestWearablesPermission) },
        notificationSettings = { open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) },
        notificationAccess = { open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
        batterySettings = ::openAppDetails,
        autostartSettings = ::openAutostart,
        shareJournal = ::shareJournal,
    )
    setContent {
      val state by Engine.state.collectAsStateWithLifecycle()
      var page by rememberSaveable { mutableStateOf(Page.HOME) }
      BackHandler(enabled = page != Page.HOME) {
        page = if (page == Page.DIAGNOSTICS) Page.SETTINGS else Page.HOME
      }
      MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkPalette else LightPalette) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          when {
            page == Page.DIAGNOSTICS -> DiagnosticsScreen(state, actions) { page = Page.SETTINGS }
            page == Page.SETTINGS -> SettingsScreen(state, actions, onDiagnostics = { page = Page.DIAGNOSTICS }) {
              page = Page.HOME
            }
            !state.setupDone -> SetupScreen(state, actions) { page = Page.SETTINGS }
            else -> HomeScreen(state, actions) { page = Page.SETTINGS }
          }
        }
      }
    }
  }

  override fun onResume() {
    super.onResume()
    Engine.onVisible()
  }

  override fun onPause() {
    Engine.onHidden()
    super.onPause()
  }

  private fun requestAndroidPermissions() {
    val wanted = ArrayList<String>()
    wanted.addAll(Engine.REQUIRED_PERMISSIONS)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      wanted.add(Manifest.permission.POST_NOTIFICATIONS)
    }
    androidPermissions.launch(wanted.toTypedArray())
  }

  private fun open(intent: Intent): Boolean = runCatching { startActivity(intent) }.isSuccess

  private fun openMetaAiInStore() {
    val page = "details?id=com.facebook.stella"
    open(Intent(Intent.ACTION_VIEW, Uri.parse("market://$page"))) ||
        open(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/$page")))
  }

  private fun openAppDetails() {
    open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
  }

  /** HyperOS keeps this list in its own security app. Elsewhere the app page is the nearest thing. */
  private fun openAutostart() {
    if (!open(Intent().setClassName("com.miui.securitycenter",
            "com.miui.permcenter.autostart.AutoStartManagementActivity"))) openAppDetails()
  }

  private fun shareJournal() {
    runCatching {
      val folder = File(cacheDir, "journal").apply { mkdirs() }
      folder.listFiles()?.forEach { it.delete() }
      val stamp = SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.ROOT).format(Date())
      val file = File(folder, "journal-assistant-$stamp.txt")
      file.writeText(diagnosticsText(this, Engine.state.value) + "\n\n" + Journal.read())
      val uri = FileProvider.getUriForFile(this, "$packageName.share", file)
      startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
          .putExtra(Intent.EXTRA_STREAM, uri)
          .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    }.onFailure { Engine.log("Could not share the journal: ${it.message}") }
  }
}
