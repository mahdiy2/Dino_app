# KMP / CMP Migration Checklist

SecMessage’s KMP/CMP migration is in progress. The goal is to run the real app
against the existing backend through shared Kotlin and Compose code, with each
platform shell supplying its own system integrations.

| Target | Current state |
| --- | --- |
| Android | `:androidApp` launches the full app. Feed state, post details, search, accounts, and activity use shared code. Android supplies its existing story, playback, and messaging integrations. |
| Linux desktop | The desktop launcher uses the shared sign-in, feed, search, account, and activity routes. Task 3 was verified on Debian 13 ARM64. |
| Chrome / Wasm | The Compose browser launcher opens the shared feed, search, account, and activity routes with a same-origin server session. |
| iOS | The SecMessage Xcode host launches the shared app. Simulator checks passed. Signed-iPhone release verification is pending. |
| macOS and Windows desktop | Runtime verification is deferred. Linux results apply to Linux. |

The desktop and Chrome launchers support sign-in, session restoration, and
the Task 3 routes. Full app acceptance also requires the messaging and media
flows below.

## Remaining migration tasks

### 1. Shared app shell and navigation

- [x] Move the app root, signed-in home, startup routing, screen and modal
  navigation, and state-holder creation into shared code. Keep platform startup,
  lifecycle, permissions, and OS actions behind adapters.
- [x] Wire Android, native Linux, and Chrome to the shared root. Preserve
  Android route arguments, deep links, and notification destinations. Verify
  browser back, reload, and startup routing with and without a session.
- [x] Make Android Studio’s Linux and web Run configurations launch the shared
  app. Document local backend configuration for both targets and keep a
  repeatable test configuration for each.

The shared route graph and state-holder wiring are in place. The Android
compile and unit suite passed. The Chrome launcher passed live backend
session restoration, protected reload, browser history, and logout checks.
The Linux window opened, and the desktop adapter passed live sign-in,
encrypted session restoration, and logout tests. Backend session tests
covered cookie attributes, expiry, origin rejection, and revocation.

Android queues notification destinations until the shared graph is ready and a
session is active. The debug and test APKs built, Android unit tests passed, and
all nine instrumentation tests passed on API 29. The runtime smoke covered a
cold private-chat notification deferred through sign-in, a warm activity
notification, and a signed-in cold group URI. Back returned to the previous
screen and dismissed the Create Post sheet without leaving the feed.
Production cookie attributes and session invalidation were verified against a
disposable HTTPS backend. Backend session implementation and tests are in
`deab63a` in the backend repository.

### 2. Authentication and session lifecycle

- [x] Connect shared splash, login, registration, private-key confirmation and
  recovery, and logout to real HTTP, settings, and secure-storage adapters.
  Wire session restoration and token refresh into each launcher.
- [x] Verify valid and invalid sign-in, restart with a saved session, token
  refresh, account switching, and logout cleanup. Preserve existing Android
  storage keys, session behavior, and wire contracts.
- [x] Define and implement browser key and session storage suitable for
  production use. Validate the policy for reload, logout, and key recovery.
  Evaluate native keychain integration for the Linux encryption master key.

Linux and Chrome use the shared login and registration forms and support
backup import and explicit, password-confirmed key reset. Browser keys and
pending registrations live in an account-scoped, passphrase-encrypted
IndexedDB vault. Reload and logout lock it. Chrome uses the existing
same-origin cookie for session restoration. Linux uses encrypted local
storage and coalesces concurrent expired-token refreshes. The development
host exposes Secret Service over D-Bus. The Linux client uses its existing
encrypted-file adapter.

Verified against a disposable backend. Chrome completed registration, backup
confirmation, vault unlock, reload, logout, and key reset. The Linux integration
suite verified registration resume, backup import, account switching, token
refresh, and recovery after a lost rotation response. The browser suite verified
wrong passphrases, account isolation, and tampered records. Both suites used the
key-import validator with the existing legacy and current ciphertext fixtures.
Android's existing registration and sign-in reached the feed, and logout
returned to the login screen. All 56 Android unit, nine API 29 instrumentation,
82 desktop, 75 Chrome, and four backend session and key tests passed.

Backend browser key endpoints and authorization tests are in `0546899` in the
backend repository. Messaging screens remain under Task 4.

### 3. Feed, search, and account flows

- [x] Port the signed-in feed, thread and shared-post details, comments,
  reporting, and post deletion. Connect live user and post search to the
  backend and route real results to profiles and posts.
- [x] Port profiles and editing, followers and following, block list, settings,
  referrals, and About. Connect shared content to reusable state holders and
  preserve loading, empty, error, and retry behavior.
- [x] Wire the activity-notification list, unread state, replies, follow-back,
  and destination routing into the shared shell.

The Task 3 client implementation is in `e01d2f3` and the profile upload,
shared feed block action, and Linux ARM64 fixes are in `c74b292`.
Backend commit `30f4524` adds browser-session authorization for Task 3 APIs
and preserves native bearer authentication.

- Both shared architecture checks passed on macOS. The isolated Android
  debug build passed 56 unit tests and nine API 37 emulator instrumentation
  tests with notification permission granted. The Android launcher exercised
  the live feed, post details, search, reporting, blocking, activity reply
  and follow-back, post navigation from activity, and owner deletion.
- The desktop JVM suite passed 82 tests each on macOS and Debian 13 ARM64.
  The native Linux Gradle launcher opened the app under Xvfb.
  Against the disposable backend it loaded the feed and search, saved a
  profile edit, and displayed a reply from the Chrome account in activity.
- Chrome 158 passed 75 Wasm tests. The launcher exercised sign-in, session
  restoration, feed, user and post search, browser back, post details,
  commenting, reporting, owner deletion, profile editing, following,
  blocking and unblocking, and activity mark-read, reply, follow-back,
  and destination routing with two fixture accounts. Profile image selection
  was canceled and reopened, a rejected save was retried, and the uploaded
  bytes were verified after reload using the object-storage fixture.
- Eight focused backend tests passed on Python 3.12. Coverage included
  browser cookie identity, write-origin checks, expiry, revocation, native
  bearer compatibility, a two-account workflow, and profile image replacement.
  The 207-test backend run reproduced the unchanged baseline's seven failures
  and five errors. The referral screen was exercised with the backend's
  existing disabled feature flag.

### 4. Private and group messaging

- [x] Port conversation lists, private and group chats, group creation and
  member management, attachment composition, and media viewing. Move
  reusable state holders to common code with read-only state and one-shot
  events. Replace JVM-only helpers in state holders being migrated.
- [x] Connect the existing HTTP and realtime adapters, cached history,
  delivery and read state, and durable outbound queues to the launchers.
  Use Room where supported and define browser persistence for chat history
  and queued operations.
- [x] Verify encrypted private and group messages across Android, Linux,
  and Chrome. Cover legacy ciphertext, attachments, reconnect, auth refresh,
  offline resend, duplicate suppression, and session cleanup.

Client commits `c998567` and `bc92604` move messaging repository mappings,
message delivery and reaction helpers, the chat media viewer, and group
creation and member-management screens and state holders into common code.
Android retains its Room data, gallery save action, and video controls.
Backend commit `34ffb66` adds cookie authentication for messaging HTTP routes,
with origin checks for writes and the inbox consume operation. Native bearer
requests retain their existing format.

Both architecture checks, the Android debug build and 52 unit tests,
86 macOS desktop tests, and 79 Chrome/Wasm tests passed for the shared
viewer and helpers. Nine API 37 Android instrumentation tests passed
after the repository and group-management migration.

Backend commit `530f43a` repairs the RSA and public-room expiry test fixtures.
All 45 socket tests and nine browser-session tests pass. The full 253-test
backend run retains seven failures and four errors already present in the
baseline.

Client commit `71c14ef` wires the shared inbox, read-only private and group
history, and group-management routes into the desktop and Chrome shells.
Backend commit `a9de141` enables paginated inbox contacts for browser
sessions. The Chrome launcher restored inbox, private and group history,
and group member routes against a disposable backend. The smoke test
verified the live route requests and fixture group listing.

Client commits `93fe4fc` and `9d37d80` add acknowledgement-based outbox
retention and encrypted text composition through the desktop Room outbox.
Client commit `217db23` connects Chrome through its IndexedDB outbox, and
backend commit `598c21c` binds browser socket polling to the session cookie.
The normal Chrome launcher connected and returned to sign-in after server
revocation. Client commit `f237a72` adds account-scoped browser history with
ciphertext persistence. The browser test verified reopening the store and
isolation by account and conversation. Both architecture checks, desktop JVM
tests on macOS, and Chrome/Wasm tests passed for the history changes.

Client commits `c7210fd`, `7264e8f`, `05c6c54`, and `028de30` add
attachment selection and upload in desktop and Chrome, delivery and read
receipts, and shared conversation composers and message bubbles. Android
retains its voice recording and playback adapters. Both architecture checks,
the Android debug build and 52 unit tests, 89 desktop JVM tests on macOS,
and 83 Chrome/Wasm tests passed after regenerating Compose resources.

Client commits `f1b9c8d` and `00f0c45` share the private and group lists,
inbox rows, and Android inbox state holder. Client commits `762d0d8` and
`1d02ee3` stage attachment bytes and captions with the account's messaging
key before upload on Chrome and desktop. IndexedDB and desktop reopen tests
verified account and conversation isolation. Backend commits `7eaf210` and
`682fdd0` bind resumable uploads to the authenticated account. Both
architecture checks, the Android debug build and unit tests, desktop JVM
and Chrome/Wasm suites, and 11 backend session tests passed.

Client commits `c8ac036`, `d225808`, and `023051d` move the Android
private and group conversation state holders and upload contracts into
common Kotlin. Android retains the native socket transport and WorkManager
upload worker. Both architecture checks, Android debug build and unit tests,
desktop JVM and Chrome/Wasm suites, and nine API 37 Android instrumentation
tests passed during this migration.

The normal Android and Chrome launchers exchanged encrypted private and group
messages against a disposable backend using separate account keys. Each app
rendered the other app's decrypted text. The group delivery and read receipts
were recorded in the backend. Android reconnected after a fixture backend
restart and rendered a legacy private ciphertext message.

Client commit `3ea0f67` adds cached ciphertext history to desktop Room.
The migration preserved existing message, queue, and crash rows. The
reopen test verified account and conversation isolation. Chrome uses
IndexedDB for history and the durable socket outbox.

Chrome recovered an attachment after an interrupted upload and a page reload.
It reused the operation ID, received the socket acknowledgement, and
retrieved the original bytes. Client commit `24cd58b` fixes Android's upload
receipt decoder. The upgraded Android app handed off both an already-uploaded
pending photo and a new photo to the backend. Both photos matched the original
bytes when retrieved through the Chrome proxy. Client commit `7db1277` keeps
receipt observation active through key unlock. Chrome rendered the legacy
message and recorded private delivery and read receipts in the backend.

Both architecture checks passed with client commit `e1338fd`. The Android
debug APK passed 53 unit tests and nine API 37 instrumentation tests.
The macOS desktop JVM suite passed 91 tests and Chrome/Wasm passed 84.
Backend commit `d62068e` isolates the socket unread test fixture from host
Redis. All 45 socket tests and 13 browser session and bearer refresh tests
passed. The final full run of 257 backend tests reproduced seven failures
and four errors from the baseline.

Chrome retried the same encrypted private message after a network interruption
and a lost send response. The backend stored one message and IndexedDB cleared
the acknowledged operation. Signing out from Chrome Settings revoked the
session and removed the signed-out account's seeded queue entry while
preserving the other account's entry. The bearer refresh endpoint and the
shared HTTP token refresh and retry behavior passed automated tests.

Native Linux and Windows launcher runs are deferred at the user's request.
Task 4 acceptance uses the Android and Chrome launcher results and the desktop
JVM suite on macOS.

### 5. Posts, stories, and media

- [x] Port post creation and editing, story viewing and editing, audio-post
  creation, music queues and playlists, and media playback screens. Connect
  them to the existing pickers, metadata readers, recording and playback
  adapters, and platform media renderers.
- [x] Integrate upload progress, cancellation, retries, and restart recovery
  wherever supported. Verify private and group attachments, profile media,
  posts, and stories against the existing multipart and replay contracts.
- [x] Record platform capability limits and decide the supported fallback for
  permission denial, unsupported media, and interrupted uploads before
  accepting each affected flow. See [media fallbacks](kmp-media-runtime.md#media-fallbacks).

Verification (macOS host, disposable local backend):

- Chrome used the development launcher to publish an image post. After an
  intercepted successful response, retry reused the operation ID and the
  server returned the original post ID. Chrome also published an image story
  with a mention, opened the story viewer, published an audio post, saved it
  to the playlist, and emitted a browser audio playback event. A separate
  Chrome story edit applied zoom, a drawing stroke, and a text overlay.
  The backend returned a portrait JPEG with the edits visible. A multipart
  post edit retained the existing attachment and added a second one. A
  profile image retry reused its replay key and returned the same profile.
  Chrome retrieved the image from the backend. Posts, edited stories, and
  profile media recovered after reload using their original replay keys and
  server results. Canceling an in-flight post upload kept the draft and
  allowed a retry with the same key. Private and group attachments recovered
  after reload, received socket acknowledgments, and returned the original
  file bytes.
- The Android API 37 emulator staged an image post while offline. After
  app restart and connectivity restoration, the backend recorded one post
  and one receipt for the staged replay key. Denying photo access returned
  to the draft. Granting access let the same screen open the photo picker.
  Four Android instrumentation tests passed for Media3 playback, microphone
  recording, video story export, and reopening persisted media submissions.
- The Flask route suite verified multipart replay for private and group
  attachments, profile media, new and edited posts, music posts, and stories.
  The browser session suite verified media route identity and rejected writes
  with a missing origin or mismatched account. Backend commit `9320e63`
  applies the existing browser session middleware to these media routes.
- Both shared architecture checks passed. The Android debug APK and Chrome
  development bundle built successfully. Android passed 53 unit tests,
  desktop JVM on macOS passed 92 tests, and Chrome/Wasm passed 84 tests.
  The desktop suite reopened staged media and verified that the original
  bytes and replay key survive without crossing accounts or upload types.
  Native Linux launcher verification follows the Task 4 deferral.

### 6. Platform behavior and release verification

- [x] Complete Android notification tap routing across cold and warm starts,
  API 33+ permission denial and grant, and crash queue and restart checks.
- [ ] Verify the iOS APNs, background retry, and crash-reporting adapters.
  Confirm device enrollment, permission handling, notification routing, and
  crash queue recovery with a signed iPhone.
- [x] Run end-to-end checks against a local backend on Android and iOS.
  Verify signup and sign-in, session restoration, feed and search, account
  operations, private and group messages, media, and logout through each
  normal launcher.

Task 6 verification on macOS ARM64 with JDK 17, Gradle 8.11.1, and a
disposable Flask, Redis, and SQLite backend. Client implementation and
Android completion are in `b505ee7`.

- Android API 37 verified notification permission denial and grant, channel
  posting, and one-time group URI consumption. A real system-shade tap
  opened the group conversation from a stopped process. The posted activity
  and private notification intents opened their destinations in the running
  activity. The isolated app signed in through its normal launcher. A crash
  report staged with the backend unavailable survived a process restart. The
  backend recorded one event and the app removed the accepted report.
- Chrome 158 launched the Wasm app, signed in through the login screen,
  loaded the live feed, search, profile, and private and group history, and
  published an image post whose retry reused the original replay key and
  result. The launcher also published an audio post. Settings logout revoked
  the browser session and returned to login. The service worker registered in
  the normal launcher. A localhost fixture
  verified stable crash event IDs after HTTP 503 and page close, deletion
  after HTTP 201, and service-worker execution through a DevTools-dispatched
  Background Sync event with the app tab closed.
- The desktop launcher records uncaught exceptions in the existing Room crash
  queue and supports a headless `--retry-crash-logs` invocation for a bounded
  upload batch. Linux can schedule it through the user units in
  [scripts/linux](../scripts/linux). The units expect the Compose distribution
  under `~/.local/opt/secmessage` and the same `APP_BASE_URL` and
  `XDG_DATA_HOME` as the launcher in
  `~/.config/secmessage/background.env`, when those settings are needed.
  The macOS desktop JVM suite verified reopening and uploading a queued
  report with its original event ID.
- `checkDomainBoundaries` and `checkSharedUiBoundaries` passed. The Android
  debug and test APKs built. All 53 Android unit tests, 93 desktop JVM tests,
  and 84 Chrome/Wasm tests passed.
- The Chrome service worker handles typed push destinations for private chats,
  groups, and activity. It uses generic notification text and checks the
  current browser account before display and on click. The payload has an
  `account`, a `kind` of `private`, `group`, or `activity`, and a
  `sender` or numeric `groupId` where needed. An optional `eventId` sets the
  notification replacement tag. Run `node --test scripts/verify-browser-notifications.cjs`
  to check the handler. A Chrome 158 DevTools-dispatched push posted the
  generic notification after the app tab closed. Backend commit `ef4899d`
  adds the browser-session subscription API and revokes subscriptions at
  logout or session replacement. Backend commit `428efc9` queues and encrypts
  push notifications from private, group, and activity events. All 17
  browser-session and Web Push tests, 10 async tests, and 45 socket tests passed.
  A disposable Chrome 158 profile registered a real subscription through Flask
  and displayed a provider-delivered notification after the fixture tab closed.
  The normal Wasm launcher includes opt-in and opt-out in Settings. Its build,
  architecture checks, Wasm browser suite, and six focused JavaScript tests
  passed. Repeat the opt-in smoke through the Compose Settings screen during
  full launcher verification.
- The mobile toolchain uses Kotlin 2.2.21 and Core Foundation Keychain
  interop for Room 2.8.4. The checked-in SecMessage scheme built the iOS
  simulator app with Xcode 27.2. The Android debug and test APKs rebuilt and
  the Android unit suite and shared boundaries passed. Backend APNs tests
  verified authenticated account binding, revocation, signed HTTP/2 alert
  requests, and cleanup on HTTP 410. The paired physical iPhone was
  unavailable during the mobile pass.
- The Android API 37 emulator exercised the normal launcher against the local
  backend. A new account registered, signed in, and reached the feed. The
  fixture account found the iOS fixture account through search, restored its
  session after a process restart, and opened its profile and settings. Both a
  private and a group message reached the Sent state. Logout persisted across
  relaunch. All 53 Android unit tests and 16 Android instrumentation tests
  passed, including media and storage checks.
- On the iPhone 17 Pro simulator (iOS 26.5, Xcode 27.2), all 83 Kotlin/Native
  tests passed, including iOS notification destination parsing, staged-media
  recovery, and crash queue retry with a stable event ID. Both shared
  architecture checks and both backend APNs tests passed. Xcode launcher tests
  verified signup with key-backup confirmation, sign-in, feed, search, profile
  settings, session restoration, and logout. The iOS launcher imported the
  fixture account's key backup, sent a private and a group message, and
  displayed both in conversation history. The backend persisted both messages.
  The iOS launcher also recorded and published an audio post, then played it
  from the author's profile. The backend stored the recording as `audio/mp4`,
  and the Android launcher played the same clip from the author's profile.
  An iPhone 17 simulator granted notification permission and displayed a
  `simctl push` alert for the signed-in fixture account. Opening it from
  Notification Center brought the app forward to the expected group ID.
  Task 7 covers opening the Members screen after the notification tap.
  The arm64 iPhone build compiled with the iPhoneOS 27.2 SDK. Xcode could
  reach the simulator, but the paired iPhone was unavailable and the host
  had no installed development provisioning profile. The device pass needs
  a profile with sandbox push enabled for `com.sec.message.ios`, a backend
  URL reachable from the iPhone, and sandbox APNs provider configuration.
  The local launcher fixture listens on loopback and has no APNs provider
  configuration.

### 7. iOS bring-up and mobile regression verification

- [x] Resolve the Kotlin/Native and Room ABI mismatch and build the iOS host
  with shared storage, networking, and platform services.
- [x] Verify startup, Keychain, Room, crypto, realtime, and media on the iOS
  simulator. Exercise notification routing through the group Members screen.
- [x] Build the unsigned arm64 iPhone app and run the Android debug build,
  Android unit tests, and shared architecture checks.

Task 7 verification ran on macOS 27.0 ARM64 with Xcode 27.2, JDK 17, and
Gradle 8.11.1.

- `:composeApp:iosSimulatorArm64Test` passed all 83 tests on the iPhone 17 Pro
  simulator (iOS 26.5). The tests verified Room outbox persistence across
  reopen, legacy and current ciphertext, and authenticated events over both
  WebSocket and polling against a local Socket.IO fixture. The AVPlayer PCM
  smoke also passed inside the booted iPhone 17 simulator.
  [Playback test command](kmp-media-runtime.md#verification).
- Three SecMessage `xcodebuild test` launcher tests passed on the iPhone 17
  Pro simulator against a disposable Flask, Redis, and SQLite backend.
  They covered startup, signup and key backup, Keychain session restoration,
  feed and search, private and group messages, audio recording and playback,
  and logout across relaunch. The backend persisted the messages and the
  audio post.
- The simulated push launcher test passed on the iPhone 17 simulator. The
  alert opened the expected group from Notification Center. Both fixture
  members appeared when the test opened Members, and Back returned to the
  conversation. Supplying the shared UI effect adapter fixed the crash on
  that route.
- The SecMessage scheme built an unsigned arm64 app against the iPhoneOS
  27.2 SDK. Android `:androidApp:assembleDebug`, all 53 tests in
  `:androidApp:testDebugUnitTest`, `checkDomainBoundaries`, and
  `checkSharedUiBoundaries` passed.

## Completion gates

- [x] Verify the real app through the Android and iOS launchers. Record
  per-target results and any remaining platform-specific gaps.
- [ ] Verify APNs enrollment and delivery, background retry, and crash queue
  recovery on a signed physical iPhone as specified in Task 6.
- [x] Verify shared compilation and required tests on every claimed target.
  Record the exact host, target, and test environment for each result.
- [x] Confirm compatibility with existing database migrations, secure-storage
  keys, crypto payloads, route arguments, server wire shapes, and multipart
  uploads. Keep shared UI and domain boundary checks passing.
- [x] Associate every completed task with a scoped commit and verification
  evidence.

The paired iPhone was unavailable, and Xcode had no development provisioning
profile installed. The signed-device pass needs the connected iPhone, a
development profile with Push Notifications for `com.sec.message.ios`, and
a backend reachable from the device with the sandbox APNs worker configured.
[iOS device setup](../README.md#run-ios-in-xcode).

### Mobile verification record

The mobile snapshot in `f0b0bc9` was tested on macOS 27.0 ARM64 with JDK 17,
Gradle 8.11.1, and Xcode 27.2. Launcher tests used a disposable Flask,
Redis, and SQLite backend.

- **Android.** `:androidApp:assembleDebug` and
  `:androidApp:assembleDebugAndroidTest` built, and
  `:androidApp:testDebugUnitTest` passed all 53 tests. All 17
  instrumentation tests passed on the API 37 emulator using
  `adb shell am instrument -w -r` and the isolated debug app
  `com.sec.message.mobileqa`. The launcher signed in, loaded the feed,
  found the iOS fixture account through live search, and restored its
  session after a force-stop. Task 6 records the broader Android flows.
- **iOS.** `:composeApp:iosSimulatorArm64Test` passed all 83 tests on
  iPhone 17 Pro (iOS 26.5), with live Socket.IO WebSocket and polling
  checks enabled. The AVPlayer smoke passed on iPhone 17. SecMessage
  `xcodebuild test` passed three launcher tests on iPhone 17 Pro and the
  simulated notification test on iPhone 17. The backend persisted the
  private message, group message, and audio post. The SecMessage scheme
  built unsigned arm64 with the iPhoneOS 27.2 SDK and
  `CODE_SIGNING_ALLOWED=NO`.
- **Compatibility.** Room opened the exported version 13 schema at
  version 14, preserved private and group messages and both queues, and
  supported reads and writes to the new conversation history cache.
  Android kept its `sec_message` encrypted preference store and existing
  keys. The iOS launcher restored its Keychain session. Crypto fixtures,
  notification routes and arguments, request serialization, and
  `checkDomainBoundaries` and `checkSharedUiBoundaries` passed.
- **Backend.** On Python 3.12, 52 focused tests passed at `74a4726`.
  Coverage included Socket.IO, APNs server behavior, multipart replay
  through the upload endpoints, and native attachment account binding.

### Task commit references

The task sections above record the verification for each commit.

| Task | Client commits | Backend commits |
| --- | --- | --- |
| 1. Shared app shell | `22e3a5c`, `559fd65` | `deab63a` |
| 2. Authentication and sessions | `6aa8810` | `0546899` |
| 3. Feed, search, and accounts | `e01d2f3`, `c74b292` | `30f4524` |
| 4. Private and group messaging | `c8ac036`, `d225808`, `023051d`, `d2dd135` | `34ffb66`, `682fdd0` |
| 5. Posts, stories, and media | `5757581` | `9320e63` |
| 6. Verified platform behavior | `b505ee7`, `f0b0bc9` | `74a4726` |
| 7. iOS bring-up and mobile regression | `f0b0bc9` | |

## Deferred web and desktop release work

Prioritize getting iOS and Android ready for release. Resume web and desktop
release work after the mobile release checks pass. The macOS and Windows
desktop builds and end-to-end runs each need their own verification, with
results tracked independently of Linux.

## Completed foundations and evidence

- **Module and architecture groundwork.** The KMP project uses
  `:androidApp` and `:composeApp`, with shared contracts for navigation,
  networking, persistence, crypto, and platform effects. Android domain and
  shared UI boundary checks passed. See `f6b4c68`, `4b72c84`, and `4d18fdb`.
- **Shared UI and state.** Auth screens and several dialogs are shared.
  Search, activity notifications, group pickers and member lists, and other
  platform-light screens have shared content. The Android route graph still
  supplies the feature wrappers and orchestration. See `4bbf44c`.
- **Persistence, crypto, realtime, and media.** Shared services and platform
  adapters landed, including Room, secure storage, Socket.IO transports,
  multipart uploads, media pickers, playback, recording, and retries.
  See `784f46e`, `4ab6f56`, `a3c8a61`, and `38dd49d`.
  [Media and uploads](kmp-media-uploads.md) ·
  [Media runtime, retries, and verification](kmp-media-runtime.md)
- **Android startup and dependency cleanup.** Task 14’s implementation was
  committed in `22e3a5c`. Task 15 removed obsolete dependencies and sensitive
  logging in `2a199bc`. The instrumentation runner was restored in `4cd68e9`.
- **Recorded verification.** The Linux and Android pass in `2cc51c8` recorded
  Android debug and instrumentation APK builds, 56 Android unit tests, nine
  API 29 instrumentation tests, a passing Linux desktop suite, and 73
  Chrome/Wasm tests. The focused local Socket.IO fixture and three upload
  replay tests passed. Android cold startup and opening the crash report
  screen were observed. The checklist above tracks the remaining runtime
  scenarios.
- **Launcher verification.** Linux and Chrome now open the shared account
  shell. The original Search preview served as initial launcher verification.
  [Android Studio launch instructions](../README.md#run-linux-and-web-in-android-studio)

The original 15-task tracker and its detailed command history are available
in Git at `22e3a5c:docs/kmp-cmp-migration-checklist.md`.
