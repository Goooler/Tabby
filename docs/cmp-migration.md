# Sharing Tabby's Android UI with macOS

[Issue #233](https://github.com/Goooler/Tabby/issues/233) · [Original CMP setup](https://github.com/Goooler/Tabby/pull/332) · [Android runtime constraints](../CONTRIBUTING.md#profiles-and-runtime)

**First milestone** — Open the same Home and Help screens on Android and in
a resizable macOS window. Android keeps its live service. The desktop preview
uses deterministic sample data and clearly identifies itself as a preview.

**First usable Mac build** — Import a local profile, start a loopback proxy,
select a node, verify traffic, stop and relaunch with the selection preserved.
Show the address, port and scope of the proxy. Only apps configured to use it
will send traffic through Tabby. Defer system proxy changes, TUN and privileged
helpers to separate decisions after this flow works.

## Starting point

At `ca4f5715`, `:common`, `:core:model`, `:ui` and six UI feature modules apply
the [`tabby.android.multiplatform` convention plugin](../build-logic/src/main/kotlin/tabby.android.multiplatform.gradle.kts).
It configures KMP and CMP with only an Android target. There is no
desktop application in [settings](../settings.gradle.kts).

| Already shared in `commonMain` | Still tied to Android |
| --- | --- |
| Compose strings in `:common` and all six features, including seven localized variants | Launcher assets, service messages, Android previews and some log resources |
| Tabby icons, ticker, patterns and elapsed time formatting | Theme, scaffold, navigation and all 20 `*Screen.kt` files |
| `DarkMode`, `ProxySort` and `AccessControlMode` | All 16 feature ViewModels, Binder models, stores and service operations |

Most screens already separate a `Content` composable from the code that loads
state. Move those composables in place and switch Android to the shared
implementation in the same change. Count a screen as shared once both apps
render it from the same source and exercise its actions.

## Target structure

Use Compose Multiplatform for Desktop on JVM 21 for macOS. This lets both
hosts reuse JVM code such as the RPC client while the screens stay in
`commonMain`. Add `jvm("desktop")` to each KMP
library as it joins the desktop dependency graph. Keep the existing Android
application, package identity, data and VPN lifecycle intact.

| Owner | Responsibility |
| --- | --- |
| `:ui` | Theme, components, navigation helpers and adaptive layout primitives. No feature dependencies. |
| `:ui:<feature>/src/commonMain` | Existing screens, UI state, user actions, route keys and portable ViewModel logic. Declare the smallest interface each feature consumes here. |
| `:common` and `:core:model` | Shared resources and utilities, plus platform-neutral values used by multiple features. Keep Android parcel formats in `:core`. |
| Proposed `:ui:shell` | Compose the shared root, destinations and back stack above the features. Accept platform entries and capabilities from each host. |
| `:androidApp` and feature `androidMain` | Intents, permissions, previews, Koin bindings and adapters over `:glue`, Room, Binder and the existing services. |
| Proposed `:desktopApp` | JVM entry point, window, menus, file dialogs, desktop storage and Koin bindings for preview or live services. Own the Concord child process. |

Add direct dependencies on `:common` and `:core:model` where needed. Today
[`:glue`](../glue/build.gradle.kts) exposes them transitively only on Android.
Keep `:glue`, `:service` and the Android `:core` off the desktop classpath.
Use callbacks for UI effects such as opening a link. Inject stateful services
through Koin. Hide unavailable actions and omit their routes together.

## Delivery order

Split each step into focused pull requests. Start the [Concord integration](#desktop-concord-integration)
after step 1 while the shared screens progress. Step 4 requires steps 2, 3a and
3b plus a working desktop runtime. Step 3c can follow the first live build.

### 1. Open a Mac window

- [ ] Opt `:common`, `:core:model` and `:ui` into `jvm("desktop")` in their
  module builds. Adding it unconditionally to `tabby.android.multiplatform`
  would enable desktop for all nine modules at once. Move UI-only dependencies
  such as Compose tooling, Navigation 3 and Koin ViewModel out of the shared
  defaults and into the modules that use them. Resolve both compile and
  runtime classpaths with the current catalog.
- [ ] Add a JVM desktop application convention in [`build-logic`](../CONTRIBUTING.md#gradle-conventions)
  that applies `tabby.base` for compiler options and formatting. Apply it to
  `:desktopApp` and declare the host OS Compose Desktop runtime and Swing
  main dispatcher in the module build.
- [ ] Move the theme, typography, colors, spacers and progress
  dialog to `commonMain`. Keep Android preview annotations separate.
  Give `TabbyScaffold` an explicit back action and retain an Android adapter
  for existing callers.

**Pass when** a Mac window renders Tabby typography, an icon and localized
text in both themes. Android still builds. Launching the desktop app must
not run Android native packaging or geo downloads.

### 2. Share Home, Help and navigation

- [ ] Enable desktop for `:ui:home`. Extract [HomeContent](https://github.com/Goooler/Tabby/blob/ca4f57156677f0a75902fd84dda2b8d199106471/ui/home/src/androidMain/kotlin/com/github/kr328/clash/home/ui/HomeScreen.kt)
  and `HelpContent` with immutable state and callbacks. Replace Android
  drawable lookups with a shared asset. Move blocked-state UI text into
  Compose resources in every locale and preserve the Android notification
  resources. Inject version data, link opening and clipboard actions.
- [ ] Adapt `HomeViewModel.Dependencies` to expose Kotlin events and values.
  Map `Broadcasts.Event`, parcelable traffic and profile warnings at the
  Android boundary. Keep the VPN request `Intent` and activity result launcher
  there. Report grant, denial or failure back to the shared state machine.
  Keep service liveness, profile readiness and blocked traffic distinct.
- [ ] Move `TabbyNavDisplay` and Home routes into common code. Add `:ui:shell`
  and extract root wiring from `MainActivity`. The module name `shell` keeps
  the generated namespace distinct from Android’s existing `.app` namespace.
  Preserve Android entry points for shortcuts, profile links, crash reports
  and unmigrated destinations.
  Register [Navigation 3 serializers](https://kotlinlang.org/docs/multiplatform/compose-navigation-3.html#recommended-serialization-approaches)
  for shared and nested stacks. Retain saveable state and per-entry ViewModels.

**Pass when** both apps navigate Home → Help → Back. Exercise missing profile,
starting, running, warnings, blocked and stopped states using fixtures. Port
the portable cases from the [eight Home tests](https://github.com/Goooler/Tabby/blob/ca4f57156677f0a75902fd84dda2b8d199106471/ui/home/src/androidHostTest/kotlin/com/github/kr328/clash/home/vm/HomeViewModelTest.kt)
to `commonTest` and run them on both targets. Keep AssertK assertions and
coroutine test helpers in `commonTest`. Use `kotlin.test` annotations there
and keep JUnit rules and the JUnit dependency from `libs.bundles.test` in
host test source sets. Verify Android permission denial and recovery
separately. Minimize and reopen the Mac window without
duplicating polling jobs.

### 3. Share the main workflows

| Order | Move to common code | Keep behind platform interfaces | Acceptance check |
| --- | --- | --- | --- |
| 3a | Profiles list, creation and properties | File picker, Android content URIs, QR scanner and persistence | Import, edit and activate a local file. Cancel or reject an invalid import without losing the active profile. |
| 3b | Proxy groups, filtering, sorting, selection, delay tests and mode | Runtime queries, session overrides and preference storage | Switch nodes, reload groups and recover when the selected group disappears. |
| 3c | Files, providers, URL subscriptions and refresh progress | File handles, cache locations and scheduled work | A failed download preserves the previous file. A successful refresh updates the shared list. |

Prioritize 3a and 3b for the first live build. Use stable profile IDs across
routes. Keep encrypted Android profiles disabled and expose only the encrypted
flag. Reuse the portable HTTP logic in `SubscriptionHttp.kt` when adding 3c.

### Desktop Concord integration

The [Android build](https://github.com/Goooler/concord/releases/tag/android-v0.1.0%2B3)
and [upstream Mac binaries](https://github.com/concord-net/concord/releases/tag/v0.1.0%2B3)
share upstream revision `62ba5f98e7de`. Its [RPC schema](https://github.com/concord-net/concord/blob/62ba5f98e7de41dc517dc0166fa4b15f241a26c4/schema/api.json)
matches the [pinned SHA-256](../core/concord/SHA256SUMS). Verify the transport
and lifecycle against a real process before relying on that compatibility.

- [ ] Prove the [desktop protocol](https://github.com/concord-net/concord/blob/62ba5f98e7de41dc517dc0166fa4b15f241a26c4/.agents/embedding.md#as-a-process-desktop)
  with a verified Apple silicon binary. Listen on a private Unix socket,
  launch Concord with its path, send the session token via stdin, authenticate
  the connection and exchange framed JSON-RPC. Test `core.hello`, `core.init`
  without Android SDK data, a stream, disconnect and process exit.
- [ ] Extract the reusable parts of [ConcordClient](https://github.com/Goooler/Tabby/blob/ca4f57156677f0a75902fd84dda2b8d199106471/core/src/main/kotlin/com/github/kr328/clash/core/concord/ConcordClient.kt)
  into a JVM library consumed by Android and desktop. Inject `ConcordTransport`
  explicitly. Keep JNI and VPN callbacks in Android. Run correlation, credit,
  cancellation, reconnect and shutdown tests against both transports.
- [ ] Give desktop its own Application Support directory, profile store,
  geo assets and provider caches. Validate before switching, wait for provider
  readiness and surface warnings. On failure keep listeners closed and offer
  repair or stop. Retain the route subscription through engine shutdown.

### 4. Ship a local proxy build for testing

- [ ] Wire Home, Profiles and Proxy to real desktop services. Exclude preview
  bindings from distribution. Reject unsupported TUN settings and prevent
  imported profiles from opening LAN listeners in this build.
- [ ] Use a local fixture with distinguishable exits. Verify a request through
  the displayed proxy reaches the selected exit, switch nodes and verify the
  new exit. Test a port conflict, invalid reload, unexpected core exit and
  restart. Stop and Quit must release the port and leave no child process.

### 5. Finish the remaining UI and prepare distribution

- [ ] Share Settings, appearance, applicable network controls, overrides,
  Meta features and map/set editors. Keep Android app access control, VPN
  consent, notifications, launcher options and recent-task behavior on Android.
- [ ] Share log lists, viewing and export actions. Feed them from
  Android log services or desktop Concord logs. Keep APK repair and Android
  crash entry points in `:ui:crash`. Reuse the report body where useful.
- [ ] Check narrow and wide layouts, keyboard focus, Escape and `⌘[`,
  scrolling, text selection, long translations and dark mode. Use the same
  destinations for compact navigation and a wide sidebar.
- [ ] Add a macOS CI job for the [packaged app](https://kotlinlang.org/docs/multiplatform/compose-native-distribution.html),
  including resources, bundled JVM and verified Concord binary. Test the
  installed app on a clean Mac. Validate Intel separately before advertising
  support. Sign nested executables and the app, notarize and verify the DMG
  before public distribution.

## Checks for every migration change

Keep the [Android checks](../CONTRIBUTING.md#build-commands) and existing
VPN integration job. For convention plugin changes, run
`./gradlew --non-interactive :build-logic:build :spotlessCheck` to validate the
plugins and check their formatting. Add desktop compilation and tests to pull requests
as soon as the target exists. Run both hosts against the same fixtures for
each migrated feature. If a screen regresses, revert its wiring independently
and keep the Android data and service contracts unchanged.

The following commands become available as the targets land.

```bash
./gradlew --non-interactive :desktopApp:run
./gradlew --non-interactive :ui:home:desktopTest :ui:home:testAndroidHostTest
./gradlew --non-interactive :desktopApp:createDistributable :desktopApp:runDistributable
```
