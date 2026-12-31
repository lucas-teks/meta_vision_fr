# Meta Vision

Independent Android fork of [Tupo Vision](https://github.com/KeonyRus/tupo_vision) for hands-free questions, on-demand photos and optional continuous video from compatible Meta AI glasses.

## Download

Use this fork's [latest release](https://github.com/soumyadippal04/meta_vision/releases/latest) or the successful build artifact in [Actions](https://github.com/soumyadippal04/meta_vision/actions). This is an experimental developer-mode application, not an official Meta product. The existing package identity is retained for SDK compatibility. If the original Tupo Vision is signed by a different key, Android will not install this fork over it; unlink and uninstall the original before installing the fork, and sign in/link again. Fork debug builds use the workflow's temporary signing key unless a permanent project key has been configured.

## Set up

- Android 12 (API 31) or later, compatible glasses and current glasses firmware.
- Pair your glasses with Meta AI. Enable Developer Mode in Meta AI and install Device Access Toolkit if offered, then link from Meta Vision.
- Grant Nearby Devices, microphone, and Meta AI camera permission.
- Choose ChatGPT and sign in, or choose Gemini and save your Google AI Studio key. Choose the camera mode under **Settings → Camera** while stopped.
- Start the conversation. Wait for **Listening**, then speak normally. Final questions go directly to the assistant without a Send or Repeat prompt. Set the speech language to `en-IN` for Indian English. A configured wake word goes before questions and photo requests in standard modes. You can always say “stop the conversation” without it.

## Voice commands

- **Photo**, **take a photo**, **take a picture**, or **take a photo and read the label** acquire an image locally before asking the assistant. An image failure ends that turn without sending an empty request.
- **What's in front of me?**, **what can you see?**, and **read this page** use the current view. Mentioning a photo in a general question does not start a camera session.
- Say **stop conversation** while listening, or use Stop in the app or its ongoing notification. Clear the optional wake word for direct commands. Very low-confidence ordinary speech is ignored. Speech recognition can still make mistakes.

## Camera modes

**Photos on request (default)** uses Meta's standalone Photo capability for explicit photo and view requests only. The app briefly releases Bluetooth call audio, captures one image, closes the session and restores audio. Setup can retry once before capture. There is no video fallback. Full resolution is optional.

**Continuous video** restores the original glasses-to-phone stream. Tap **Start with video**. ChatGPT or standard Gemini receives a recent frame with each question. Explicit photo requests use the in-stream photo API. Stale frames expire after two seconds. If interrupted or paused by the glasses, the session ends. Restart from Home or use the controls below.

**Gemini Live** is a second opt-in under Continuous video when Gemini is selected. Tap **Start Gemini Live** to share live microphone audio and up to one JPEG frame per second with Google. The model answers directly about the live view. This mode uses the latest frame for visual questions and does not run the separate Android photo command parser or wake word filter. API usage charges can apply. Turn it off to use standard Gemini and on-device command routing.

All modes use Meta's camera permission and normal capture indicators. The app keeps images in memory and does not write photos or video to the gallery. The selected provider processes the data you share. Stream settings are remembered, with both off on first use. Changing providers or toggling continuous video resets Gemini Live.

## Gemini model selection and connectivity

Go to **Settings → Assistant → Gemini**. Save your Google AI Studio key, or press **Refresh models** to check an existing key. The app fetches the paginated Google model list using the key in a request header. It keeps compatible choices for standard and Live mode separately. If a saved selection is absent, the app prefers a listed Flash model while stopped. Review the model name before starting. Disabled entries are for other modes or outputs. Being listed does not guarantee available quota, image input, or billing eligibility.

Stop the conversation and turn off standby before changing models. Toggle **Gemini Live** in camera settings to choose a Live model. The app does not send a picture to load the catalog. Switching networks or refreshing models never automatically resubmits an earlier failed question.

If the phone cannot resolve Google's hostname, DNS lookup is retried twice using Android's current network. Use **Internet settings** to switch connections, then press **Refresh models** to test the connection. If the problem persists, check whether your VPN or Private DNS provider blocks generativelanguage.googleapis.com. The app does not override DNS policy or use hard-coded server addresses.

## Gemini availability

Standard Gemini retries transient server errors up to twice with increasing delays and respects Retry-After. Retries keep the selected model. The same image and request body are reused. Wrong keys and exhausted quotas do not trigger retries. Long server delays are reported instead of holding the mic indefinitely. Live sessions use separate bounded reconnects.

## Hands-free controls

1. Choose **Settings → Camera → Continuous video** for video, or leave it off for photos on request. Gemini Live is a separate opt-in. Under **Hands-free controls** choose voice, double-tap, or the optional music shortcut.
2. With glasses connected, turn on **Hands-free standby** on Home while the phone is unlocked. Approve camera access in Meta AI. An ongoing notification shows the current mode. Standby keeps the camera off. It does not persist across app restarts or disconnection.
3. Wait for **Voice ready**. Say **start with video** in video mode, or **start conversation** in photo mode. Say **stop the conversation** to return to standby. The separate English standby listener works offline. It uses the selected microphone and extra battery. Check the microphone shown on Home. While listening during a conversation, standard recognition or Gemini Live handles the stop phrase. Standard mode also listens for a local stop during responses when voice standby is enabled.
4. When **Double-tap ready** appears, double-tap the touch panel to start or stop. Meta must make the experimental Inputs feature available for your app, glasses and firmware. If direct touch fails, Home shows the SDK reason. While armed, the app also listens for Android Next Track key events on a glasses route. This only works if Android forwards that event to the app. Other Next buttons can also trigger this mode. A camera pause from the glasses also ends the session.
5. If double-tap is unavailable, switch off standby, enable **Spotify shortcut**, grant notification access, and set **Tap and hold → Music** in Meta AI. Sign in to Spotify, play once through the glasses, then pause it and enable standby again. Hold the touch panel with the phone locked, screen off or Meta Vision open. The app pauses new local playback and toggles the selected mode. Spotify Connect on another device, paused sessions, and buffering do not count. Other controls starting playback through the glasses can also trigger this shortcut. Turn it off for normal music. If call audio blocks music, turn on **Phone mic in standby**. Voice start will use the phone while questions still use the selected glasses mic.
6. **Stop conversation** leaves standby armed. **Turn off all** in the notification ends both. A person or audio source near the active microphone can also say the start phrase. Disable standby when done.

### When speech appears but no answer arrives

Standard ChatGPT and Gemini use the bundled English recognizer for English questions by default. It uses a full vocabulary, unlike the small set of commands used for standby. The app waits for finalized text and sends the question to the selected assistant. You can switch **On-device English questions** off to use Android speech recognition. Clear the optional wake word for unrestricted questions. Gemini Live has its own audio path.

Use **Settings → Diagnostics → Copy log** to distinguish rejected speech, accepted questions, provider requests, input errors and missing playback. Review the log before sharing. If building locally with an approved Meta project, set both Gradle properties `mwdatApplicationId` and `mwdatClientToken` in your user Gradle properties. These are embedded in the app manifest. Use only Meta's designated client configuration.

### Hardware checks

Use a non-sensitive scene. Confirm the camera indicator stays off in idle, turns on after an explicit video start, and turns off after stop. Repeat with the screen locked. Check the second start and stop, a disconnect, and notification shutdown. Confirm a different headset, a paused Spotify session and remote Spotify Connect do not trigger the app. Check normal voice commands and photo capture after switching video off.

## Build and verify

JDK 17 and Android SDK 36. Run `bash tools/prepare-voice.sh` first, then `./gradlew testDebugUnitTest assembleDebug`. The preparation step downloads and checks the Vosk English model and includes its license. Run it again after a clean. Successful main builds publish the APK in GitHub Releases. Unit tests use simulated HTTP responses without real credentials. Physical glasses and a provider account are needed to verify audio, camera, streaming, and inference end to end. Standalone capture is experimental and requires compatible firmware.

1. With video off, ask an ordinary question, say “take a photo”, then ask “what's in front of me?”. Confirm two single captures, normal indicators, previews, and no transcript review.
2. Test a denied or interrupted capture. No earlier image should be reused.
3. Turn on continuous video, check the notification and frame per question, then stop. Confirm the indicator goes out. Repeat for each provider.
4. If using Gemini Live, verify audio, live view, and stop from both the app and notification. Return to photos and confirm no stream starts.

Original project is MIT-licensed. See LICENSE. This fork is not affiliated with Meta, OpenAI or Google.
