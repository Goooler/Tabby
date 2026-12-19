# Sharing Tabby's UI and feature logic with CMP and KMP

[Issue #233](https://github.com/Goooler/Tabby/issues/233) · [Original CMP setup](https://github.com/Goooler/Tabby/pull/332) · [Android runtime constraints](../CONTRIBUTING.md#profiles-and-runtime)

## Scope of `migrate-cmp`

Move reusable Compose UI and feature logic from `androidMain` to `commonMain`
in the existing libraries. Android remains the only application on this branch.
It must use the shared implementation with its existing services and data.

**First milestone** — Android renders Home and Help from shared composables.
Shared tests exercise the dashboard state transitions without an Android
service, a VPN permission prompt or a running Concord instance.

**Completion criteria** — Each feature below uses shared UI and logic where
applicable. Android adapters handle platform effects. The shared libraries
compile independently of Android APIs, and the existing Android workflows
still pass. macOS is the first planned host after Android. Building or
running a macOS client belongs to a separate branch.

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
state. Move it together with its state, actions and portable logic. Switch
Android to the shared implementation in the same change and remove the old
copy.

## Shared code and Android adapters

| Owner | Responsibility |
| --- | --- |
| `:ui` | Theme, components, navigation helpers and layout primitives. |
| Feature `commonMain` | Composables, route keys, state, validation, transformations, action handling and portable ViewModel logic. Define small interfaces for the data and operations each feature needs. |
| `:common` and `:core:model` | Shared resources, utilities and platform-neutral values used across features. |
| Feature `androidMain` | Adapt Binder events, parcelable models, stores and activity results to shared interfaces. Keep previews and Android-only screens here. |
| `:androidApp` | Own the root back stack, intents, shortcuts, permission requests and application-level Koin wiring. |

Keep `:glue`, `:service` and the Android `:core` out of `commonMain`. Declare
direct dependencies on `:common` and `:core:model` as needed. Today
[`:glue`](../glue/build.gradle.kts) exposes them transitively on Android.
Keep Room schemas, Binder contracts, JNI, VPN lifecycle and storage formats
unchanged. Use callbacks for one-off UI effects and interfaces for stateful
operations. Test the interfaces with fakes in `commonTest`.

## Delivery order

### 1. Share the UI foundation

- [ ] Move colors, typography, dimensions, theme, spacers and progress dialogs
  to `commonMain`. Give `TabbyScaffold` an explicit back action. Resolve the
  Android back dispatcher in the host.
- [ ] Move reusable parts of `TabbyNavDisplay` into shared code. Preserve
  saveable state and per-entry ViewModels. Keep Android intent handling and
  top-level destination registration in `MainActivity`.
- [ ] Use a JVM library target to check shared code without a window or app
  entry point. Opt in `:common`, `:core:model` and `:ui` first, then each
  migrated feature. Keep target selection in the module builds so the
  convention plugin continues to work for unmigrated features.

**Verify** the libraries compile for Android and JVM. Check light and dark
themes, localized resources and back navigation in the existing Android app.

### 2. Share Home and Help end to end

- [ ] Extract [HomeContent](https://github.com/Goooler/Tabby/blob/ca4f57156677f0a75902fd84dda2b8d199106471/ui/home/src/androidMain/kotlin/com/github/kr328/clash/home/ui/HomeScreen.kt)
  and `HelpContent` with immutable state and callbacks. Replace Android
  drawable lookups with a shared asset. Move blocked-state UI text into
  Compose resources in every locale and preserve the Android notification
  resources. Inject version data, link opening and clipboard actions.
- [ ] Adapt `HomeViewModel.Dependencies` to expose Kotlin events and values.
  Map `Broadcasts.Event`, parcelable traffic and profile warnings at the
  Android boundary. Keep the VPN request `Intent` and activity result launcher
  there. Report grant, denial or failure back to the shared state machine.
  Keep service liveness, profile readiness and blocked traffic distinct.
- [ ] Share the Home and Help routes, dashboard refresh and polling logic,
  version comparison and update states. Keep package lookups, native version
  queries and opening URLs in Android adapters.

**Verify** Home → Help → Back on Android. Move the portable cases from the
[eight Home tests](https://github.com/Goooler/Tabby/blob/ca4f57156677f0a75902fd84dda2b8d199106471/ui/home/src/androidHostTest/kotlin/com/github/kr328/clash/home/vm/HomeViewModelTest.kt)
to `commonTest`. Exercise missing profiles, startup, readiness, warnings,
blocked traffic, stop and polling cancellation. Verify Android permission
denial and recovery separately.

### 3. Share profiles and proxy controls

| Order | Move to common code | Keep behind platform interfaces | Acceptance check |
| --- | --- | --- | --- |
| 3a | Profiles list, creation and properties | File picker, Android content URIs, QR scanner and persistence | Import, edit and activate a local file. Cancel or reject an invalid import without losing the active profile. |
| 3b | Proxy groups, filtering, sorting, selection, delay tests and mode | Runtime queries, session overrides and preference storage | Switch nodes, reload groups and recover when the selected group disappears. |
| 3c | Files, providers, URL subscriptions and refresh progress | File handles, cache locations and scheduled work | A failed download preserves the previous file. A successful refresh updates the shared list. |

Use stable profile IDs across routes. Keep encrypted profiles disabled and
expose only the encrypted flag. Share validation, refresh state and error
handling. Keep file access, subscription downloads and runtime calls behind
the existing Android adapters.

### 4. Share settings, logs and reusable error UI

- [ ] Move settings sections, override and Meta editors, map/set editing,
  validation and reset logic into shared code. Keep app access control,
  VPN consent, package queries and launcher settings on Android.
- [ ] Share log lists, viewing, formatting and export progress. Keep log
  capture, service binding and document creation on Android.
- [ ] Share reusable crash report content. Keep APK repair, crash intents
  and Android-specific recovery in `ui/crash/src/androidMain`.

**Verify** settings survive reopening, cancelling an edit leaves stored values
unchanged, and failed exports surface errors. Check the Android-only entries
still open from their original intents.

## Checks for each migrated feature

- Compile the library for Android and JVM. Check that shared code has no
  Android imports or dependencies on Android services. Run JVM library checks
  on the existing CI hosts without a macOS runner. For convention plugin
  changes, also run `./gradlew --non-interactive :build-logic:build :spotlessCheck`.
- Run shared state and action tests on both library targets. Use AssertK,
  `kotlin.test` annotations and coroutine test helpers in `commonTest`.
  Keep JUnit rules and the JUnit dependency in host test source sets.
- Exercise the Android screen with real adapters. Check loading, empty,
  success and error states, back navigation and lifecycle changes. Preserve
  the existing [Android checks](../CONTRIBUTING.md#build-commands) and VPN
  integration job.

## Follow-up on a separate branch

Start the macOS client once the shared libraries are ready. That work covers
the application entry point, window and keyboard behavior, platform storage,
Concord integration, proxy and VPN support, packaging, signing and distribution.
None of these tasks is required to merge `migrate-cmp`.
