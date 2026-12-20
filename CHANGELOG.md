# Changelog

One entry per store build. The heading is the build's `build_id` without the commit part
(`<version>+<versionCode>`, the grammar the session sidecar records, see `ARCHITECTURE.md`).
The version pair lives in `gradle.properties` only. `iosApp`'s `MARKETING_VERSION` and
`CURRENT_PROJECT_VERSION` are copies, and `:composeApp:verifyIosAppVersion` fails the iOS build
when they disagree.

To cut a build:

1. Raise `monad.versionCode` in `gradle.properties` by one. Never reuse a number: App Store Connect
   burns a build number even when it rejects the delivery.
2. Set `CURRENT_PROJECT_VERSION` to the same number at all four sites in
   `iosApp/iosApp.xcodeproj/project.pbxproj` (app and `CheckInWidget`, Debug and Release).
3. Change `monad.version` and `MARKETING_VERSION` only for a new version train. A new train needs
   Beta App Review again (`TESTFLIGHT-BETA.md`, section 5).
4. Run `./gradlew :composeApp:verifyIosAppVersion`.
5. Add the entry below.
6. In Xcode's Distribute App dialog, turn OFF "Manage Version and Build Number". With it on, Xcode
   uploads the next free App Store Connect number while the app keeps recording the number from
   `gradle.properties`, and the two drift apart (see "Build numbers on App Store Connect" below).

### Build numbers on App Store Connect (sorted out 2026-11-23)

Xcode's automatic build-number management renumbered uploads, so App Store Connect numbers and the
`build_id` the app records in every session sidecar disagreed until 1.2.0+18. Mapping, from the
sidecars on S3 and the upload times in App Store Connect:

| App Store Connect | Recorded `build_id` | Note |
|---|---|---|
| 14, 15 (2026-10-28) | `1.2.0+13.g5e543a70.dirty8fbdeab7` | every tester recording up to 2026-11-23 13:43 UTC carries this id; which of 14 or 15 testers ran is not recorded |
| 16 (2026-11-23 13:40) | `1.2.0+14.g124a1298` | the entry 1.2.0+14 below |
| 17 (2026-11-23 14:52) | `1.2.0+15.g124a1298.dirty…` | uncommitted tree, internal testers only; contents not recorded |

From 1.2.0+18 on, the two numbers must be equal.

## 1.2.0+33 — 2026-12-20

- Build: Compose Multiplatform 1.8.2 → 1.13.0, AGP 8.10.1 → 9.5.3, Kotlin 2.2.0 → 2.4.21.
  1.13.0 contains the iOS paired login autofill (compose-multiplatform-core #3335) but not the
  fix that makes "Save Password" work (#3655, on `release/1.13` for 1.13.1). The iOS autofill
  behaviour of this build is not verified.
- Build: two Gradle modules (AGP 9 does not allow an application plugin in a KMP module).
  `androidApp` holds MainActivity, MonadApplication, the manifest, launcher resources, signing,
  the Firebase plugins and `pushDebugApk`. `composeApp` is a KMP library
  (`com.android.kotlin.multiplatform.library`, namespace `dev.dubec.monad.shared`) and still
  builds the iOS framework. Kotlin packages and the application id do not change.
- Build: Gradle 9.6.0, compileSdk 37.1, targetSdk unchanged (36). `iosX64` removed (CMP 1.11+
  publishes no Intel-simulator artifacts). `compose.*` accessors replaced by catalog entries.
  navigation 2.10.0, lifecycle 2.11.0, Voyager 2.2.21-1.10.3, Koin 4.2.2, SQLDelight 2.4.1,
  kotlinx-datetime 0.7.1, Coil 3.6.3 (3.7 is built with Kotlin 2.5, whose klibs 2.4 cannot read).
- Build: `androidUnitTest` is now `androidHostTest`. Tasks: `:composeApp:testAndroidHostTest`,
  `:androidApp:assembleDebug|Release`, `:androidApp:pushDebugApk`. APK path
  `androidApp/build/outputs/apk/...`, Firebase config `androidApp/google-services.json`.
- Build: Firebase BoM 33.2.0 declared for the library, because gitlive 2.1.0 declares it only in
  its debug/release runtime variants, which the single-variant library does not resolve.
- `isDebug()` on Android reads the installed app's `FLAG_DEBUGGABLE` (a KMP library has no
  BuildConfig); MonadApplication initialises ContextProvider first. `-Pmonad.apiBase` now
  generates `AndroidBuildOverrides.kt`.
- SQLDelight 2.4: write statements return `QueryResult<Long>`, so ten expression-bodied
  overrides now declare `: Unit`. kotlinx-datetime 0.7: `kotlin.time.Instant`, `LocalDate.day`,
  `month.number`.
- Known risk, open: qr-kit 3.1.3 depends on cmp-image-pick-n-crop 1.1.2, built on CMP 1.8.2. Its
  `ChooseImageOptionBottomSheet` calls a material3 `ModalBottomSheet` signature that 1.13 removed
  (iOS: partial-linkage stub; Android: method absent from the APK). Not yet shown whether a QR
  screen reaches that call. Open a QR screen on both platforms before any release.

## 1.2.0+32 — 2026-12-13

- Same app code as 1.2.0+31. A new number because +31 is already on android-latest.
- Build: `kotlin.native.jvmArgs=-Xmx4g`. With the compiler daemon off, the Kotlin/Native compiler
  runs in its own JVM with the default heap, and the Release framework link ran out of it on CI
  ("OutOfMemoryError: Java heap space", run 49152886877). `org.gradle.caching` is removed: every
  commit changes `BuildIdentity.kt`, so the cache could not hit across commits.
- CI: `build.yml` is replaced by two workflows, and no job is conditional:
  - `ci.yml`, for pushes to branches other than main (a pull request shows these runs): Android
    unit tests and debug APK, unsigned iOS Release build.
  - `release.yml`, for main when app paths change: Android unit tests, signed APK, android-latest;
    iOS build-number check, archive, TestFlight. The release builds are the check, so no commit is
    built twice.
  - Shared setup lives in `.github/actions/gradle` and `.github/actions/ios` (Kotlin/Native
    toolchain cache, Xcode pinned to 26.3).
  - A used build number now fails the iOS job before the build. It ended green before.

## 1.2.0+31 — 2026-12-13

- Android identity frame: the broadcaster now always advertises with `ADVERTISE_MODE_LOW_LATENCY`
  (about 100 ms) and `ADVERTISE_TX_POWER_HIGH`, whatever the bundle or the quest requests. On the
  11 Dec Open Day the nodes heard Android frames at a median 0.53 Hz against 14.4 Hz for iPhone,
  with RSSI only about 3 dB lower, so the loss was in the frame rate. The sidecar's
  `advertise_interval` and `advertise_tx_power` now name what went on air, not what was requested.
  Changed, not measured: the check is one Android phone next to a node.
- Approvals (operators only): a screen that lists accounts waiting for approval
  (`GET /api/admin/people/pending`) with Approve and Switch off (`POST /api/admin/people/{id}/access`).
  Home shows an Approvals entry to operators. A tapped `admin_alert` push opens it.
- Operators are asked for the notification permission when they open Approvals, because the old
  prompt came only after a first completed quest and an operator may never complete one.
- Settings: operators get a third toggle, "Approval alerts" (`notify_admin_alerts`, default on).
- Build: `org.gradle.caching=true` and a conditional CI graph. Removed again in 1.2.0+32.
- Reached android-latest (run 49152886877). Never reached App Store Connect: the iOS archive ran
  out of memory in `linkReleaseFrameworkIosArm64`.

## 1.2.0+30 — 2026-12-10

- iOS: the minimum iOS version is fixed at 17.0 for the app and the widget. It was
  `$(RECOMMENDED_IPHONEOS_DEPLOYMENT_TARGET)`, which Xcode 27 resolves to 17.0 and the CI Xcode 26.3
  to a version below the 16.1 the Live Activity needs, so the CI archive of 1.2.0+29 failed to
  compile the widget. 1.2.0+29 never reached App Store Connect.
- Meant as the first build that CI uploads (`build.yml`, jobs `ios-gate` and `ios-release`).

## 1.2.0+29 — 2026-12-10

- An event QR scanned while signed in asks before it does anything. A regular account sees the
  event name and "Join as a guest", which signs this account out on this phone; Stay is the
  default. A quest in progress refuses the switch. A guest who scans again stays as they are, so a
  second scan never makes a second guest account.
- A guest's account page shows the generated guest name and "Guest" instead of the synthetic
  e-mail, has no "Change password" (a guest has none), and warns that logging out ends the guest
  account on this phone.
- The profile is a progress page: a level with a bar to the next one, the points, runs and
  completed quests, a row of badges earned from what the account has done, and the recent quests.
  The library coverage map is gone. Accounts with measurements also see the six-week chart and
  the totals.

## 1.2.0+28 — 2026-12-09

- One QR for the event. The phone camera opens `https://monad.dubec.dev/p/<code>` in the app
  (iOS Universal Link, Android App Link; the site claims `/p/*` since 2026-12-09). A visitor
  without a session lands on "Join an event" with the code already checked: tick 16+ and the
  consent, tap Join. A fresh install runs the onboarding first (Bluetooth and camera), then the
  join screen. That onboarding skips its consent page ("What leaves this phone"): the join screen
  shows the same text with the 16+ and consent ticks. A signed-in account ignores an event link, so a scan never replaces a session.
  Without the app the link opens the site's install page, which asks for a second scan.

## 1.2.0+27 — 2026-12-09

- The quest board shows Radio hunt first, then Counting, Zone count and Fingerprint.

## 1.2.0+26 — 2026-12-09

- Guest login by event QR. The sign-in screen has "Join an event": scan the event QR (or type its
  code), see the event name and whether it is open, tick "I am 16 or older", accept the consent
  text, then Join. The server (`POST /api/auth/guest`) mints an anonymous account and answers with
  a token; no email and no password. `GET /api/auth/guest/{code}` is the preview.
- Consent page ("What leaves this phone"): the DRAFT lab-network paragraph and the "except on
  the lab network" exception are removed. The NEVER list says "No Wi-Fi data." again. Text
  version `TERMS_VERSION` = `2026-12-09`. The `join_lab_network` step is not covered by this text.
- A guest account works only while its event pass is open. After that the server answers 403
  (AUTH_014) and the app returns to sign-in at its next launch, as for any refused token.

## 1.2.0+25 — 2026-12-03

- New quest step `join_lab_network` (open-day option O1). It is voluntary: Join or Not now. The
  phone joins the access point named in the step config (`monad-link`), shows "Connected" only
  after a clock exchange with `collectord` returns, then streams MNDP data at `rate_hz` (50) with
  `payload_bytes` (200) through the later steps. `LabNetworkStream` owns its own socket, clock and
  traffic generator, so nothing reaches the illuminator fields of the sidecar. No capability gate:
  older builds show the step as an instruction card.
- The stream stops at quest end, at abandon, and when the app leaves the foreground. It leaves
  the network when the live step's server sync stays offline for `offline_leave_seconds` (20),
  because on iOS the join is system-wide and a phone with no mobile data loses the quest server.
- Every transition (`join_requested`, `joined`, `socket_open`, `connected`, `stream_started`,
  `lost`, `regained`, `left`, `failed`) is a session marker `lab_network:<kind>`, and the full list
  replaces the join step's `step_data` at quest end (`monad-lab/lab-network/v1`).
- `WifiConnectionService.connect` takes `joinOnce` (iOS `NEHotspotConfiguration.joinOnce`; this
  step uses `true` so no saved no-internet network follows a visitor home) and gains `forget`.
- Consent page: DRAFT text for the lab network, waiting for the researcher's approval.

## 1.2.0+24 — 2026-11-26

- Android: a live step's "Scan" button (the Radio hunt) no longer crashes the app. Build 23 moved
  the camera into `ScannerDialog`, and `CardScanner` bound its moko permission controller inside
  that dialog. On Android a Compose `Dialog` gives its content a wrapper context, not the Activity,
  and moko 0.20.1 `BindEffect` throws `IllegalStateException` on that. The controller is now
  created and bound in `ScanInput`, outside the dialog, and passed to `CardScanner`. iOS was not
  affected. Every Android Radio hunt run on 2026-11-26 ended as "interrupted by a crash".

## 1.2.0+23 — 2026-11-26

- The joke line (`EggLine`, the public site's footer lines) is back, at the foot of the Home quest
  board below the operator takes. Tap it for another line. It is not on the finished screen.
- Every quest camera opens full screen over the step (`ScannerDialog`): live scan, probe and
  scan_qr steps. Up to +22 it opened inline at a fixed 280–300 dp below the step's text, and the
  step had to be scrolled to see the whole camera. A probe step no longer opens the camera by
  itself: the participant taps "Scan the card". A wrong code shows its message inside the camera
  view. While the pose tracker owns the camera, probe and live steps keep their text-only hint
  inline, as before.
- No app change: the "Radio hunt" quest became `audience: public` on 2026-11-26, so every
  participant on build 20 or later sees it on the board.

## 1.2.0+22 — 2026-11-25

Deploy the backend first: `GET /api/auth/me` returns `participant_code`.

- The participant id in a recording is the account's `participant_code` (`p-` and 16 hex digits), the
  same on every phone and after every sign-in. Up to 1.2.0+21 it was the local row id, a login
  counter per phone: two people could both be `1`, and one person got a new number at each sign-in.
  It is in the sidecar, the storage path, the telemetry label and the ground-truth rows. Do not join
  recordings across this boundary by participant id. Use the account or the enrollment.
- A phone that never got a code records `local-<row id>`, so a missing code is visible and the
  recording is not lost. The code is read at sign-in and at each launch.
- The consent page says what the app sends. The old one promised "a random code" and "That is the
  whole list", and neither matched the code.

## 1.2.0+21 — 2026-11-25

This batch needs no backend change of its own, but the build carries 1.2.0+20, which does (see there).
The Study session quest was hidden on the server the same day.

- Home is the quest board. The "Scan to start" card and the "Check in" card are gone: every quest
  step that needs a code opens its own scanner. A quest card shows its time and points, with an icon
  by quest name. A foldable "About this study" card explains the measurement.
- Check in is not reachable. It and a quest share one `IdentityBroadcaster`: an open check-in made a
  quest's broadcast fail with "already broadcasting", and a check-out during a quest took the quest's
  frame off air while its markers still said it was on. `CheckInService`, `CheckInScreen`, the stored
  rows and the widget stay in the code.
- A card scanned with the phone's own camera (`/m/<CODE>`) opens the quest page instead of starting a
  run. If a quest is already open on the phone, it leads back to that quest. Before, a second start
  overwrote the pointer to the open one.
- Onboarding, quest page, marker page, Bluetooth and camera explanations and the finished screen are
  reworded. The terms page (the consent text) is unchanged.
- The joke line (`EggLine`) left Home and the finished screen.
- Removed: `ScanShortcutScreen`.

## 1.2.0+20 — 2026-11-25

Needs the backend of the same day (`live` step type, `POST /api/quest/live/{step}`).

- Live steps: the server drives the screen. The app sends what happened (a scan, an answer, a tap, a
  finished hold), polls about once a second, and draws the widgets it gets back (text, meter, stats,
  scan, number, choice, hold, button, progress). A new mechanic made of these widgets needs no new
  build. First engine: the radio hunt. Capability `quest.live.v1`; an older build is never offered
  such a quest. Code: `quests/domain/live`, `LiveAdapters.kt`, `LiveStep.kt`, `LiveWidgets.kt`,
  `CardScanner.kt`.
- Every live event is also an `annotation` marker (`live:<kind>`) in the recording. A hold writes the
  same waypoint and dwell markers as a probe. A number asked with `record: headcount` writes a
  headcount marker. The existing step types are unchanged.

## 1.2.0+19 — 2026-11-25

- A plain instruction step (start, walk_to, finish) reads two optional config keys: `button` (the
  words on its button, default "Continue") and `elapsed: true` (a count-up since the step began,
  from the step row, so it survives an app restart). Study session revision 2 uses both. Older
  builds ignore them and show "Continue".
- The probe step shows the room in words ("silent reading room") instead of the database key
  ("library-silent").

## 1.2.0+18 — 2026-11-23

Needs the backend deploy of the same day for the "runs" figure (`runs_total`) and for points on
runs an operator completes by hand.

- A refused completion is no longer offered for retry forever (monad-app#2). A 400, 403, 404, 409
  or 422 from `/complete` is final: the same local rows always rebuild the same payload, and a 409
  means the run was already closed by the server or an operator. The run is now closed on the
  phone (step rows and the active quest cleared), the recording stays queued and uploads, and the
  participant sees "Could not be sent" with the status and one OK button. A network error, a 5xx
  or a 401 keeps the old "Not sent yet / Try again" path. The 4xx body is now logged on the phone
  (`CompletionRefusedException`, rule `isFinalRefusal`, test `CompletionRefusalTest`).
- Room and zone sweeps: "What were people doing?" now starts at "Sitting" (`seated`) instead of
  "Not sure" (`unknown`). Applies to Counting and Zone count, which share the observe step. An
  answer the participant did not touch is `seated` in recordings with `build_id` 1.2.0+15 and
  later (the +15 Xcode runs of 2026-11-23 and App Store Connect 17 already have it) and `unknown`
  up to 1.2.0+14: do not compare the `activity` field across that boundary.
- Home: the quest list starts with Counting, Zone count, Fingerprint in that order; the rest keep
  the server's order (`HomeScreenModel.PINNED`).
- Points are shown where a participant looks. Home's header shows the earned total and the runs
  completed (`/api/me/stats` `points_total`, `quests_completed`, re-read whenever Home is shown)
  instead of the points on offer.
  The finished screen shows "+N points" from the completion's `points_earned`, which the app used
  to discard. My account shows a Points card (points, runs started, runs completed) and the quest
  history for everyone; both used to sit behind the "has a measurement" check. "Runs" reads the
  new backend field `runs_total` and is left out against a backend that does not send it.

## 1.2.0+14 — 2026-11-23

Distributed to testers as App Store Connect build 16 (commits `8a65c93`, `124a129`).

- Quest completion after an app restart (monad-app#2). A run resumed after the app was closed or
  crashed could never be submitted: the first step has no recorded start, its start fell back to
  the moment the screen reopened, which was after that step had finished, and the backend refused
  every try with 400 `steps[0].started_at`. A step with no recorded start now starts at its row's
  creation time, which is written once at quest start (`quests/domain/StepTimes.kt`, test
  `StepWindowTest`). In an uninterrupted run only the first step's start moves, and only earlier, by
  the time between tapping Start and the quest screen opening. Every other recorded time is
  unchanged. `mono_ns` and the recording are not affected.

## 1.2.0+10 — 2026-10-21

Participant-facing wording and error handling, after the first field runs of the Counting quest
(commit `a7de160`, 2026-10-18).

- Headcount sweep: every refused tap now shows its reason on screen. Before, a refusal by the replay
  or the shape check was discarded, so "Save final total" could do nothing with no message.
  A counter below the last saved total offers the correction it needs instead of a refusal.
- Headcount sweep: the seconds the instrument spends starting show as "starting", not as a failure
  that told people to restart a working run.
- Observe step: the participant chooses how many spots to read. `min_readings` is a suggestion and
  *Done* is available after the first reading. The step screen was rebuilt with short instructions,
  animated transitions and coverage chips that prefill the editable coverage reason.
- Quest start: a refused start reads the server's `reason` (`capability_missing`, `in_progress`,
  `cooldown`, `node_idle`, `window_closed`, `device_inactive`, `not_armed`). Before, every HTTP 409
  read "Already enrolled in this quest".
- Error texts on Home, quest detail and the active quest are shorter and say what to do. A failed
  submission says the data is safe on the phone.
- Home: the quest named "Counting" is listed first. The other quests keep the server's order.
- New `EggLine` component: one line from the public site's footer jokes, tap for another.
- Dwell panel strings (`meta_held_still`, `meta_step`, `meta_panels`) shortened in English and Slovak.
- CI: the build workflow runs on the latest Ubuntu LTS runner (commit `fc3cb39`, 2026-10-17).

Uncommitted in the tree when this entry was written (2026-10-21), and part of this build only if it
is committed before the archive:

- Observe step: the selected room shows on every sweep screen after Start ("Counting: <room>", the
  saved badge and the coverage question) when the quest offers more than one room. A mis-tapped
  room was invisible after Start (2026-10-20, a silent-room count filed as the open room).

## 1.2.0+9 — 2026-09-28

Build number raised with the monorepo restructure (commit `f4a6ca4`). No itemised notes exist for
this build. Read the commit for its contents.

## 1.2.0+8 — 2026-09-20

- iOS: the `CLLocationManager.headingAvailable()` reference is deleted, which removes the two
  location purpose-string warnings from build 7. The iOS handset descriptor no longer reports a
  `heading` sensor fact. `magnetometer` still reports the same physical fact.
- Quest polishing (commit `2b0d8ee`).

## 1.2.0+7 — 2026-09-19

First build accepted by App Store Connect (commit `88766b6`).

- iOS: `NSNearbyInteractionUsageDescription` added (ITMS-90683).
- Build 6 was rejected at processing for three missing purpose strings. Its number is burned.

## 1.2.0+5 — 2026-08-10

- One version for the whole application. Before, `AppConfig.APP_VERSION`, Android and iOS each
  declared a different version. `1.2.0` / `5` is the smallest pair at or above all three on both
  stores (commit `12c9607`).
