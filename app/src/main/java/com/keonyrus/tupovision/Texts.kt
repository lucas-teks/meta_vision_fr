package com.keonyrus.tupovision

import androidx.annotation.StringRes

/** Which words go with which state. The words themselves are in res/values. */

@StringRes fun Problem.text(): Int = when (this) {
  Problem.NETWORK -> R.string.problem_network
  Problem.QUOTA -> R.string.problem_quota
  Problem.KEY -> R.string.problem_key
  Problem.MODEL -> R.string.problem_model
  Problem.SERVICE -> R.string.problem_service
  Problem.GLASSES -> R.string.problem_glasses
  Problem.GLASSES_STUCK -> R.string.problem_glasses_stuck
  Problem.VIDEO -> R.string.problem_video
  Problem.CAMERA_ACCESS -> R.string.problem_camera_access
  Problem.MICROPHONE -> R.string.problem_microphone
  Problem.PERMISSIONS -> R.string.problem_permissions
  Problem.NOTIFICATIONS -> R.string.problem_notifications
  Problem.NO_KEY -> R.string.problem_no_key
  Problem.SIGN_IN -> R.string.problem_sign_in
  Problem.BACKGROUND -> R.string.problem_background
  Problem.OTHER -> R.string.problem_other
}

@StringRes fun Stage.text(): Int = when (this) {
  Stage.OFF -> R.string.stage_off
  Stage.WAITING -> R.string.stage_waiting
  Stage.READY -> R.string.stage_ready
  Stage.STARTING -> R.string.stage_starting
  Stage.TALKING -> R.string.stage_talking
  Stage.STOPPING -> R.string.stage_stopping
  Stage.ERROR -> R.string.stage_error
}

@StringRes fun Trigger.text(): Int = when (this) {
  Trigger.TAP -> R.string.trigger_tap
  Trigger.MEDIA -> R.string.trigger_media
  Trigger.MUSIC -> R.string.trigger_music
  Trigger.CAPTURE -> R.string.trigger_capture
  Trigger.VOICE -> R.string.trigger_voice
  Trigger.NOTIFICATION -> R.string.trigger_notification
  Trigger.BUTTON -> R.string.trigger_button
}

@StringRes fun Availability.text(): Int = when (this) {
  Availability.OFF -> R.string.available_off
  Availability.UNAVAILABLE -> R.string.available_no
  Availability.WAITING -> R.string.available_waiting
  Availability.UNCONFIRMED -> R.string.available_unconfirmed
  Availability.OPERATIONAL -> R.string.available_yes
}

@StringRes fun Why.text(): Int = when (this) {
  Why.GLASSES_AWAY -> R.string.why_glasses_away
  Why.NO_SESSION -> R.string.why_no_session
  Why.NOT_ACTIVE -> R.string.why_not_active
  Why.DENIED -> R.string.why_denied
  Why.PAUSED -> R.string.why_paused
  Why.AUDIO_ROUTE -> R.string.why_audio_route
  Why.NOTIFICATION_ACCESS -> R.string.why_notification_access
  Why.MUSIC_IGNORED -> R.string.why_music_ignored
  Why.KEYS_REFUSED -> R.string.why_keys_refused
  Why.MIC_PAUSED -> R.string.why_mic_paused
  Why.MIC_ERROR -> R.string.why_mic_error
  Why.LANGUAGE -> R.string.why_language
}

/** The gesture that really works now, never one that is only hoped for. */
@StringRes fun readyHint(triggers: Map<Trigger, TriggerStatus>): Int {
  fun works(trigger: Trigger) = triggers[trigger]?.availability == Availability.OPERATIONAL
  return when {
    works(Trigger.TAP) || works(Trigger.MEDIA) -> R.string.hint_tap
    works(Trigger.MUSIC) -> R.string.hint_hold
    works(Trigger.CAPTURE) -> R.string.hint_capture
    works(Trigger.VOICE) -> R.string.hint_voice
    else -> R.string.hint_button
  }
}
