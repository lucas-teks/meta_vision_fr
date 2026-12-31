package com.keonyrus.tupovision

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// One fresh source per request. Structured concurrency joins camera cleanup before returning.
internal suspend fun snapshotOnce(
    timeoutMs: Long = 12_000L,
    open: suspend ((ByteArray) -> Unit) -> Unit,
): ByteArray = withTimeoutOrNull(timeoutMs) {
  coroutineScope {
    val result = CompletableDeferred<ByteArray>()
    val owner = launch {
      open { jpeg ->
        check(jpeg.isNotEmpty()) { "Empty snapshot" }
        result.complete(jpeg)
      }
      check(result.isCompleted) { "Camera closed without an image" }
    }
    try {
      result.await()
    } finally {
      owner.cancel()
    }
  }
} ?: error("Snapshot timed out. Check the glasses connection and try again.")
