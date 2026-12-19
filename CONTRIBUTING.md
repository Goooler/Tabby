## Contributing to Tabby

Thank you for contributing to this project.

## Project Overview

**Tabby** is an Android proxy client written in Kotlin and Jetpack Compose.
The `concord` branch tracks the [Concord migration](https://github.com/Goooler/Tabby/issues/488).
See the [migration plan, fixes and test results](docs/concord-migration.md).
Use `trunk` for daily use while device testing is in progress.
The mihomo comparison build uses Tabby `e922ff8e` and submodule revision `0455d0d2`.

- **Application ID**: `io.github.goooler.tabby`
- **Min SDK**: 28 | **Compile SDK**: 37 | **Target SDK**: 37
- **Default branch**: `trunk`

## Module Structure

```text
Tabby/
├── androidApp/   # Application shell: MainActivity, MainApplication, AppModule (Koin), BroadcastReceivers, TileService
├── core/         # Concord Android libraries, Ktor downloads and Kotlin service API
│   └── model/    # Core data models (KMP)
├── service/      # Background VPN service and profile management
│   ├── database/ # Room database, entities, and DAOs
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
                  │           ├── database → common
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
2. Check out the migration branch with `git clone --branch concord https://github.com/Goooler/Tabby`.
3. Install required tools:
   - JDK 21 or above
   - Android SDK (set `sdk.dir` in `local.properties`)
   - NDK `29.0.14206865` and CMake `4.1.2` for the JNI bridge
4. Create `local.properties` in the project root:
   ```properties
   sdk.dir=/path/to/android-sdk
   # Optional: skip downloading geo data files if they already exist
   # skip.downloadGeoFiles=true
   ```

## Concord Android artifacts

Gradle caches two ABI archives, `concord.h` and `api.json` from
[Goooler/concord](https://github.com/Goooler/concord/releases) as Ivy dependencies.
`:core:prepareConcord` checks every artifact against `core/concord/SHA256SUMS` and verifies
both libraries against each ABI's `dist.json`. CMake links `libconcord_jni.so` to the verified
`libconcord.so`. Only the instrumentation APK includes the RPC schema. No local Go or Rust
toolchain is required.

Once the [Renovate configuration](.github/renovate.json5) reaches `trunk`, Renovate
tracks stable `android-v` releases. It groups the catalog version and both ABI
checksums in one draft PR with automatic merging disabled. The
[GitHub release attachments datasource](https://docs.renovatebot.com/modules/datasource/github-release-attachments/)
uses each current digest to find the matching ZIP in the release's `SHA256SUMS`.

Compare the proposed hashes with GitHub's [release asset digests](https://docs.github.com/en/rest/releases/assets).
Substitute the proposed tag in this example.

```bash
gh release view android-v0.1.0+3 -R Goooler/concord --json assets --jq '.assets[] | [.name, .digest] | @tsv'
```

For a manual upgrade, set `concord` in `gradle/libs.versions.toml` and copy the
two ZIP digests without `sha256:` into `core/concord/SHA256SUMS`. Prefix each ZIP
filename with `<release-tag>/` to match the catalog. Gradle checks the committed
values so a replacement asset under the same tag fails verification. Keep the
`concord.h` and `api.json` hashes pinned until you have reviewed any C and RPC
changes and adapted the bindings.

Check the Build results for both ABI splits and the universal APK. Verify the
packaged libraries against the manifests and run `zipalign -c -P 16 4 <apk>`
on each APK. The fork checks ELF alignment before publishing.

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

Tabby builds and validates the merged profile before switching. The embedded core can
install a DIRECT fallback on a rejected apply, so Tabby stops listeners and the TUN reader
before committing. It holds the Android VPN descriptor across reloads. On shutdown Tabby
closes connections and applies an idle REJECT profile to retire DNS, providers and the
controller. Keep the native `proxy.watch` subscription until cleanup finishes, even
when Android cancels the service. Removing the last route subscriber during
`engine.stop` can [deadlock Concord](https://github.com/concord-net/concord/issues/35).

External proxy and rule providers can publish asynchronously after `config.apply`.
Subscribe to `events.watch` before applying and check `provider.list` on snapshots
and events. Keep listeners and the TUN reader stopped until each listed provider
has an `updatedAt` value. A failed first load or the existing 60-second commit
timeout leaves VPN traffic blocked until reload. This also applies to providers
that no active rule or group currently uses.

### Compatibility

- Age support is retired on this branch. Keep the Room v2 columns and migration so existing
  installations retain their data. The UI receives only the encrypted flag. Encrypted profiles
  cannot be selected or refreshed. Users can import an unencrypted copy.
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
Run `./gradlew --non-interactive :service:testDebugUnitTest` to replay handovers,
rapid restarts, revocation and late cleanup.

Each successful VPN profile commit owns an `engine.state` subscription. A reported
TUN fault retires the reader and listeners while the Android descriptor stays
open for recovery. The pinned release predates upstream commit `fcc50791`, so it
can miss read failures after startup. The device test injects the fault event
and uses native listeners and a socket pair to verify cleanup and recovery.

Dynamic notifications reuse the runtime's `traffic.watch` samples. Pause the
notification collector while the screen is off and continue to publish profile
changes. Keep memory pressure handling scoped to the current runtime. UI hiding
does not signal pressure. Only critical pressure calls `core.releaseMemory`
during normal operation because it resets outbound sessions in this release.

### Bridge and runtime tests

Run `./gradlew --non-interactive :core:testDebugUnitTest` for request correlation, cancellation,
disconnects, credit, resubscription and profile overlays. Run
`./gradlew --non-interactive :core:connectedDebugAndroidTest` on an ARM64 or x86_64 device
to exercise JNI against the pinned release. The tests use local fixtures for subscriptions,
provider updates, selectors, latency, failed reloads and restarts. A socket pair exercises
TUN descriptor transfer and cleanup without changing device routes or requesting VPN permission.
Run `./gradlew --non-interactive :ui:home:testAndroidHostTest` for the dashboard state tests.

### VPN integration test

Use a dedicated API 31+ emulator with neither Tabby nor its test package
installed. Build with `./gradlew --non-interactive androidApp:assembleDebug androidApp:assembleDebugAndroidTest`
and run `python3 .github/test_concord_vpn.py emulator-5554` with its serial.
The script grants VPN consent on this guest and removes both installs on exit.
It probes from the shell UID. A loopback fixture distinguishes direct requests
from requests routed through the SOCKS5 proxy and never forwards to the Internet.
The test covers blocked startup, repair, background process death, invalid live
reload and stop. It terminates only the target app's worker and requires a new
worker PID, a new Android VPN network and the same SOCKS5 exit without a start
command.

## Build Commands

```bash
# Check and fix code style (required before every commit)
./gradlew --non-interactive spotlessApply

# Build a debug APK (required before every commit)
./gradlew --non-interactive androidApp:assembleDebug

# Build a release APK (don't have to run this in general developments)
./gradlew --non-interactive androidApp:assembleRelease

# Run all checks
./gradlew --non-interactive check
```

> **Note**: The first build downloads three geo database files from
> `MetaCubeX/meta-rules-dat` into `androidApp/src/main/assets/`. Set
> `skip.downloadGeoFiles=true` in `local.properties` to skip this when the
> files already exist.

## Code Style & Conventions

- **Formatter**: ktfmt (Google style). Run `./gradlew --non-interactive spotlessApply` to fix.
  All Kotlin files in `src/**/*.kt` and `*.gradle.kts` are covered.
- **Warnings as errors**: `allWarningsAsErrors = true` for all Kotlin
  compilations. Fix every warning before merging.
- **JVM target**: Java 21.
- **Opt-ins** applied project-wide:
  - `kotlin.uuid.ExperimentalUuidApi`
  - `androidx.compose.foundation.ExperimentalFoundationApi`
  - `androidx.compose.material3.ExperimentalMaterial3Api`
- **Compiler flags**: `-Xcontext-sensitive-resolution`, `-Xexplicit-backing-fields`.
- **Imports**: No wildcard imports (star import threshold is `Int.MAX_VALUE`).
  `ktfmt` manages ordering automatically.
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

This is enforced automatically in the root `build.gradle.kts` via
`namespace = "com.github.kr328.clash.${project.name}"`.

## Dependency Injection (Koin)

- The current Koin module definition lives in `androidApp/src/main/kotlin/com/github/kr328/clash/app/di/AppModule.kt`.
- `MainApplication` starts Koin with `appModule`, so add or update DI
  bindings there unless the application startup is changed.
- UI modules should consume injected dependencies via `koinInject()` /
  `getKoin()` in Compose; avoid constructor injection in `Activity`.

## IPC (kaidl)

- The `service` module defines IPC interfaces using `kaidl` annotations.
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
| `lint`         | `lintDebug`                  | Run Android lint on the debug variant    |
| `unit-test`    | `test :ui:home:testAndroidHostTest` | Run unit and dashboard tests       |
| `runtime-test` | `:core:connectedDebugAndroidTest` | Exercise Concord and VPN forwarding on an x86_64 emulator |
| `build`        | `androidApp:assembleRelease` | Package and verify Concord APKs          |
| `final-status` | —                            | Combine all required checks              |

Only Build runs the emulator tests. Build and the tag-triggered Release workflow
run `python3 .github/check_concord_apks.py` after packaging to check
signatures, 16 KB zip alignment, ABI splits and pinned native libraries.
Only pushes to `trunk` publish the nightly pre-release.

## Pull Request Guidelines

- Branch from `trunk`.
- Keep changes focused and small.
- Include a clear description of what changed and why.
- Run `./gradlew --non-interactive spotlessApply` and `./gradlew --non-interactive androidApp:assembleDebug` locally
  before opening a PR.
- Link related issues when applicable.
- Update docs when behavior or developer workflow changes.
