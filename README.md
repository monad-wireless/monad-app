# MonadCount app

![Monad: we measure noise, you are the noise](app-store/asset-library/creative/header-universal-5244x2950.png)

[![Release](https://github.com/monad-wireless/monad-app/actions/workflows/release.yml/badge.svg?branch=main)](https://github.com/monad-wireless/monad-app/actions/workflows/release.yml)
![Kotlin Multiplatform](https://img.shields.io/badge/Kotlin_Multiplatform-2.2-7F52FF?logo=kotlin&logoColor=white)
![Compose Multiplatform](https://img.shields.io/badge/Compose_Multiplatform-1.8-4285F4)
![Platforms](https://img.shields.io/badge/platforms-iOS%20%7C%20Android-lightgrey)
[![License](https://img.shields.io/badge/license-Apache--2.0-blue)](LICENSE)

MonadCount is the participant app of a Wi-Fi sensing study at FIIT STU Bratislava. A fleet of
Raspberry Pi receivers in the faculty library records Wi-Fi Channel State Information (CSI) and
Bluetooth. The app supplies what the radios cannot know: who walked where, when, and how many
people were in the room.

The phone never records CSI. No mobile operating system exposes it.

<table>
  <tr>
    <td><img src="docs/screenshots/app-home.png" width="180" alt="Home: the open quests and the study in one sentence"></td>
    <td><img src="docs/screenshots/app-detail.png" width="180" alt="Quest detail: Radio hunt"></td>
    <td><img src="docs/screenshots/app-hot.png" width="180" alt="A live step: the Radio hunt says Hot"></td>
    <td><img src="docs/screenshots/app-privacy.png" width="180" alt="Consent: what leaves this phone"></td>
  </tr>
  <tr>
    <td align="center">Home</td>
    <td align="center">Quest detail</td>
    <td align="center">A live step</td>
    <td align="center">What leaves the phone</td>
  </tr>
</table>

<sub>From the FIIT Open Day marketing kit (December 2026), with a demo account.</sub>

## What the phone does

A phone in a session has up to four roles.

| Role | What the phone does | Why the study needs it |
|---|---|---|
| Broadcaster | Advertises a session-scoped BLE identity that the fleet's passive scan can hear | Ties a radio observation to one participant |
| Witness | Scans printed waypoint cards and holds still at surveyed points | Gives the radio data a position label |
| Counter | Records the headcounts a participant types in during a counting quest | The only channel that counts people, not phones |
| Subject | Is a body in the room | The quantity the CSI receivers sense |

Participants take part through **quests**: short scripted tasks such as a treasure hunt over
surveyed fingerprint points, a room headcount, or a live radio hunt. The backend
authors the quests. A quest that needs a sensor the phone does not have is not offered to that
phone.

**iOS is the first-class target.** A *field* session is a phone in a pocket with the screen off. A
*walk* is somebody who holds the phone, because both roles of a walk are foreground-only on iOS.
`ARCHITECTURE.md` describes both postures.

## Is it actually recording?

The failure this app guards against is not a crash. It is a session that runs to the end, reports
itself healthy, and delivered only a fraction of its data. An early overnight capture fell to
11.6 % delivery for 42 minutes and logged nothing.

So every stream carries a health state (`alive`, `degraded`, `stale`, `dead`) with time-in-state
accounting, and the app writes it into the session sidecar. "Healthy at the end" and "healthy throughout" are different claims, and
the sidecar records both.

Clock alignment is gate **G4** of the pre-registration. The analysis fits
`unix_ts_ns ≈ a·mono_ns + b` per recording session. The app evaluates the same fit on the device and
reports a failure while the operator is still in the room.

## The walk

A measurement walk records where the phone was while it advertised. ARKit world tracking gives a
session-local pose track. Scanned waypoints convert it into the building's frame: three waypoints
fix the transform and bound the drift between them.

On a LiDAR iPhone the walk also exports the room as `mesh.ply`, in the frame of the trajectory,
with ARKit's per-face labels (wall, floor, ceiling, table, seat, window, door). The ray-traced
channel simulator needs those materials. `mesh.tsv` logs when each mesh block appeared or changed,
so a moved chair is visible on the same clock as the radio data.

Two numbers matter while you walk:

- **Path length.** Forty metres of corridor that reads as four means the tracker never initialised.
- **Faces.** A mesh that stops growing means the LiDAR cannot resolve the surface. Walk that
  stretch again, slower.

## Data path

SQLite on the device, then TSV streams plus a `metadata.json` sidecar, uploaded to
`datasets/monad-app-sessions/<participant>/<session>/` through
[monad-backend](https://github.com/monad-wireless/monad-backend).

- Local data is deleted only after the server acknowledges every artefact. A failed upload keeps
  every byte and shows as unsynced.
- `metadata.json` goes last. Its arrival marks the session complete.
- A session left open by an OS kill is recovered on the next launch.

## Build

Requirements: JDK 17 (the CI version), Android Studio with the Kotlin Multiplatform plugin, and
Xcode on macOS for iOS (CI builds on `macos-15`). Android `minSdk` is 29, `compileSdk` is 37.1.

Two Gradle modules (the AGP 9 layout):

| Module | Plugins | Holds |
|---|---|---|
| `composeApp` | Kotlin Multiplatform, `com.android.kotlin.multiplatform.library` | all shared code, every `actual`, the database, the iOS framework |
| `androidApp` | `com.android.application` | `MainActivity`, `MonadApplication`, the manifest, launcher resources, signing, Firebase plugins, `pushDebugApk` |

```bash
./gradlew :androidApp:assembleDebug                    # Android
./gradlew :composeApp:compileKotlinIosSimulatorArm64   # iOS (Kotlin side)
./gradlew :composeApp:testAndroidHostTest              # unit and structural tests
open iosApp/iosApp.xcodeproj                           # iOS app, dependencies through SPM
```

Firebase is optional. It is off unless `androidApp/google-services.json` is present, so a fresh
clone builds without it.

`:composeApp:iosSimulatorArm64Test` cannot link from Gradle, because the test binary needs
`FirebaseMessaging`, which Xcode resolves through SPM. The same tests compile for Kotlin/Native
(`:composeApp:compileTestKotlinIosSimulatorArm64`) and run on the JVM.

### Versions

`monad.version` and `monad.versionCode` in `gradle.properties` are the only hand-written version.
Android derives from them, and `:composeApp:verifyIosAppVersion` fails the iOS build when the Xcode
project disagrees. `CHANGELOG.md` has one entry per store build and the release procedure.

## Configuration

The app reads its runtime configuration from the backend (`GET /api/lab/config`) and caches it.
The API base URL is in `composeApp/src/commonMain/kotlin/dev/dubec/monad/core/config/AppConfig.kt`.

iOS needs `UIBackgroundModes: location, bluetooth-central`, **Always** location authorization,
camera access and a paid developer account. "When In Use" is not enough: iOS revokes it when the
app goes to the background, which is the state a field session runs in. Each permission screen
states the consequence of refusing. The copy is in `core/domain/permissions/LabPermission.kt`.

## Tech stack

| Concern | Library |
|---|---|
| UI | Compose Multiplatform |
| Navigation | Voyager |
| Dependency injection | Koin |
| HTTP | Ktor |
| Local database | SQLDelight (migrations checked against committed snapshots) |
| BLE | Kable, CoreBluetooth |
| QR scanning | QRKit |
| Permissions | moko-permissions |
| Crash reports | Firebase Crashlytics (optional) |
| Pose and mesh | ARKit (iOS) |

## Further documentation

| File | Content |
|---|---|
| [ARCHITECTURE.md](ARCHITECTURE.md) | Feature layout, ports and enforced boundaries, the clock chain from a triangle to a CSI record |
| [CHANGELOG.md](CHANGELOG.md) | One entry per store build |
| [WALK-CONSOLE.md](WALK-CONSOLE.md) | The operator walk console |
| [TESTFLIGHT-BETA.md](TESTFLIGHT-BETA.md), [ANDROID-BETA.md](ANDROID-BETA.md) | Beta distribution |
| [DEBUGGING.md](DEBUGGING.md) | Diagnosis on device |
| [app-store/](app-store/) | Store listing, screenshots and review notes |

## Credits

This app started as the work of **Martin Vančo**. He designed and built Monad from October 2025 to
April 2026 as the mobile half of his master's thesis at FIIT STU, supervised by Jakub Dubec: the
Kotlin Multiplatform project, the screens, authentication, the quest flow, the API client, the
SQLite store, the first Wi-Fi and BLE services, the first App Store release (1.1.0) and a UDP
sender prototype. The lab instrument in this repository is built on that foundation.

Since July 2026 Jakub Dubec has developed the app further for the doctoral research on Wi-Fi CSI
crowd sensing at FIIT STU Bratislava.

## License

[Apache License 2.0](LICENSE).
