package com.keonyrus.tupovision

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class SnapshotTest {
  @Test fun firstFrameOnlyAndClosedBeforeReturn() = runBlocking {
    var closed = false
    val result = snapshotOnce { deliver ->
      try {
        deliver(byteArrayOf(1))
        deliver(byteArrayOf(2))
        awaitCancellation()
      } finally {
        withContext(NonCancellable) { yield(); closed = true }
      }
    }
    assertTrue(closed)
    assertArrayEquals(byteArrayOf(1), result)
  }

  @Test fun timeoutReleasesSourceAndAllowsNextRequest() = runBlocking {
    var closed = false
    val failure = runCatching {
      snapshotOnce(150) {
        try { awaitCancellation() } finally { closed = true }
      }
    }.exceptionOrNull()
    assertTrue(closed)
    assertTrue(failure?.message.orEmpty().contains("timed out"))
    assertArrayEquals(byteArrayOf(3), snapshotOnce { it(byteArrayOf(3)) })
  }

  @Test fun noImageOrDisconnectFails() = runBlocking {
    assertTrue(runCatching { snapshotOnce { } }.isFailure)
    assertTrue(runCatching { snapshotOnce { it(byteArrayOf()) } }.isFailure)
    assertEquals("disconnect", runCatching { snapshotOnce { error("disconnect") } }.exceptionOrNull()?.message)
  }

  @Test fun stoppingCancelsWithoutDelivering() = runBlocking {
    val opened = CompletableDeferred<Unit>()
    var closed = false
    val job = launch {
      snapshotOnce {
        opened.complete(Unit)
        try { awaitCancellation() } finally { closed = true }
      }
      fail("Unexpected image")
    }
    opened.await()
    job.cancelAndJoin()
    assertTrue(closed)
  }
}
