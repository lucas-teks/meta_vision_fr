# Meta Vision

Independent Android fork of [Tupo Vision](https://github.com/KeonyRus/tupo_vision) for voice questions and **explicitly requested still photos** from compatible Meta AI glasses.

## Download

Use this fork's [latest release](https://github.com/soumyadippal04/meta_vision/releases/latest) or the successful build artifact in [Actions](https://github.com/soumyadippal04/meta_vision/actions). This is an experimental developer-mode application, not an official Meta product. The existing package identity is retained for SDK compatibility. If the original Tupo Vision is signed by a different key, Android will not install this fork over it; unlink and uninstall the original before installing the fork, and sign in/link again. Fork debug builds use the workflow's temporary signing key unless a permanent project key has been configured.

## Set up

- Android 12 (API 31) or later, compatible glasses and current glasses firmware.
- Pair your glasses with Meta AI. Enable Developer Mode in Meta AI and install Device Access Toolkit if offered, then link from Meta Vision.
- Grant Nearby Devices, microphone, and Meta AI camera permission.
- Select ChatGPT and authorize an eligible plan, or select Gemini and save your Google AI Studio API key. Gemini uses the standard multimodal API and Android speech recognition/text-to-speech, not Gemini Live. The model ID is editable.
- Start a conversation. Say **photo** by itself to request one still, or type a question and choose **Ask with photo**. A sentence containing “photo” does not activate the camera. Ordinary voice questions are text-only; if enabled, their wake word must be at the beginning. Review voice transcripts (on by default) by saying “send” or “repeat”, or edit them on screen. Set language to `en-IN` for Indian English.

## Photo-only architecture

Both providers use the same official DAT standalone Photo capability. For an explicit photo request, the app stops speech recognition, releases Bluetooth call audio, opens a fresh camera session through the official SDK, requests one photo (standard resolution by default; full resolution is optional), closes the camera and session, and restores the audio route. It uses separate connection, readiness and transfer timeouts; one setup retry is allowed only before a capture request. Then it sends an upright, bounded JPEG with the question. There is no continuous video stream, periodic photo loop, old-frame cache or video fallback; a failed capture is reported without sending a stale or missing image as if it were a photo. Normal firmware capture indicators, camera permissions and device safeguards are not altered. The app does not save photos to the gallery or disk; the latest preview is held in memory and cleared on a new turn/stop. Your selected AI provider processes the image and question under its terms.

The newer standalone API is experimental and device/firmware support varies. Actual operation must be checked on physical glasses; if unsupported or obstructed, the app does not bypass the restriction.

## Interface

- Home: simple assistant and connection state, Start/Stop, typed or spoken question, explicitly request photo, latest answer and photo preview.
- Settings: switch providers, select model, microphone, recognition language, transcript confirmation, photo resolution, speech speed, optional wake word. Advanced gesture settings and diagnostic logs are collapsed by default.
- Light/dark theme follows the system. Android 12 minimum retained; lowering it would require changing the Meta SDK and Bluetooth audio APIs.

## Build

JDK 17 and Android SDK 36. Run `./gradlew assembleDebug`. GitHub Actions on this fork publishes an APK on successful main branch builds. Standalone Photo is an experimental DAT API and is not available for production publishing via Meta's normal release channels.

### Hardware acceptance checks

1. Start, wait while listening, ask ordinary voice/text questions: no camera request.
2. Say “photo” alone: confirm the normal device capture indicator and exactly one preview/result. Say a sentence containing photo and check that it does not capture. Repeat several times, keeping the camera unobstructed.
   Verify that uncertain or incorrect transcripts are reviewed and can be corrected before sending.
3. Ask a follow-up voice question without a photo: no new capture.
4. Disconnect or deny camera permission: a capture fails, with no alternate video access.
5. Repeat for ChatGPT and Gemini; check audio, speech rate, Stop, and re-link on Android 12 and a recent Android version.

Original project is MIT-licensed; see LICENSE. This fork is not affiliated with Meta, OpenAI or Google.
