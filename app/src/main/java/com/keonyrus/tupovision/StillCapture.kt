package com.keonyrus.tupovision

import com.meta.wearable.dat.camera.addCamera
import com.meta.wearable.dat.camera.removeCamera
import com.meta.wearable.dat.camera.photo.types.PhotoQuality
import com.meta.wearable.dat.camera.photo.types.PhotoResolution
import com.meta.wearable.dat.camera.photo.types.PhotoState
import com.meta.wearable.dat.core.session.DeviceSession
import com.meta.wearable.dat.core.session.DeviceSessionState
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Exactly one standalone still per explicit request using the official DAT Photo API.
 * No Stream instance, video subscription, cached frame, automatic retry or video fallback.
 * Device camera permission, capture indication and all firmware privacy checks remain intact.
 */
object StillCapture {
  suspend fun take(session: DeviceSession): ByteArray {
    check(session.state.value == DeviceSessionState.STARTED) { "Glasses are not ready" }
    val camera = session.addCamera().getOrNull()
        ?: error("Camera unavailable. Check camera permission and firmware.")
    try {
      val photo = camera.photo
      try {
        return withTimeoutOrNull(35_000L) {
          coroutineScope {
            // Subscribe before requesting a capture; do not consume an older image.
            val image = async(start = CoroutineStart.UNDISPATCHED) { photo.photoStream.first() }
            val failure = async(start = CoroutineStart.UNDISPATCHED) { photo.errors.first() }
            try {
              val ready = async(start = CoroutineStart.UNDISPATCHED) {
                photo.state.first { it == PhotoState.STARTED }
              }
              try {
                select<Unit> {
                  ready.onAwait { }
                  failure.onAwait { error("Camera setup: $it") }
                }
              } finally {
                ready.cancel()
              }
              photo.capturePhoto(PhotoResolution.FULL, PhotoQuality.HIGH)
              select<ByteArray> {
                image.onAwait { it.imageData }
                failure.onAwait { error("Camera capture: $it") }
              }
            } finally {
              image.cancel()
              failure.cancel()
            }
          }
        } ?: error("Photo capture timed out")
      } finally {
        runCatching { photo.stop() }
      }
    } finally {
      runCatching { camera.stop() }
      runCatching { session.removeCamera() }
    }
  }
}
