package com.keonyrus.tupovision

import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.selectors.DeviceSelector
import com.meta.wearable.dat.core.session.DeviceSession
import com.meta.wearable.dat.core.session.DeviceSessionState
import com.meta.wearable.dat.inputs.addInputs
import com.meta.wearable.dat.inputs.removeInputs
import com.meta.wearable.dat.inputs.types.InputEvent
import com.meta.wearable.dat.inputs.types.InputSource
import com.meta.wearable.dat.inputs.types.InputsConfiguration
import com.meta.wearable.dat.inputs.types.InputsState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The input-only session never adds a camera. A running video uses its existing session instead. */
object TouchInput {
  const val UNAVAILABLE = "Direct touch unavailable"

  private class SessionEnded : IllegalStateException("Input session stopped")

  suspend fun standalone(selector: DeviceSelector, status: (String) -> Unit, select: () -> Unit) {
    repeat(3) { attempt ->
      try {
        inputSession(selector, status, select)
        return
      } catch (e: SessionEnded) {
        if (attempt == 2 || !Engine.state.value.hasActiveDevice) {
          status("$UNAVAILABLE · input session stopped")
          Engine.log("Touch session stopped · Android key fallback requested")
          return
        }
        Engine.log("Input session stopped · reopening controls, attempt ${attempt + 1}")
        status("Reconnecting touch controls…")
        delay(1200L * (attempt + 1))
      }
    }
  }

  private suspend fun inputSession(selector: DeviceSelector, status: (String) -> Unit, select: () -> Unit) {
    try {
      val session = Wearables.createSession(selector).getOrNull() ?: error("Cannot open controls")
      try {
        session.start()
        withTimeoutOrNull(12_000L) { session.state.first { it == DeviceSessionState.STARTED } }
            ?: error("Touch connection timed out")
        coroutineScope {
          val monitor = launch {
            val end = session.state.first { it == DeviceSessionState.STOPPED || it == DeviceSessionState.PAUSED }
            if (end == DeviceSessionState.STOPPED) throw SessionEnded()
            error("Glasses paused input")
          }
          try {
            attach(session, status, select)
          } finally {
            monitor.cancel()
          }
        }
      } finally {
        withContext(NonCancellable) {
          runCatching { session.stop() }
          withTimeoutOrNull(2500L) { session.state.first { it == DeviceSessionState.STOPPED } }
        }
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: SessionEnded) {
      throw e
    } catch (e: Exception) {
      Engine.log("Touch session: ${e.message}")
      status("$UNAVAILABLE · ${e.message?.take(100)}")
    }
  }

  // Meta may decline experimental Inputs. It must never abort the camera or the voice listener.
  suspend fun attach(session: DeviceSession, status: (String) -> Unit, select: () -> Unit) {
    repeat(2) { attempt ->
      var failure: String? = null
      observe(session, { if (it.startsWith(UNAVAILABLE)) failure = it else status(it) }, select)
      val reason = failure ?: return
      if (attempt == 1 || Regex("denied|unsupported|permission|not approved|not enabled", RegexOption.IGNORE_CASE).containsMatchIn(reason)) {
        status(reason)
        return
      }
      status("Retrying touch connection…")
      delay(1100)
    }
  }

  private suspend fun observe(session: DeviceSession, status: (String) -> Unit, select: () -> Unit) {
    try {
      var detail = "Meta did not grant touch input"
      val inputs = session.addInputs(InputsConfiguration(
          sources = setOf(InputSource.CAPTOUCH), consumeBack = false)).onFailure { issue, _ -> detail = issue.description }.getOrNull()
          ?: error(detail)
      try {
        coroutineScope {
          launch {
            inputs.errors.collect { issue ->
              if (issue != null) error(issue.description)
            }
          }
          launch {
            var wasActive = false
            inputs.state.collect { state ->
              if (state == InputsState.ACTIVE) {
                wasActive = true
                status("Double-tap ready")
              } else if (wasActive && state == InputsState.INACTIVE) error("Input disconnected")
            }
          }
          launch {
            delay(9000)
            if (inputs.state.value != InputsState.ACTIVE) error("Touch did not activate")
          }
          inputs.events.collect { event ->
            if (inputs.state.value == InputsState.ACTIVE &&
                event is InputEvent.Select && event.source == InputSource.CAPTOUCH) select()
          }
          error("Touch input ended")
        }
      } finally {
        withContext(NonCancellable) { runCatching { session.removeInputs() } }
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Engine.log("Touch input: ${e.message}")
      status("$UNAVAILABLE · ${e.message?.take(100)}")
    }
  }
}
