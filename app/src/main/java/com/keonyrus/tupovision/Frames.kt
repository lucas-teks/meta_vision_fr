package com.keonyrus.tupovision

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Converts a single standalone photo to a bounded, upright JPEG; never receives video. */
object Frames {
  private const val MAX_SIDE = 2000
  private const val JPEG_QUALITY = 90

  fun photoToJpeg(bytes: ByteArray): ByteArray? {
    if (bytes.isEmpty()) return null
    var decoded: Bitmap? = null
    var upright: Bitmap? = null
    var resized: Bitmap? = null
    try {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
      if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
      var sample = 1
      while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
      val original = BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
          BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
      decoded = original
      val orientation = runCatching {
        ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
          ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
      }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
      val matrix = Matrix()
      when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
      }
      val oriented = if (matrix.isIdentity) original else Bitmap.createBitmap(
          original, 0, 0, original.width, original.height, matrix, true)
      upright = oriented
      val ratio = MAX_SIDE.toFloat() / maxOf(oriented.width, oriented.height)
      val finalBitmap = if (ratio < 1f) Bitmap.createScaledBitmap(oriented,
          (oriented.width * ratio).toInt().coerceAtLeast(1),
          (oriented.height * ratio).toInt().coerceAtLeast(1), true) else oriented
      resized = finalBitmap
      val output = ByteArrayOutputStream()
      if (!finalBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)) return null
      return output.toByteArray()
    } catch (_: Exception) {
      return null
    } catch (_: OutOfMemoryError) {
      return null
    } finally {
      if (resized !== upright) resized?.recycle()
      if (upright !== decoded) upright?.recycle()
      decoded?.recycle()
    }
  }

  fun preview(jpeg: ByteArray): Bitmap? = try {
    BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size,
        BitmapFactory.Options().apply { inSampleSize = 3 })
  } catch (_: Exception) { null }
}
