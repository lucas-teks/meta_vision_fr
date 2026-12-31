package com.keonyrus.tupovision

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.SystemClock
import com.meta.wearable.dat.camera.Stream
import com.meta.wearable.dat.camera.addCamera
import com.meta.wearable.dat.camera.removeCamera
import com.meta.wearable.dat.camera.types.PhotoData
import com.meta.wearable.dat.camera.types.StreamConfiguration
import com.meta.wearable.dat.camera.types.StreamState
import com.meta.wearable.dat.camera.types.VideoFrame
import com.meta.wearable.dat.camera.types.VideoQuality
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.selectors.DeviceSelector
import com.meta.wearable.dat.core.session.DeviceSession
import com.meta.wearable.dat.core.session.DeviceSessionState
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One owner and one frame buffer per opt-in stream. No frames survive a new session. */
class VideoFeed {
  private val frames = VideoFrames()
  private var stream: Stream? = null
  val count: Long get() = frames.count
  val info: String get() = frames.info

  fun currentJpeg(quality: Int = 85): ByteArray? = frames.latestJpeg(quality)

  suspend fun frameForQuestion(): ByteArray = withContext(Dispatchers.Default) {
    // Allow a brief gap in transmission. Do not substitute an earlier session's preview.
    repeat(12) {
      currentJpeg()?.let { return@withContext it }
      delay(150)
    }
    error("No fresh video frame. Check the glasses connection.")
  }

  suspend fun snapshot(selector: DeviceSelector, status: (String) -> Unit): ByteArray =
      snapshotOnce { deliver ->
        this@VideoFeed.run(selector, status, onPaused = { error("Camera paused on the glasses") },
            controls = {}, ready = {
              delay(350) // Let exposure settle after the first valid frame.
              deliver(frameForQuestion())
            })
      }

  suspend fun takePhoto(): ByteArray {
    val video = stream ?: error("Video is not ready")
    val picture = withTimeoutOrNull(15_000L) {
      video.capturePhoto().getOrNull() ?: error("Glasses could not take an in-stream photo")
    } ?: error("In-stream photo timed out")
    return withContext(Dispatchers.Default) {
      when (picture) {
        is PhotoData.Bitmap -> ByteArrayOutputStream().use { out ->
          check(picture.bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)) { "JPEG conversion failed" }
          out.toByteArray()
        }
        is PhotoData.HEIC -> {
          val buffer = picture.data.duplicate().apply { rewind() }
          val bytes = ByteArray(buffer.remaining())
          buffer.get(bytes)
          Frames.photoToJpeg(bytes) ?: error("Could not decode the in-stream photo")
        }
      }
    }
  }

  suspend fun run(
      selector: DeviceSelector,
      status: (String) -> Unit,
      onPaused: () -> Unit,
      controls: suspend (DeviceSession) -> Unit,
      ready: suspend () -> Unit,
  ) {
    val session = Wearables.createSession(selector).getOrNull()
        ?: error("Could not open a glasses session")
    try {
      coroutineScope {
        launch(start = CoroutineStart.UNDISPATCHED) {
          session.errors.collect { error("Glasses connection: ${it.description}") }
        }
        session.start()
        withTimeoutOrNull(15_000L) { session.state.first { it == DeviceSessionState.STARTED } }
            ?: error("Glasses did not connect in time")
        launch(start = CoroutineStart.UNDISPATCHED) {
          session.state.collect {
            if (it == DeviceSessionState.PAUSED) onPaused()
            if (it == DeviceSessionState.STOPPED)
              error("Glasses session interrupted. Restart the conversation to resume.")
          }
        }
        val camera = session.addCamera(StreamConfiguration(videoQuality = VideoQuality.HIGH, frameRate = 7))
            .getOrNull() ?: error("Camera unavailable. Check Meta AI camera permission.")
        try {
          coroutineScope {
            val video = camera.stream
            stream = video
            launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
              video.videoStream.collect { frame -> frames.offer(frame) }
            }
            launch(start = CoroutineStart.UNDISPATCHED) {
              video.errorStream.collect { issue ->
                if (issue.toString().contains("CRITICAL")) error(issue.description)
                Engine.log("Video: ${issue.description}")
              }
            }
            launch(start = CoroutineStart.UNDISPATCHED) {
              var started = false
              video.state.collect { state ->
                when (state) {
                  StreamState.STREAMING -> started = true
                  StreamState.PAUSED -> onPaused()
                  StreamState.CLOSED -> error("Video closed. Check the glasses connection.")
                  StreamState.STOPPED -> if (started) error("Video stopped on the glasses.")
                  else -> Unit
                }
              }
            }
            video.start().onFailure { issue, _ -> error(issue.description) }
            status("Waiting for video")
            withTimeoutOrNull(18_000L) {
              video.state.first { it == StreamState.STREAMING }
              while (count == 0L) delay(80)
              true
            } ?: error("No video from the glasses. Check the connection and try again.")
            status("Video streaming")
            launch { controls(session) }
            ready()
            awaitCancellation()
          }
        } finally {
          stream = null
          frames.reset()
          withContext(NonCancellable) {
            runCatching { withTimeoutOrNull(1000L) { camera.stop() } }
            runCatching { withTimeoutOrNull(1000L) { session.removeCamera() } }
          }
        }
      }
    } finally {
      withContext(NonCancellable) {
        runCatching { withTimeoutOrNull(1000L) { session.stop() } }
        withTimeoutOrNull(3000L) { session.state.first { it == DeviceSessionState.STOPPED } }
      }
    }
  }
}

/** Adapted from the original glasses stream. Retains one recent I420 frame in RAM. */
private class VideoFrames {
  private val JPEG_QUALITY = 85
  private val lock = Any()
  private var data: ByteArray? = null
  private var lastFrameMs = 0L
  private var length = 0
  private var width = 0
  private var height = 0

  @Volatile
  var count: Long = 0
    private set

  @Volatile
  var info: String = "no frames yet"
    private set

  fun reset() {
    synchronized(lock) {
      data = null
      lastFrameMs = 0
      length = 0
      width = 0
      height = 0
    }
    count = 0
    info = "no frames yet"
  }

  /** Copies the frame out of the SDK's buffer, which is only valid during the callback. */
  fun offer(frame: VideoFrame) {
    if (frame.isCompressed) return
    val buffer = frame.buffer.duplicate()
    val size = buffer.remaining()
    if (size <= 0 || frame.width <= 0 || frame.height <= 0 ||
        frame.width % 2 != 0 || frame.height % 2 != 0 ||
        size.toLong() != frame.width.toLong() * frame.height * 3 / 2) return
    synchronized(lock) {
      var target = data
      if (target == null || target.size < size) {
        target = ByteArray(size)
        data = target
      }
      buffer.get(target, 0, size)
      lastFrameMs = SystemClock.elapsedRealtime()
      length = size
      width = frame.width
      height = frame.height
    }
    count += 1
    info = "${frame.width}x${frame.height}, $size bytes"
  }

  /**
   * The newest video frame as JPEG, or null when there is none or its layout is not the planar
   * YUV 4:2:0 this code understands. A frame expires after two seconds.
   */
  fun latestJpeg(quality: Int = JPEG_QUALITY): ByteArray? {
    var copy: ByteArray? = null
    var w = 0
    var h = 0
    synchronized(lock) {
      val source = data
      val evenSize = width > 0 && height > 0 && width % 2 == 0 && height % 2 == 0
      if (source != null && evenSize && length == width * height * 3 / 2 &&
          SystemClock.elapsedRealtime() - lastFrameMs <= 2000L) {
        w = width
        h = height
        copy = source.copyOf(length)
      }
    }
    val bytes = copy ?: return null
    return i420ToJpeg(bytes, w, h, quality)
  }

  private fun i420ToJpeg(i420: ByteArray, w: Int, h: Int, quality: Int): ByteArray? {
    val ySize = w * h
    val chromaSize = ySize / 4
    // YuvImage wants NV21: the Y plane, then V and U interleaved.
    val nv21 = ByteArray(ySize + 2 * chromaSize)
    System.arraycopy(i420, 0, nv21, 0, ySize)
    var out = ySize
    val uStart = ySize
    val vStart = ySize + chromaSize
    for (i in 0 until chromaSize) {
      nv21[out++] = i420[vStart + i]
      nv21[out++] = i420[uStart + i]
    }
    return try {
      val stream = ByteArrayOutputStream()
      if (YuvImage(nv21, ImageFormat.NV21, w, h, null)
          .compressToJpeg(Rect(0, 0, w, h), quality, stream)) stream.toByteArray() else null
    } catch (e: Exception) {
      null
    }
  }

}
