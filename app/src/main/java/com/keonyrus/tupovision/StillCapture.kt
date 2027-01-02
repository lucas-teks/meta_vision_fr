package com.keonyrus.tupovision

import com.meta.wearable.dat.camera.addCamera
import com.meta.wearable.dat.camera.removeCamera
import com.meta.wearable.dat.camera.photo.types.PhotoQuality
import com.meta.wearable.dat.camera.photo.types.PhotoResolution
import com.meta.wearable.dat.camera.photo.types.PhotoState
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.selectors.DeviceSelector
import com.meta.wearable.dat.core.session.DeviceSessionState
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One explicit still request through Meta's official standalone Photo API.
 * A camera session is separate from Bluetooth call audio, and always cleaned up.
 * Setup timeouts may retry once BEFORE a capture is requested. Never retry a submitted
 * capture, never collect video frames, and never change permissions or device safeguards.
 */
object StillCapture {
  private val lock = Mutex()
  private class SetupTimeout(message: String) : IllegalStateException(message)

  suspend fun take(selector: DeviceSelector, fullResolution: Boolean, status: (String) -> Unit): ByteArray =
      lock.withLock {
        try {
          once(selector, fullResolution, status)
        } catch (_: SetupTimeout) {
          status("Reconnecting camera (one setup retry)")
          delay(1500)
          once(selector, fullResolution, status)
        }
      }

  private suspend fun once(selector: DeviceSelector, fullResolution: Boolean, status: (String) -> Unit): ByteArray {
    status("Connecting to glasses camera")
    val session = Wearables.createSession(selector).getOrNull()
        ?: error("Glasses camera session unavailable. Check connection and permission.")
    try {
      return coroutineScope {
        val sessionError = async(start = CoroutineStart.UNDISPATCHED) { session.errors.first() }
        val connected = async(start = CoroutineStart.UNDISPATCHED) {
          session.state.first { it == DeviceSessionState.STARTED }
        }
        try {
          session.start()
          withTimeoutOrNull(15_000L) {
            select<Unit> {
              connected.onAwait { }
              sessionError.onAwait { error("Camera connection: ${it.description}") }
            }
          } ?: throw SetupTimeout("Glasses camera connection timed out")
          status("Preparing still camera")
          val camera = session.addCamera().getOrNull()
              ?: error("Still camera unavailable. Check the glasses' camera permission and firmware.")
          try {
            val photo = camera.photo
            try {
              val photoError = async(start = CoroutineStart.UNDISPATCHED) { photo.errors.first() }
              val ready = async(start = CoroutineStart.UNDISPATCHED) {
                photo.state.first { it == PhotoState.STARTED }
              }
              val image = async(start = CoroutineStart.UNDISPATCHED) { photo.photoStream.first() }
              try {
                withTimeoutOrNull(15_000L) {
                  select<Unit> {
                    ready.onAwait { }
                    photoError.onAwait { error("Still camera setup: $it") }
                    sessionError.onAwait { error("Camera connection: ${it.description}") }
                  }
                } ?: throw SetupTimeout("Still camera did not become ready")
                status("Taking one photo")
                withTimeoutOrNull(15_000L) {
                  photo.capturePhoto(
                      if (fullResolution) PhotoResolution.FULL else PhotoResolution.MEDIUM,
                      PhotoQuality.HIGH,
                  )
                  status("Waiting for still photo")
                  select<ByteArray> {
                    image.onAwait { it.imageData }
                    photoError.onAwait { error("Photo refusée par les lunettes ($it). Essayez le réglage « Photo par courte vidéo »") }
                    sessionError.onAwait { error("Camera connection: ${it.description}") }
                  }
                } ?: error("Aucune photo reçue. Essayez le réglage « Photo par courte vidéo »")
              } finally {
                ready.cancel()
                image.cancel()
                photoError.cancel()
              }
            } finally {
              withContext(NonCancellable) { runCatching { withTimeoutOrNull(1000L) { photo.stop() } } }
            }
          } finally {
            withContext(NonCancellable) { runCatching { withTimeoutOrNull(1000L) { camera.stop() } } }
            withContext(NonCancellable) { runCatching { withTimeoutOrNull(1000L) { session.removeCamera() } } }
          }
        } finally {
          connected.cancel()
          sessionError.cancel()
        }
      }
    } finally {
      withContext(NonCancellable) {
        withContext(NonCancellable) { runCatching { withTimeoutOrNull(1000L) { session.stop() } } }
        withTimeoutOrNull(3000) { session.state.first { it == DeviceSessionState.STOPPED } }
      }
    }
  }
}
