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
import com.meta.wearable.dat.inputs.types.InputsError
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
  enum class Link { WAITING, ACTIVE, FAILED }

  /** [noSession] is true when the glasses refused the session itself, not only the gestures. */
  data class Report(val link: Link, val why: Why? = null, val noSession: Boolean = false)

  private class Failure(val why: Why, message: String) : IllegalStateException(message)

  private val denial = Regex("denied|unsupported|permission|not approved|not enabled", RegexOption.IGNORE_CASE)

  /** Keeps trying for as long as the caller waits, with growing delays. [attempts] bounds it. */
  suspend fun standalone(selector: DeviceSelector, sources: Set<InputSource>, attempts: Int,
      report: (Report) -> Unit, pressed: (Trigger) -> Unit) {
    val backoff = Backoff(listOf(1_200, 3_000, 8_000, 15_000, 30_000, 60_000, 120_000, 300_000))
    report(Report(Link.WAITING))
    while (true) {
      val failure = try {
        inputSession(selector, sources, {
          if (it.link == Link.ACTIVE) backoff.reset()
          report(it)
        }, pressed)
        Failure(Why.NOT_ACTIVE, "Touch input ended")
      } catch (e: CancellationException) {
        throw e
      } catch (e: Failure) {
        e
      } catch (e: Exception) {
        Failure(Why.NOT_ACTIVE, e.message ?: e.javaClass.simpleName)
      }
      Journal.add(Ev.TRIGGER, "TAP ${failure.why} ${failure.message}")
      Engine.log("Touch input: ${failure.message}")
      report(Report(Link.FAILED, failure.why, failure.why == Why.NO_SESSION))
      // Meta refuses gestures for this app or these glasses: only a new connection can change that.
      if (failure.why == Why.DENIED || backoff.failures + 1 >= attempts) return
      delay(backoff.next())
    }
  }

  private suspend fun inputSession(selector: DeviceSelector, sources: Set<InputSource>,
      report: (Report) -> Unit, pressed: (Trigger) -> Unit) {
    var refusal = "Cannot open controls"
    val session = Wearables.createSession(selector)
        .onFailure { issue, _ -> refusal = issue.description }.getOrNull()
        ?: throw Failure(Why.NO_SESSION, refusal)
    try {
      session.start()
      withTimeoutOrNull(12_000L) { session.state.first { it == DeviceSessionState.STARTED } }
          ?: throw Failure(Why.NO_SESSION, "Touch connection timed out")
      coroutineScope {
        launch {
          session.state.collect { state ->
            if (state == DeviceSessionState.STOPPED) throw Failure(Why.NOT_ACTIVE, "Input session stopped")
            if (state == DeviceSessionState.PAUSED) {
              // A single tap or taking the glasses off pauses the session. If nobody resumes it,
              // gestures stay dead, so open a new one.
              report(Report(Link.WAITING, Why.PAUSED))
              withTimeoutOrNull(5_000L) { session.state.first { it != DeviceSessionState.PAUSED } }
                  ?: throw Failure(Why.PAUSED, "Glasses paused input")
            }
          }
        }
        observe(session, sources, report, pressed)
      }
    } finally {
      withContext(NonCancellable) {
        runCatching { session.stop() }
        withTimeoutOrNull(2500L) { session.state.first { it == DeviceSessionState.STOPPED } }
      }
    }
  }

  /** Meta may decline experimental Inputs. That must never abort the video it is attached to. */
  suspend fun attach(session: DeviceSession, sources: Set<InputSource>,
      report: (Report) -> Unit, pressed: (Trigger) -> Unit) {
    val backoff = Backoff(listOf(1_100, 3_000, 8_000, 20_000, 60_000))
    while (true) {
      try {
        observe(session, sources, { if (it.link == Link.ACTIVE) backoff.reset(); report(it) }, pressed)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        val why = (e as? Failure)?.why ?: Why.NOT_ACTIVE
        Journal.add(Ev.TRIGGER, "TAP $why ${e.message}")
        report(Report(Link.FAILED, why))
        if (why == Why.DENIED) return
      }
      delay(backoff.next())
    }
  }

  private fun failure(detail: String) =
      Failure(if (denial.containsMatchIn(detail)) Why.DENIED else Why.NOT_ACTIVE, detail)

  private suspend fun observe(session: DeviceSession, sources: Set<InputSource>,
      report: (Report) -> Unit, pressed: (Trigger) -> Unit) {
    var detail = "Meta did not grant touch input"
    val inputs = session.addInputs(InputsConfiguration(sources = sources, consumeBack = false))
        .onFailure { issue, _ -> detail = issue.description }.getOrNull() ?: throw failure(detail)
    try {
      coroutineScope {
        launch {
          inputs.errors.collect { issue ->
            if (issue == InputsError.PERMISSION_DENIED) throw Failure(Why.DENIED, issue.description)
            if (issue != null) throw failure(issue.description)
          }
        }
        launch {
          var wasActive = false
          inputs.state.collect { state ->
            if (state == InputsState.ACTIVE) {
              wasActive = true
              report(Report(Link.ACTIVE))
            } else if (wasActive && state == InputsState.INACTIVE) {
              report(Report(Link.WAITING, Why.NOT_ACTIVE))
              withTimeoutOrNull(6_000L) { inputs.state.first { it == InputsState.ACTIVE } }
                  ?: throw Failure(Why.NOT_ACTIVE, "Input disconnected")
            }
          }
        }
        launch {
          withTimeoutOrNull(9_000L) { inputs.state.first { it == InputsState.ACTIVE } }
              ?: throw Failure(Why.NOT_ACTIVE, "Touch did not activate")
        }
        inputs.events.collect { event ->
          when {
            event is InputEvent.Select && event.source == InputSource.CAPTOUCH -> pressed(Trigger.TAP)
            event is InputEvent.Capture -> pressed(Trigger.CAPTURE)
          }
        }
        throw Failure(Why.NOT_ACTIVE, "Touch input ended")
      }
    } finally {
      withContext(NonCancellable) { runCatching { session.removeInputs() } }
    }
  }
}
