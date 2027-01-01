package com.keonyrus.tupovision

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private val Night = Color.Black
private val Ink = Color.White
private val Sun = Color(0xFFFFD60A)
private val Alert = Color(0xFFFFB020)

/** One state in very large print and one button. Always dark: glare hurts with macular degeneration. */
@Composable
fun HomeScreen(state: UiState, actions: ScreenActions, onSettings: () -> Unit) {
  val touch = LocalHapticFeedback.current
  val choice: Pair<Int?, () -> Unit> = when (state.stage) {
    Stage.OFF -> R.string.action_enable to actions.arm
    Stage.READY -> R.string.action_talk to actions.talk
    Stage.STARTING, Stage.TALKING -> R.string.action_stop to { Engine.press(Trigger.BUTTON, want = false); Unit }
    Stage.ERROR -> R.string.action_retry to (if (state.standby) actions.talk else actions.arm)
    Stage.WAITING, Stage.STOPPING -> null to {}
  }
  val (label, action) = choice
  val detail = when (state.stage) {
    Stage.OFF -> R.string.home_off
    Stage.WAITING -> R.string.home_waiting
    Stage.READY -> readyHint(state.triggers)
    Stage.STARTING -> R.string.home_starting
    Stage.TALKING -> R.string.home_talking
    Stage.STOPPING -> null
    Stage.ERROR -> (state.problem ?: Problem.OTHER).text()
  }
  Column(Modifier.fillMaxSize().background(Night).safeDrawingPadding().padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(20.dp)) {
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
      Text(stringResource(state.stage.text()), color = if (state.stage == Stage.ERROR) Alert else Sun,
          fontSize = 40.sp, lineHeight = 46.sp, fontWeight = FontWeight.Bold,
          modifier = Modifier.semantics { heading() })
      if (detail != null) Text(stringResource(detail), color = Ink, fontSize = 28.sp, lineHeight = 36.sp)
    }
    if (label != null) Button(
        onClick = { touch.performHapticFeedback(HapticFeedbackType.LongPress); action() },
        enabled = !state.arming,
        shape = RoundedCornerShape(32.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (state.running) Ink else Sun, contentColor = Night),
        modifier = Modifier.fillMaxWidth().heightIn(min = 220.dp)) {
      Text(stringResource(label), fontSize = 48.sp, lineHeight = 54.sp, fontWeight = FontWeight.Bold,
          textAlign = TextAlign.Center)
    }
    AdvancedLink(onSettings)
  }
}

/** Needs a long press, so that a stray touch never leads into the settings. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AdvancedLink(onSettings: () -> Unit) {
  var hint by remember { mutableStateOf(false) }
  LaunchedEffect(hint) { if (hint) { delay(4_000); hint = false } }
  Box(Modifier.fillMaxWidth().combinedClickable(
      onLongClickLabel = stringResource(R.string.settings_title), onLongClick = onSettings,
      onClick = { hint = true }).padding(12.dp), contentAlignment = Alignment.Center) {
    Text(stringResource(if (hint) R.string.home_hold else R.string.settings_title),
        color = Color(0xFFBDBDBD), fontSize = 18.sp, textAlign = TextAlign.Center)
  }
}
