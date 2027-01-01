package com.keonyrus.tupovision

import android.content.Context
import androidx.compose.runtime.Composable

/** The user's version contains no simulation at all. See src/debug for the real one. */
object Simulation {
  const val ENABLED = false
  val liveUrl: String? = null
  val PERMISSIONS: Array<String> = emptyArray()

  suspend fun prepare(context: Context) {}

  fun serviceType(context: Context): Int = 0

  @Composable fun Panel() {}
}
