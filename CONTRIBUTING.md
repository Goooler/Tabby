## Contributing to Tabby

Thank you for contributing to this project.

## Project Overview

**Tabby** is an Android proxy and VPN client written in Kotlin and Jetpack
Compose. It uses Concord for forwarding. The [migration guide](docs/concord-migration.md)
tracks the move from mihomo, the comparison builds and the remaining device tests.

- **Application ID**: `io.github.goooler.tabby`
- **Min SDK**: 28 | **Compile SDK**: 37 | **Target SDK**: 37
- **Default branch**: `trunk`

## Module Structure

```text
Tabby/
├── build-logic/  # Gradle convention plugins shared by the root project and modules
├── androidApp/   # Application shell: MainActivity, MainApplication, AppModule (Koin), BroadcastReceivers, TileService
├── core/         # Concord Android libraries, Ktor downloads and Kotlin service API
│   ├── database/ # Room KMP database, entities and DAOs
│   └── model/    # Core data models (KMP)
├── service/      # Background VPN service and profile management
│   └── remote/   # IPC interfaces via kaidl
├── common/       # Shared constants, store providers, and utility extensions; includes Android-specific helpers
├── glue/         # Dependency-injection wiring via Koin; exposes api() of core, service, common
└── ui/           # Shared UI components, theme, icons (also a library module)
    ├── crash/    # Crash reporting screen
    ├── home/     # Dashboard / tunnel toggle
    ├── log/      # Real-time logcat viewer
    ├── proxy/    # Proxy group selector
    ├── profile/  # Profile management
    └── settings/ # App settings
```

### Module dependency graph (simplified)

```text
androidApp → glue → core → common
                  │      └── model
                  ├── service → core
                  │           ├── core:database → core:model
                  │           ├── remote → core
                  │           └── common
                  └── common
androidApp → ui/*
```

## Tech Stack

| Layer      | Technology                                                               |
|------------|--------------------------------------------------------------------------|
| Language   | Kotlin 2.x                                                               |
| UI         | Jetpack Compose + Material 3, Navigation3                                |
| DI         | Koin 4                                                                   |
| IPC        | kaidl (custom AIDL generator)                                            |
| DB         | Room                                                                     |
| Network    | Ktor Client (CIO)                                                        |
| Core proxy | Concord Android release binaries                                         |
| Code style | ktfmt (Google style) via Spotless                                        |
| Build      | Gradle 9+ with Kotlin DSL, Version Catalog (`gradle/libs.versions.toml`) |

## Before You Start

- Search existing issues and pull requests before opening a new one.
- For bug reports, include steps to reproduce, expected behavior, and logs/screenshots when
  possible.
- For feature requests, explain the use case and scope clearly.

## Development Setup

1. Fork this repository.
2. Clone your fork and branch from `trunk`.
3. Install required tools:
   - JDK 21 or above
   - Android SDK (set `sdk.dir` in `local.properties`)
   - NDK `30.0.16248370` and CMake `4.1.2` for the JNI bridge
4. Create `local.properties` in the project root:
   ```properties
   sdk.dir=/path/to/android-sdk
   # Optional: skip downloading geo data files if they already exist
   # skip.downloadGeoFiles=true
   ```

## Concord Android artifacts

Gradle caches two ABI archives, `concord.h` and `api.json` from
[Goooler/concord](https://github.com/Goooler/concord/releases) as Ivy dependencies.
`:core:prepareConcord` checks the SHA-256 of `concord.h` and `api.json` against
`core/concord/SHA256SUMS`. For each ABI it checks the target and verifies
`libconcord.so` and `libconcord_tsnet.so` against the SHA-256 values in the
archive's `dist.json`. The ZIP itself has no pinned digest. CMake links
`libconcord_jni.so` to `libconcord.so`. Only the instrumentation APK includes
the RPC schema. No local Go or Rust toolchain is required.

Gradle runs `:core:prepareConcord` before CMake configuration, JNI library
merging and device test asset merging. Kotlin compilation and host tests
can run without preparing the native artifacts. To verify the downloads
separately, run `./gradlew :core:prepareConcord`.

`tabby.abis` in `gradle.properties` selects the Concord archives, NDK targets
and APK splits. For a local x86_64 emulator build, run
`./gradlew -Ptabby.abis=x86_64 androidApp:assembleDebug`.
The universal APK also contains only the selected ABIs. Use the default
ABI list for releases. The packaging check independently requires both
`arm64-v8a` and `x86_64`.

[Renovate](.github/renovate.json5) tracks stable `android-v` releases and updates only `concord` in
`gradle/libs.versions.toml`. Each update opens a draft PR with automatic merging
disabled. For a manual upgrade, change the same catalog entry.

For every Concord update, check the JNI bridge against the pinned C header
(`concord.h`) and the JSON-RPC client against the pinned schema (`api.json`).
Run the [bridge and runtime tests](#bridge-and-runtime-tests) to verify compatibility.

If either file changes, `:core:prepareConcord` fails. Review the interface changes
and adapt the bindings before updating the affected hashes in `core/concord/SHA256SUMS`.
To obtain the new hashes, substitute the proposed tag in this command.

```bash
gh release view android-v0.1.1+3 -R Goooler/concord --json assets \
  --jq '.assets[] | select(.name == "concord.h" or .name == "api.json")
        | (.digest | ltrimstr("sha256:")) + "  " + .name'
```

After building Release, run `python3 .github/scripts/check_concord_apks.py`. Both the
Build and Release workflows use this check for the two ABI splits and the
universal APK. It verifies signing, ZIP alignment and packaged library hashes.
Review the job summary for APK sizes and each library's ELF and compressed
bytes. A warning compares `libconcord.so` with the upstream size budget.
The fork checks ELF alignment before publishing.

### Profiles and runtime

Ktor CIO streams remote subscriptions and provider downloads into temporary
files. Keep HTTP behavior in `SubscriptionHttp.kt` independent of Android APIs.
`Subscription.kt` handles `content://` imports and replaces cached files only
after a complete, nonempty transfer.

Concord uses the app's private `filesDir` as its home. Geo databases live at that root.
The staging directory and each imported profile keep their own `providers/` directory.
With no explicit provider path, prefer an existing SHA-256 URL filename, then
reuse the old mihomo MD5 filename within the same profile and provider kind.
New caches use SHA-256. Explicit provider paths take precedence.
Existing persistent overrides stay in `clash/override.json`. Session overrides take
precedence and are cleared when the service exits.

In VPN mode, establish the Android TUN before the first profile read. If loading
fails, keep the descriptor and the profile and override receivers alive. Report
the blocked state separately from service liveness so users can recover or stop.
Only a successful commit starts the reader. Proxy-only startup errors stop the service.

Tabby stores the subscription snapshot and temporary Concord recipe in
`profile-snapshots/` under the Concord home. Each preparation deletes its own
pair on exit. Only the background process clears abandoned pairs at startup,
before concurrent subscription validation and profile loading can begin.
`config.validate` and `config.apply` read the same recipe via file paths.
The Android overlay must explicitly delete unsupported and host-owned settings
because a recipe retains unmodified source keys. Validation runs before switching.

If the core rejects an apply and installs its fallback, it closes existing
client connections and refuses new ones. Intercepted DNS and the core's own
downloads and probes can still run. Tabby stops listeners and the TUN reader
before committing and holds the Android VPN descriptor across reloads.
On shutdown Tabby closes connections and applies an idle REJECT profile to
retire DNS, providers and the controller. Cancel watches when their collectors
exit. The pinned core fixes
the [route subscription deadlock](https://github.com/concord-net/concord/issues/35).

External proxy and rule providers can publish asynchronously after `config.apply`.
Subscribe to `events.watch` before applying and check `provider.list` on snapshots
and events. Keep listeners and the TUN reader stopped until each listed provider
has an `updatedAt` value. A failed first load or the existing 60-second commit
timeout leaves VPN traffic blocked until reload. This also applies to providers
that no active rule or group currently uses.

### Compatibility

- Age support is retired. Keep the Room v2 columns and migration to preserve
  existing encrypted profiles and their keys. Never expose stored keys to the
  UI, logs or Binder clients. Use only the `encrypted` flag to communicate
  encryption status. Encrypted profiles cannot be selected or refreshed.
  Users can import an unencrypted copy.
- On API 29 and newer, the system proxy option adds a separate HTTP listener on a random
  loopback address and dynamic port for the VPN session. Android supplies no credentials,
  so only this listener uses `users: []`. Local apps can use it without authentication.
  Never add a global authentication exemption. The endpoint stays fixed through reloads.
- Concord has one TUN stack. The new congestion controller preference defaults to CUBIC
  and also supports Reno and BBR. Old stack names are ignored.
- Tabby filters unsupported controller TLS, external UI, geodata mode, TUN stack and
  transparent proxy settings. The home screen combines ignored options with structured
  `core.lastWarnings` results, including quarantined nodes. Use an MMDB-compatible GeoIP
  database and a DAT file for GeoSite.

### Android service lifecycle

Both foreground services pass start and stop commands to `ServiceRuns` on the
main thread. Keep runtime cleanup asynchronous. A replacement can be requested
during teardown but must wait for exclusive access to Concord. Scope revocation,
status changes and foreground shutdown to the run that owns them.

`VpnSessionService` owns the sticky foreground start and the notification.
Bind `TunService` in the same process for the lifetime of that run. Android can
unbind the VPN interface on process death without restarting that component.
Keep the system VPN binder and the always-on start entry point in `TunService`.
During sticky recovery, use the existing VPN grant. Never call
`VpnService.prepare` to reclaim a different VPN. Clear the restart marker
before cleanup on an explicit stop or revocation. The Auto Restart preference
still controls boot and package replacement. Android schedules recovery of
an active session and can defer repeated crashes.

Network changes follow the best non-VPN Internet connection selected by Android.
Coalesce callbacks for 200 ms. Only a change between two known physical networks
should request a full Concord reset. Retry failed updates while the selection holds.
Run `./gradlew :service:testDebugUnitTest` to replay handovers,
rapid restarts, revocation and late cleanup.

Each successful VPN profile commit owns an `engine.state` subscription. A reported
TUN fault retires the reader and listeners while the Android descriptor stays
open for recovery. The pinned release includes upstream commit `fcc50791`,
which retries temporary reads and reports a stopped stack. The device test
injects the fault event and uses native listeners and a socket pair to verify
cleanup and recovery. It does not trigger a real TUN read failure.

Dynamic notifications reuse the runtime's `traffic.watch` samples. Pause the
notification collector while the screen is off and continue to publish profile
changes. Keep memory pressure handling scoped to the current runtime. UI hiding
does not signal pressure. Only critical pressure calls `core.releaseMemory`
during forwarding. Manual release trims buffer pools and returns free heap
memory while keeping active outbound sessions open.

### Bridge and runtime tests

For local device tests, reuse a running emulator. Find its serial with
`adb devices` and set `ANDROID_SERIAL` to select it when several devices are connected.

Run `./gradlew :core:testDebugUnitTest` for request correlation, cancellation,
disconnects, credit, resubscription and profile overlays. Run
`./gradlew :core:connectedDebugAndroidTest` on an ARM64 or x86_64 device
to exercise JNI against the pinned release. The tests use local fixtures for subscriptions,
provider updates, selectors, latency, failed reloads and restarts. A socket pair exercises
TUN descriptor transfer and cleanup without changing device routes or requesting VPN permission.
Run `./gradlew :ui:home:testAndroidHostTest` for the dashboard state tests.

### VPN integration test

Use an existing API 31+ emulator. Replace `emulator-5554` with its serial.

```sh
./gradlew --non-interactive androidApp:assembleDebug androidApp:assembleDebugAndroidTest
python3 .github/scripts/test_concord_vpn.py emulator-5554
```

The script stops before installation if it detects Tabby or its test package,
so existing app data stays intact. Otherwise it installs both APKs, grants
VPN consent and removes both packages on exit.
It probes from the shell UID. A loopback fixture distinguishes direct requests
from requests routed through the SOCKS5 proxy and never forwards to the Internet.
The test covers blocked startup, repair, background process death, invalid live
reload, stop and restart. It terminates only the target app's worker and requires a new
worker PID, a new Android VPN network and the same SOCKS5 exit without a start
command.

## Build Commands

```bash
# Check and fix code style (required before every commit)
./gradlew spotlessApply

# Build a debug APK (required before every commit)
./gradlew androidApp:assembleDebug

# Build a release APK (don't have to run this in general developments)
./gradlew androidApp:assembleRelease

# Run all checks
./gradlew check
```

> **Note**: The first build downloads three geo database files from
> `MetaCubeX/meta-rules-dat` into `androidApp/src/main/assets/`. Set
> `skip.downloadGeoFiles=true` in `local.properties` to skip this when the
> files already exist.

## Gradle conventions

Each module applies one convention plugin from [build-logic](build-logic/src/main/kotlin).
Use `tabby.android.application` for the app, `tabby.android.library` for Android
libraries, `tabby.android.kmp` for the model and database libraries, and
`tabby.android.multiplatform` for KMP libraries with Compose.
All four apply `tabby.base` for Kotlin compiler options and `tabby.spotless`
for module formatting. The root project applies `tabby.spotless` directly so
`./gradlew :spotlessCheck` checks the root Gradle scripts
and all Kotlin sources and Gradle scripts in `build-logic`.

Both `tabby.android.application` and `tabby.android.multiplatform` apply
`tabby.compose` for the Compose plugins and
[Compose Lints](https://github.com/slackhq/compose-lints).
Run `./gradlew --non-interactive lint` to check the Android Debug variant
and the Compose KMP sources. This includes `commonMain` and `androidMain` in
`:common`, `:ui` and its feature modules.

Keep module-specific plugins, dependencies and build tasks in the module's
`build.gradle.kts`.

## Code Style & Conventions

- **Formatter**: ktfmt (Google style). Run `./gradlew spotlessApply` to fix.
  All Kotlin files in `src/**/*.kt` and `*.gradle.kts` are covered.
- **Warnings as errors**: Kotlin compilations and Android lint treat warnings
  as errors. Fix every warning before merging.
- **JVM target**: Java 21.
- **Opt-ins** applied to KMP modules:
  - `androidx.compose.foundation.ExperimentalFoundationApi`
  - `androidx.compose.material3.ExperimentalMaterial3Api`
- **Compiler flag**: `-Xcontext-sensitive-resolution`.
- **Durations** — Prefer `kotlin.time.Duration` when the API supports it.
  For example, use `withTimeout(5.seconds)` or `delay(100.milliseconds)`.
- **Tests**: Use AssertK for assertions in unit, instrumentation and build logic tests.
  Use JUnit for test discovery, rules and assumptions.
- **Imports**: No wildcard imports (star import threshold is `Int.MAX_VALUE`).
  Spotless reports each wildcard import in Kotlin and Gradle Kotlin DSL files.
  Replace these imports manually with explicit ones.
- **Dependencies**: `spotlessApply` sorts Gradle dependency declarations by
  configuration and places project dependencies before external libraries.
- **Trailing commas**: allowed in both declarations and call sites.
- **Indentation**: 2 spaces for Kotlin/Gradle, 4 spaces for C/CMake.

## Namespace Convention

Every Android module's namespace follows the pattern:

```text
com.github.kr328.clash.<module-name>
```

For example:

- `:androidApp` → `com.github.kr328.clash.app`
- `:glue` → `com.github.kr328.clash.glue`
- `:ui:home` → `com.github.kr328.clash.home`

The convention plugins derive the default namespace from the project name
in [Android.kt](build-logic/src/main/kotlin/Android.kt). The app overrides it
in [androidApp/build.gradle.kts](androidApp/build.gradle.kts).

## Dependency Injection (Koin)

- The current Koin module definition lives in `androidApp/src/main/kotlin/com/github/kr328/clash/app/di/AppModule.kt`.
- `MainApplication` starts Koin with `appModule`, so add or update DI
  bindings there unless the application startup is changed.
- UI modules should consume injected dependencies via `koinInject()` /
  `getKoin()` in Compose; avoid constructor injection in `Activity`.

## IPC (kaidl)

- The `service:remote` module defines IPC interfaces using `kaidl` annotations.
- Keep profile fields in the shared `Profile` model. In `:core:model`,
  the Android target aliases `Parcelable` to `android.os.Parcelable` and registers
  the common `@Parcelize` annotation with the compiler plugin. The JVM target
  uses an empty interface.
- kaidl 0.2.1 supports the Android type alias. Return `Profile?` and
  `List<Profile>` directly from `IProfileManager` queries. Activation only needs a UUID.
- Generated code is produced by `ksp(libs.kaidl.compiler)` at build time.
- Do not hand-edit generated files.

## Signing

- The repository ships `androidApp/release.keystore` with its credentials already
  configured in `androidApp/build.gradle.kts`.
- **Both debug and release builds** are signed automatically with this keystore;
  no extra files or manual configuration are required.
- Do **not** replace or remove `androidApp/release.keystore`, and do not commit any
  personal keystores or override signing credentials.

## String Resources / Localization

When adding or modifying string/text resources, please ensure that:
1. **Alphabetical Sorting**: All resource entries must be sorted alphabetically by their `name` keys.
2. **Single-Line Format**: Each resource entry must be written entirely on a single line (no manual line wraps or breaks), and do not modify any other unrelated lines.
3. **Complete Translations**: For any translatable content, make sure to completely supplement the internationalized translations for all supported languages in the project.

## CI / Automated Checks

Build runs on pull requests, pushes to `trunk` and manual dispatches.

| Job            | Gradle task                  | Description                              |
|----------------|------------------------------|------------------------------------------|
| `check-style`  | `spotlessCheck`              | Check formatting                         |
| `build-logic`  | `:build-logic:build`         | Build, validate and test convention plugins |
| `lint`         | `lint`                       | Check Android Debug and Compose KMP sources |
| `unit-test`    | `test :ui:home:testAndroidHostTest` | Run unit and dashboard tests       |
| `runtime-test` | `:core:connectedDebugAndroidTest` | Exercise Concord and VPN forwarding on an x86_64 emulator |
| `build`        | `androidApp:assembleRelease` | Package and verify Concord APKs          |
| `final-status` | —                            | Combine all required checks              |

Only Build runs the emulator tests. The `runtime-test` job builds x86_64
Debug and test APKs while the API 35 emulator is being prepared. The tests
start once both are ready. Release builds still cover both ABIs.

Build and the tag-triggered Release workflow
run `python3 .github/scripts/check_concord_apks.py` after packaging to check
signatures, 16 KB zip alignment, ABI splits and packaged native libraries.
Only pushes to `trunk` publish the nightly pre-release.

## Pull Request Guidelines

- Branch from `trunk`.
- Keep changes focused and small.
- Include a clear description of what changed and why.
- Run `./gradlew spotlessApply` and `./gradlew androidApp:assembleDebug` locally
  before opening a PR.
- Link related issues when applicable.
- Update docs when behavior or developer workflow changes.
