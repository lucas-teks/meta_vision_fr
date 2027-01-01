package com.keonyrus.tupovision

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.meta.wearable.dat.inputs.types.CapturePressType
import com.meta.wearable.dat.inputs.types.InputSource
import com.meta.wearable.dat.mockdevice.MockDeviceKit
import com.meta.wearable.dat.mockdevice.api.GlassesModel
import com.meta.wearable.dat.mockdevice.api.MockDeviceKitConfig
import com.meta.wearable.dat.mockdevice.api.MockGlasses
import com.meta.wearable.dat.mockdevice.api.camera.CameraFacing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Stands in for the glasses with Meta's MockDeviceKit: the phone camera is their camera, and a
 * Bluetooth headset, or the phone, is their microphone. Debug build only.
 */
object Simulation {
  const val ENABLED = true
  val PERMISSIONS: Array<String> = arrayOf(Manifest.permission.CAMERA)

  /** An automated test replaces Google with a local server. Never set by hand. */
  @Volatile var liveUrl: String? = null

  /** Names match the extras accepted by [SimulationReceiver]. */
  enum class Act(val label: String) {
    TAP("Double-tap"), CAPTURE("Bouton de capture"), SINGLE("Appui simple"), HOLD("Appui long"),
    FOLD("Plier (étui)"), UNFOLD("Déplier"), DOFF("Retirer"), DON("Mettre"),
    OFF("Éteindre"), ON("Allumer"), LOW("Batterie 10 %"), FULL("Batterie 90 %"),
  }

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private var glasses: MockGlasses? = null

  /** Slow on a cold start, so never on the main thread. */
  suspend fun prepare(context: Context) = withContext(Dispatchers.Default) {
    val kit = MockDeviceKit.getInstance(context.applicationContext)
    if (!kit.isEnabled) {
      kit.enable(MockDeviceKitConfig(initiallyRegistered = true, initialPermissionsGranted = true))
    }
    if (glasses == null) {
      val pair = kit.pairGlasses(GlassesModel.RAYBAN_META).getOrNull() ?: error("No simulated glasses")
      pair.powerOn()
      pair.unfold()
      pair.don()
      pair.setBatteryLevel(80)
      pair.services.camera.setCameraFeed(CameraFacing.BACK)
      glasses = pair
    }
  }

  fun serviceType(context: Context): Int =
      if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
          ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0

  fun act(act: Act, delayMs: Long = 0) {
    scope.launch {
      delay(delayMs)
      val pair = glasses ?: return@launch
      Journal.add(Ev.TEST, "simulation ${act.name}")
      runCatching {
        when (act) {
          Act.TAP -> pair.services.input.select(InputSource.CAPTOUCH)
          Act.CAPTURE -> pair.services.input.capture(CapturePressType.SHORT_PRESS)
          Act.SINGLE -> pair.services.captouch.tap()
          Act.HOLD -> pair.services.captouch.tapAndHold()
          Act.FOLD -> pair.fold()
          Act.UNFOLD -> pair.unfold()
          Act.DOFF -> pair.doff()
          Act.DON -> pair.don()
          Act.OFF -> pair.powerOff()
          Act.ON -> pair.powerOn()
          Act.LOW -> pair.setBatteryLevel(10)
          Act.FULL -> pair.setBatteryLevel(90)
        }
      }.onFailure { Engine.log("Simulation: ${it.message}") }
    }
  }

  @Composable fun Panel() {
    var later by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Text("Lunettes simulées : la caméra du téléphone remplace la leur. Le délai laisse le temps de " +
          "verrouiller l'écran.")
      OutlinedButton(onClick = { later = !later }) {
        Text(if (later) "Délai : 10 secondes" else "Délai : aucun")
      }
      Act.entries.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          pair.forEach { act ->
            OutlinedButton(onClick = { act(act, if (later) 10_000L else 0L) }, modifier = Modifier.weight(1f)) {
              Text(act.label)
            }
          }
        }
      }
    }
  }
}

/** Lets an automated test press the same buttons: am broadcast … --es act TAP */
class SimulationReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    intent.getStringExtra("live")?.let { Simulation.liveUrl = it }
    val name = intent.getStringExtra("act") ?: return
    Simulation.Act.entries.firstOrNull { it.name == name }?.let { Simulation.act(it) }
  }
}
