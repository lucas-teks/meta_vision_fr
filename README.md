# Meta Vision

Independent Android fork of [Tupo Vision](https://github.com/KeonyRus/tupo_vision) for hands-free questions, on-demand photos and optional continuous video from compatible Meta AI glasses.

## Download

Use this fork's [latest release](https://github.com/soumyadippal04/meta_vision/releases/latest) or the successful build artifact in [Actions](https://github.com/soumyadippal04/meta_vision/actions). This is an experimental developer-mode application, not an official Meta product. The existing package identity is retained for SDK compatibility. If the original Tupo Vision is signed by a different key, Android will not install this fork over it; unlink and uninstall the original before installing the fork, and sign in/link again. Fork debug builds use the workflow's temporary signing key unless a permanent project key has been configured.

## Set up

- Android 12 (API 31) or later, compatible glasses and current glasses firmware.
- Pair your glasses with Meta AI. Enable Developer Mode in Meta AI and install Device Access Toolkit if offered, then link from Meta Vision.
- Grant Nearby Devices, microphone, and Meta AI camera permission.
- Choose ChatGPT and sign in, or choose Gemini and save your Google AI Studio key. Choose the camera mode under **Settings → Camera** while stopped.
- Start the conversation. Wait for **Listening**, then speak normally. Final questions go directly to the assistant without a Send or Repeat prompt. Set the speech language to `en-IN` for Indian English. A configured wake word goes before commands and questions in standard modes.

## Voice commands

- **Photo**, **take a photo**, **take a picture**, or **take a photo and read the label** acquire an image locally before asking the assistant. An image failure ends that turn without sending an empty request.
- **What's in front of me?**, **what can you see?**, and **read this page** use the current view. Mentioning a photo in a general question does not start a camera session.
- Say **stop conversation** while listening, or use Stop in the app or its ongoing notification. Clear the optional wake word for direct commands. Very low-confidence ordinary speech is ignored. Speech recognition can still make mistakes.

## Camera modes

**Photos on request (default)** uses Meta's standalone Photo capability for explicit photo and view requests only. The app briefly releases Bluetooth call audio, captures one image, closes the session and restores audio. Setup can retry once before capture. There is no video fallback. Full resolution is optional.

**Continuous video** restores the original glasses-to-phone stream. Tap **Start with video**. ChatGPT or standard Gemini receives a recent frame with each question. Explicit photo requests use the in-stream photo API. Stale frames expire after two seconds. If interrupted or paused by the glasses, the session ends. Restart from Home. The experimental music gesture is limited to photo mode.

**Gemini Live** is a second opt-in under Continuous video when Gemini is selected. Tap **Start Gemini Live** to share live microphone audio and up to one JPEG frame per second with Google. The model answers directly about the live view. This mode uses the latest frame for visual questions and does not run the separate Android photo command parser or wake word filter. API usage charges can apply. Turn it off to use standard Gemini and on-device command routing.

All modes use Meta's camera permission and normal capture indicators. The app keeps images in memory and does not write photos or video to the gallery. The selected provider processes the data you share. Stream settings are remembered, with both off on first use. Changing providers or toggling continuous video resets Gemini Live.

## Gemini availability

Standard Gemini retries transient server errors up to twice with increasing delays and respects Retry-After. On repeated HTTP 503 from the default model the final attempt uses `gemini-3.5-flash-lite` on the same Google account. A custom model stays selected. The same image and request body are reused. Wrong keys and exhausted quotas do not trigger retries. Long server delays are reported instead of holding the mic indefinitely. Live sessions use separate bounded reconnects.

## Build and verify

JDK 17 and Android SDK 36. Run `./gradlew testDebugUnitTest assembleDebug`. Successful main builds publish the APK in GitHub Releases. Unit tests use simulated HTTP responses without real credentials. Physical glasses and a provider account are needed to verify audio, camera, streaming, and inference end to end. Standalone capture is experimental and requires compatible firmware.

1. With video off, ask an ordinary question, say “take a photo”, then ask “what's in front of me?”. Confirm two single captures, normal indicators, previews, and no transcript review.
2. Test a denied or interrupted capture. No earlier image should be reused.
3. Turn on continuous video, check the notification and frame per question, then stop. Confirm the indicator goes out. Repeat for each provider.
4. If using Gemini Live, verify audio, live view, and stop from both the app and notification. Return to photos and confirm no stream starts.

Original project is MIT-licensed. See LICENSE. This fork is not affiliated with Meta, OpenAI or Google.
