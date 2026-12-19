# Sharing Tabby's UI and feature logic with CMP and KMP

[Issue #233](https://github.com/Goooler/Tabby/issues/233) · [Original CMP setup](https://github.com/Goooler/Tabby/pull/332) · [Android runtime constraints](../CONTRIBUTING.md#profiles-and-runtime)

## Scope and progress

Android is the only application on `migrate-cmp`. It uses the shared UI and
feature logic with its existing services and data. macOS is the first planned
additional host. Its client, runtime and distribution belong on a separate branch.

At `ca4f5715`, the project already shared Compose resources, icons, utilities
and a few model types. All 20 screens and 16 feature ViewModels lived in
`androidMain`. The branch now shares the entire screen or its reusable content
for 18 of those screens and moves 12 ViewModels into `commonMain`. Android
retains the APK repair and app access control screens. It also owns the App,
Network, Access Control and crash report ViewModels.

All ten KMP libraries (`:common`, `:core:database`, `:core:model`, `:ui` and the
six features) declare Android and JVM targets. The JVM target compiles the
libraries and runs shared tests without a window, a VPN or a running Concord
instance. It has no application entry point.

## Implementation by milestone

| Milestone | Shared in `commonMain` | Android responsibilities |
| --- | --- | --- |
| 1. [UI foundation](../ui/src/commonMain) | Theme, dimensions, icons, scaffold, progress dialogs, spacers and Navigation 3 display with per-entry ViewModels | Back dispatcher, root back stack, intent handling, previews and application wiring |
| 2. [Home and Help](../ui/home/src/commonMain) | Content, routes, service transitions, warnings, traffic polling, version comparison and update states | Map broadcasts and Binder data, request VPN consent, start and stop services, supply versions, render HTML tips, open links and copy text |
| 3a. [Profiles](../ui/profile/src/commonMain) | List, creation, editing, field validation, activation rules and autosave state | Persist changes by UUID, launch the file picker and QR scanner, load external app icons |
| 3b. [Proxy](../ui/proxy/src/commonMain) | Group navigation, filtering, sorting, selection, delay tests and routing mode | Query Concord, apply session overrides and store preferences |
| 3c. [Files and providers](../ui/profile/src/commonMain) | File navigation, subscription and provider actions, progress and errors | Resolve content URIs, access files, download subscriptions and schedule updates |
| 4a. [Settings](../ui/settings/src/commonMain) | Settings list, App and Network content, override and Concord feature editors, map/set editing, validation and reset | App and VPN preferences, package queries, access control, geo file import and persistent override storage |
| 4b. [Logs](../ui/log/src/commonMain) | List and viewer, parsing, polling, export formatting and progress | Bind the capture service, format local timestamps, create documents and write files |
| 4c. [Crash reports](../ui/crash/src/commonMain) | Crash report content and actions | Read Android diagnostics, handle crash intents, repair APKs and restart the app |

### Boundaries to maintain

- Keep Android entry points thin. Most feature screens collect state and pass
  callbacks to shared content. `MainActivity` supplies `LocalNavigateBack`.
  `TabbyScaffold` also accepts an explicit back action for nested screens.
- Keep Android `:core`, `:glue` and `:service` dependencies out of shared code.
  Use small feature interfaces for stateful operations. For example,
  [HomeViewModel](../ui/home/src/commonMain/kotlin/com/github/kr328/clash/home/vm/HomeViewModel.kt)
  distinguishes service liveness, profile readiness and blocked traffic.
  [AndroidDependencies](../ui/home/src/androidMain/kotlin/com/github/kr328/clash/home/vm/AndroidDependencies.kt)
  supplies these values. The Android launcher reports a cancelled or failed
  start so the user can retry.
- Keep existing Room schemas, Binder contracts, storage formats, JNI and VPN
  lifecycle intact. When a Binder model changes, review its Android mapping
  and shared counterpart together. In particular, update
  [the override mapper](../ui/settings/src/androidMain/kotlin/com/github/kr328/clash/settings/vm/AndroidOverrideRepository.kt)
  and its Android host round-trip test when adding fields or enum values.
  Preserve unedited fields, nested DNS and sniffer settings, and map order.
- Pass only the encryption flag to the UI. Encrypted profiles remain
  unavailable for activation and refresh. Keep Android notification strings
  in sync with the shared blocked-state translations.

## Verification

The [Build workflow](../.github/workflows/build.yml) runs shared tests on
both targets in the existing unit-test job. Run the following locally.

```bash
./gradlew test testAndroidHostTest jvmTest
./gradlew :build-logic:build spotlessCheck lint androidApp:assembleDebug
./gradlew androidApp:assembleRelease
python3 .github/check_concord_apks.py
```

For device checks follow the [Concord](../CONTRIBUTING.md#bridge-and-runtime-tests)
and [VPN integration](../CONTRIBUTING.md#vpn-integration-test) instructions.
Use a dedicated emulator with no existing Tabby install for the VPN test.

### Local results

- All 23 shared tests passed on both JVM and Android host. One additional
  Android host test checks the override mapping. Regression cases include
  permission cancellation, edits during autosave, a removed proxy group, a
  stale query after node selection, leaving before overrides load, pausing
  log polling and a failed export.
- Debug and minified Release built. The ARM64, x86_64 and universal Release
  APKs passed signature, 16 KB alignment and packaged native library checks.
  Spotless, build logic, unit tests and lint passed. The lint task checks
  Android Debug and the shared Compose sources.
- On an ARM64 API 37 emulator, all 20 Concord device tests and the VPN
  integration test passed. Manual checks covered Home → Help → Back, English
  and Simplified Chinese, light and dark themes, starting without a profile,
  browsing a new file profile, rejecting and correcting a local URL subscription,
  activating it, cancelling and retrying VPN consent, switching proxy nodes
  and stopping the service.
- On the same emulator, App, Network, Override and Meta settings (now
  Concord Features) opened.
  Saving, cancelling and resetting an HTTP port override produced the expected
  value after reopening. In the ARM64 Release build, the log viewer survived
  a background and foreground cycle. Stopping capture, reopening history and
  exporting through the document picker worked. The idle capture contained
  only the timestamp header. Android Downloads added a `.txt` suffix.

### Remaining Android acceptance checks

- [ ] On a physical device, import a file through the system picker and scan a
  QR code. Cancel an import and verify that the active profile is unchanged.
- [ ] Refresh a subscription and a provider from the UI. Interrupt a transfer,
  verify the cached file remains usable, then retry and check the updated list.
- [ ] Reorder map and set entries, reopen the editor and verify their order.
  Export a nonempty log and compare its messages and timestamps with the viewer.
- [ ] Check app access control, launcher settings, shortcuts, crash reporting
  and APK recovery through their Android entry points.

## Follow-up on a separate branch

The macOS host will need application and window entry points, keyboard and
navigation behavior, platform storage, file dialogs, clipboard and link
handling, Concord integration, proxy and VPN support, packaging, signing and
distribution. The JVM checks cover shared code only. Desktop rendering and
macOS system integration remain unverified.
