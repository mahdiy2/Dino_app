# Playback, recording, and background behavior

The shared playback controller maintains queue position and playback state.
Playback engines feed it duration, position, buffering, errors, and end-of-track
events. Create the engine and controller on the host UI thread and dispose the
controller when its owner closes. Android continues to use its Media3 service
for music and Media3 player surfaces for video.

| Target | Playback and recording |
| --- | --- |
| Android | Media3 handles playback, audio focus, and background controls. MediaRecorder writes AAC/M4A to cache after the chat screen grants microphone permission. |
| iOS | AVPlayer handles playback. Pass an AVPlayerViewController when a video surface is needed. The host must supply a main-thread coroutine scope and an `NSMicrophoneUsageDescription` entry in its Info.plist. AVAudioRecorder returns AAC/M4A. |
| Desktop | The Desktop runtime includes the OpenJFX native artifacts for the build host. Create the player on the Swing event thread and embed its video surface when requested. Java Sound records WAV using the OS-selected microphone. |
| Web/Wasm | Use a browser audio element or attach a video element to a host ID. Call play and start recording from a user gesture. Capture requires a secure context and permission. The WAV fallback also requires AudioWorklet support and a content security policy that permits its Blob module. |

Stop hands ownership of the recorded file to the caller. Call `release` after
its final upload attempt or when discarding the recording. The Android story
editor shares its undo history, draft models, and upload validation. Android provides story preview and export integration. The shared desktop and
browser story draft can select or replace a file and attach mentions. It
previews images and exports edits to a portrait JPEG with crop zoom, pan,
drawing, and a text overlay. If preview decoding fails, the original can
still be submitted. Video is submitted as selected on desktop and Chrome.
Android provides video crop and overlay export.

Desktop video uses the JavaFX surface when the installed runtime can decode
the file. Chrome opens a native video dialog with browser playback controls
from a user gesture. The story viewer displays an error if the player cannot
decode its video.

The desktop and browser audio-post composer can also capture microphone audio.
If the OS or browser denies capture, the user can grant access and retry or
select an audio file. The browser requires a secure context. The saved playlist
uses the existing account API and plays loaded tracks in the host's shared
playback queue.

Chrome and desktop stage submitted post, story, and profile media under the
signed-in account. The feed shows pending uploads with Retry and Discard
controls after restart. A retry uses the staged files, form, and operation ID.
Each account can keep one pending upload per category. Drafts that have yet
to be submitted still need file reselection after restart. Staged data is
stored in the app's desktop data directory or the browser's origin storage
and is removed on completion, discard, or explicit sign-out. Clearing site
data or hitting the local storage quota can prevent recovery.

The foreground UI reports byte progress when the transport supplies a total.
Canceling stops the client request, keeps the staged upload available, and
allows retry. A request already accepted by the server may have completed.
Older servers with no replay endpoint use the foreground upload path.

## Media fallbacks

| Condition | Android | Chrome and desktop |
| --- | --- | --- |
| Picker canceled or access denied | Keep the draft. Grant access when prompted or in system settings to try again. | Keep the draft. Reopen the picker and choose a readable file. |
| Microphone access denied or recording unavailable | Keep the draft and allow file selection where recording is offered. | Choose an audio file, or grant microphone access and retry. |
| Unsupported media or codec | Keep the draft and select a supported file. | Keep the draft and select a supported file. If an image decodes on the server but the local story preview fails, publish the original. Video edit and export are available on Android. |
| Cancel during upload | Cancel a staged job in Media submissions. An accepted upload may already have completed on the server. | Keep the selected files in the current draft. Retry the unchanged draft with the same replay key on compatible servers. |
| App restart or browser reload | Resume staged submissions through WorkManager. Review terminal failures and available retries in Media submissions. | Restore staged chat attachments after unlocking the conversation account key. Retry or discard submitted post, story, and profile uploads from the feed. |

iOS remains deferred until the host can run the app. The available picker,
recording, and playback adapters have the requirements described above.

## Retry and lifecycle

- Android uses a network-constrained WorkManager job for persisted crash-log
  uploads. Socket sends retain their existing outbox and reconnect behavior.
  Notification events continue to use the existing notification socket.
- Android stages private and group attachments (including voice), profile
  media, post creation and editing, music posts, and stories in app-private
  storage before queuing network-constrained WorkManager jobs. The outbox
  stores the operation ID, account session, file metadata, and submitted form.
  On restart it reschedules pending jobs and removes abandoned staging files.
  Logout invalidates the session and cancels and removes matching jobs.
- The Flask server must advertise `replay_version: 1` from
  `GET /api/messages/media-submission-capabilities` before a worker writes.
  Deploy this server change across all instances before publishing the client.
  Each write uses the stored `Idempotency-Key` and confirms the server replay
  version. An online client that detects an older server uses its existing
  foreground submission path. A job queued offline waits for connectivity
  before it can verify server support.
- Settings → Media submissions shows pending, completed, and failed jobs and
  shows progress during transfer and allows cancellation or a manual retry
  after transient attempts are exhausted.
  Cancellation stops client retries. An HTTP request already accepted by the
  server may still finish. Non-retryable failures, completion, and cancellation
  release staged files.
- Attachment completion means the resulting message was persisted to the
  socket outbox. The original Send action resumes without a conversation
  screen, using the same client message ID if handoff repeats. The server
  deduplicates socket messages by sender, destination, and that ID.
- iOS can suspend app code in the background. Desktop retry code can run
  while its process is open. Browsers can throttle or suspend background tabs
  and stop app code at tab close. Persisted socket queue entries can resume
  after the host recreates and connects its gateway. Attach
  `RealtimeRetryLifecycle` to the host's lifecycle dispatcher, enable background
  suspension on iOS and Wasm, and forward connectivity restoration through
  `networkAvailable()`. Desktop can keep processing while the app is running.
  The host owns adapter disposal. This module does not install OS jobs for
  media, crash reports, or notifications on these targets.

## Verification

- The Flask replay tests exercise private and group uploads, profile media,
  post creation and editing, music posts, and stories. They cover replayed
  response bodies, conflicting content, concurrent requests, and a failed
  attempt retried with the same storage key. The full API suite reported 11
  failures. The same 11 reproduced on the backend baseline with the same
  local settings.
- Android unit tests cover offline staging, rescheduling after the outbox is
  recreated, a lost response, attachment handoff retry, logout cleanup, and
  fallback to foreground uploads on an older server. Task 5 reran the Room
  database reopen, playback service progress, microphone capture, and
  Transformer export tests on an Android API 37 emulator. All four passed.
- Run the JavaFX smoke test with `DINO_MEDIA_SMOKE=1` and an available desktop
  display. The browser smoke tests cover playback metadata and PCM capture
  through an AudioWorklet. The recording test runs when Chrome's user agent
  includes `DinoMediaSmoke`. Launch test Chrome with a synthetic microphone
  and the fake permission prompt flags.
- The iOS adapters and smoke tests were type-checked with Kotlin/Native's
  `ios_simulator_arm64` platform libraries on Linux. On macOS, build the test
  binary with `./gradlew :composeApp:linkDebugTestIosSimulatorArm64`. Run
  playback inside a booted simulator so AVFoundation can reach its media
  services. Set `SIMULATOR_ID` to the booted simulator's UUID.

  ```sh
  SIMCTL_CHILD_DINO_MEDIA_SMOKE=1 xcrun simctl spawn "$SIMULATOR_ID" \
    "$PWD/composeApp/build/bin/iosSimulatorArm64/debugTest/test.kexe" \
    '--ktest_filter=*IosMediaRuntimeSmokeTest.avPlayerPlaysLocalPcmMedia'
  ```

  The microphone smoke case uses `SIMCTL_CHILD_DINO_MEDIA_MIC_SMOKE=1` and
  requires a test host with a microphone usage description and an available
  input. The SecMessage launcher tests cover microphone recording.
