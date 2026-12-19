# Concord migration plan and review guide

[Issue #488](https://github.com/Goooler/Tabby/issues/488) · [Validation report](concord-validation.md) · [Build and test instructions](../CONTRIBUTING.md#concord-android-artifacts)

**Review status as of 2026-12-19 — keep `trunk` on mihomo.** The `concord`
branch implements the 15 original migration goals. The remaining
[merge checks](#merge-checks) cover real subscriptions and physical devices.
Track upstream fixes separately from release readiness.

Use [Phases 0–3](#phase-0--build-and-packaging) to review the replacement,
[Phase 4](#phase-4--compare-release-builds) to compare behavior and
[Phases 5–6](#phase-5--android-runtime-fixes) to trace regressions to fixes.
Commit IDs refer to the `concord` branch. The validation report identifies
the builds behind each measurement.

## Scope and design decisions

Build one core per branch. Keep the existing [Kotlin facade](../core/src/main/kotlin/com/github/kr328/clash/core/Clash.kt)
and [Binder interface](../service/remote/src/main/kotlin/com/github/kr328/clash/service/remote/IClashManager.kt)
where practical. Leave unrelated renaming, a runtime core switch and build
flavors out of this migration. The comparison baseline is Tabby `e922ff8e`
with mihomo `0455d0d2`. Retain the signed baseline APKs and their hashes for
upgrade tests.

Checkmarks in #488 track the original goals. These decisions supersede the
implementation suggestions in the issue.

| Topic | Decision and consequence |
| --- | --- |
| Android binaries | Upstream closed [#27](https://github.com/concord-net/concord/issues/27) as not planned. Use the [fork release](https://github.com/Goooler/concord/releases/tag/android-v0.1.0%2B3) and check the C ABI and RPC schema on each upgrade. |
| Downloads | Replace the proposed OkHttp client with Ktor CIO. The [transport](../core/src/main/kotlin/com/github/kr328/clash/core/concord/SubscriptionHttp.kt) compiles in KMP common code. Android owns file writes and URI access. |
| Age | Retire key generation, key entry and decryption. Preserve existing Room columns and encrypted data. Users need an unencrypted copy to resume using a profile. |
| System proxy | Use a separate loopback HTTP listener. Android cannot send the proposed host credentials. Other local apps can reach this listener, so its empty user list must never apply to the ordinary mixed port. |

## Phase 0 — Build and packaging

Review `a1119942` and the [Gradle artifact checks](../core/build.gradle.kts).

- [x] Build from stable upstream tags with the [fork workflow](https://github.com/Goooler/concord/blob/trunk/.github/workflows/android-release.yaml).
  Prefix the upstream tag with `android-`, cache build inputs and skip complete
  releases. The release notes identify the upstream revision. The fork's tag
  identifies the packaging workflow. Pin the two ABI archives, `concord.h` and
  `api.json` together in the [catalog](../gradle/libs.versions.toml) and
  [checksums](../core/concord/SHA256SUMS). The pinned tag is `android-v0.1.0+3`.
- [x] Build for API 28 and newer with NDK 29. Check ELF alignment and APK
  alignment independently. Both `arm64-v8a` and `x86_64` package
  `libconcord.so`, `libconcord_tsnet.so` and `libconcord_jni.so`.
  The [APK check](../.github/check_concord_apks.py) verifies signatures, splits
  and packaged hashes. All 14 native libraries in the universal APK passed
  the 16 KiB ELF load-segment check. See [6.3](#phase-6--upgrade-recovery-and-regression-coverage) for runtime coverage.
- [x] Remove the Go Gradle plugin, mihomo submodule and old Go and JNI bridge.
  The fork still ships a Go-based Tailscale library. Compare whole APKs.

## Phase 1 — JNI and JSON-RPC

Review `08eb85b3` with the [schema-checked JNI tests](../core/src/androidTest/kotlin/com/github/kr328/clash/core/concord/ConcordSmokeTest.kt).

- [x] Bind startup, host registration, callbacks, send, close and descriptor
  adoption in [concord_jni.cpp](../core/src/main/cpp/concord_jni.cpp).
- [x] Negotiate `core.hello` and `core.init`, correlate JSON-RPC 2.0 responses,
  cancel pending requests, replenish `$/credit` and resynchronize streams
  after interruption in [ConcordClient](../core/src/main/kotlin/com/github/kr328/clash/core/concord/ConcordClient.kt).
- [x] Return the result of `VpnService.protect`, resolve UIDs and packages,
  and transfer a duplicate TUN descriptor through `concord_adopt_fd` and
  `tun.start`. [ConcordVpn](../core/src/main/kotlin/com/github/kr328/clash/core/concord/ConcordVpn.kt)
  keeps the Android descriptor across profile reloads.

## Phase 2 — Profiles and runtime

Review `5d61c6e5` and the later transport change `d8a4735e`.

- [x] Stream subscriptions and providers through [Ktor](concord-validation.md#subscription-transport-retest).
  Preserve `Tabby/<version>`, usage and interval headers, progress, custom
  headers and `content://` imports. Cancellation and empty or truncated
  responses leave the prior file intact.
- [x] Inspect the profile and merge persistent then session overrides. Preserve
  DNS, listeners and providers, isolate caches per profile and apply Android
  defaults. [Profiles.kt](../core/src/main/kotlin/com/github/kr328/clash/core/concord/Profiles.kt)
  builds and validates the result before `config.apply`. Pass host settings
  and saved selections with the overlay. Use `config.patch` for mode changes.
  Keep `clash/override.json` and clear session overrides on exit.
- [x] Map group snapshots, watches, selection and delay tests in
  [Proxies.kt](../core/src/main/kotlin/com/github/kr328/clash/core/concord/Proxies.kt).
  Persist selections and close connections that used the changed group.
  Use `provider.list` and `provider.update`, `traffic.watch` and `log.watch`,
  `network.update` and `core.releaseMemory`.
- [x] Replace full package-list pushes with [on-demand UID lookups](../core/src/main/kotlin/com/github/kr328/clash/core/concord/NativeBridge.kt).
  Invalidate cached results on package changes.

### Forwarding and shutdown

[ConcordRuntime](../core/src/main/kotlin/com/github/kr328/clash/core/concord/ConcordRuntime.kt)
serializes profile changes. Validation failures during reload preserve the last
working routes. Pause listeners and the TUN reader before applying a new
profile because a rejected apply can install a DIRECT fallback. Check
`fellBack` and await provider publication before resuming traffic.

On first-load failure, retain the VPN and allow repair or explicit stop.
Proxy-only mode stops on initial failure. On shutdown, stop the TUN reader
and engine, then close connections. Apply an idle REJECT profile to retire
DNS, controllers and provider workers. Clear runtime network state and
release memory. Keep the
last proxy subscription until cleanup ends.

## Phase 3 — Compatibility and UI

Review `119ab89a` and `d01c6ee2`.

- [x] Keep encrypted profiles off the selection and refresh paths. Expose only
  their encrypted status. Never send stored keys through Binder, UI or logs.
- [x] On API 29 and newer, advertise the per-session HTTP listener with
  `VpnService.Builder.setHttpProxy`. Verify the authenticated mixed port
  still returns HTTP 407 without credentials.
- [x] Replace the legacy stack selector with CUBIC, Reno and BBR congestion
  control. CUBIC is the default. Ignore saved legacy stack names.
- [x] Show `core.lastWarnings`, quarantined nodes and ignored options in
  [Home](../ui/home/src/androidMain/kotlin/com/github/kr328/clash/home/ui/HomeScreen.kt).
  Filter unsupported controller TLS, external UI, geodata mode and transparent
  proxy settings. Exercise packaged GeoIP and GeoSite data.
- [x] Update [contributor instructions](../CONTRIBUTING.md), [agent rules](../AGENTS.md)
  and [CI](../.github/workflows/build.yml) for the pinned artifacts and tests.

## Phase 4 — Compare Release builds

Use the same signing key, version code, guest and test profile for the
[release pair](concord-validation.md#release-pair). Probe from a separate UID.
The local SOCKS5 fixtures identify exits A and B. The direct canary answers
`DIRECT` when traffic bypasses the tunnel. See `e78d17e7` for the initial run.

| Check | Evidence and limits |
| --- | --- |
| In-place upgrade | [Profile rows, overrides, provider files and the saved exit](concord-validation.md#upgrade-and-forwarding) survived replacement. Phase 6.1 adds offline implicit cache paths. |
| Routing | Both builds exercised VPN and proxy-only starts, A/B and REJECT rules, IPv6, DNS hijacking, private bypass, allow and deny lists, and the system HTTP proxy. Subscription refresh moved B → A → B. |
| Startup and reload | The first build exposed a direct path on invalid startup. `1938e028` retained the VPN for repair. `9e3c524c` deferred the blocked signal until Android reported the VPN and its tunnel address. [Continuous probes](concord-validation.md#startup-protection-retest) distinguish pre-registration traffic from covered traffic. |
| Shutdown | Check a held TCP connection, mixed port, TUN descriptors and worker activity after stop. [Repeated runs](concord-validation.md#phase-65--repeated-starts-and-sustained-forwarding) found no retained TUN descriptors. |
| Performance | [Initial split APKs](concord-validation.md#release-performance) grew by 2.93% on ARM64 and 0.87% on x86_64. The universal APK shrank by 4.09%. The [Ktor retest](concord-validation.md#release-performance-retest) measured lower background CPU and PSS and higher local throughput. Physical battery and WAN results remain open. |

## Phase 5 — Android runtime fixes

The [FlClash integration](https://github.com/concord-net/FlClash) informed this
review. The following results come from Tabby.

| Area | Failure or cost | Change and verification |
| --- | --- | --- |
| 5.1 Network handover | Duplicate callbacks and transient loss triggered unnecessary resets. | `5b7d79d9` follows the best physical network, coalesces changes for 200 ms and retries failed updates. Reset only between different known links. [API 28–30 and 37](concord-validation.md#network-and-lifecycle-retest) covered Wi-Fi, cellular, loss and recovery. |
| 5.2 Lifecycle | Late cleanup or revocation could affect a replacement. | `d4d00c4c` serializes ownership in [ServiceRuns](../service/src/main/kotlin/com/github/kr328/clash/service/util/ServiceRuns.kt). Test rapid restarts, duplicate starts, stop during startup and takeover. |
| 5.3 TUN faults | A failed reader could leave listeners active. | `321b45a3` watches the current `engine.state` snapshot and events, rejects stale events and retires forwarding on a fault. [Injected faults](concord-validation.md#fault-recovery-and-notification-retest) preserved the descriptor and allowed reload. |
| 5.4 Notifications | Screen-off traffic refreshes caused extra work. | `95e0ecb9` reuses `traffic.watch` and pauses counters while asleep. Profile and blocked changes still appear. Waking refreshed the counter from 16 to 48 MiB. |
| 5.5 Memory | Repeated trim requests could disrupt connections. | `c58faa4a` coalesces `core.setPressure`, ignores UI-only changes and reserves `core.releaseMemory` for critical pressure during forwarding. |
| 5.6 Provider startup | A group could temporarily contain only `COMPATIBLE`, a direct fallback. | `20b031fe` subscribes before apply and waits for each external provider's first publication. [On API 28](concord-validation.md#provider-startup-retest), all six probes timed out with the origin offline and cache missing. Repair restored B. |

### Two distinct stop delays

- **Concord cleanup.** `04449ced` reproduced an [Android 11 timeout](concord-validation.md#android-11-shutdown-timeout)
  by cancelling the last `proxy.watch` or `route.watch` subscription before
  `engine.stop`. `208c0867` stops consuming events immediately and defers the
  final cancellation through cleanup. The [new order](concord-validation.md#tabby-shutdown-order)
  passed 100,000 isolated cycles and ten consecutive JNI runs. Track the
  underlying lock order in [Concord #35](https://github.com/concord-net/concord/issues/35).
- **Android service destruction.** [Tabby #398](https://github.com/Goooler/Tabby/pull/398)
  and `7cb56214` concern a roughly 6.6-second delay after `stopSelf()` on
  affected hardware. Keep UI and tile state tied to cleanup completion. A
  successful Concord shutdown test cannot establish when Android calls
  `onDestroy()` on those devices.

## Phase 6 — Upgrade, recovery and regression coverage

| Area | What changed | Evidence |
| --- | --- | --- |
| 6.1 Offline upgrade | `0c927334` respects explicit provider paths. For implicit paths prefer the Concord cache, then reuse the legacy mihomo filename within the same profile and provider kind. | [With the origin disconnected](concord-validation.md#phase-61--offline-upgrade-with-implicit-cache-paths), both proxy and rule cache hashes and the saved exit matched. |
| 6.2 Recovery | `79ec8d1f` and `27f7485a` reproduced process loss. `ff6ed2bc` separates the sticky [VPN session](../service/src/main/kotlin/com/github/kr328/clash/service/VpnSessionService.kt) from the system VPN binding in the same process. | [Release tests](concord-validation.md#automatic-recovery-retest) covered provider startup, forwarding, boot, explicit stop, revocation, takeover and invalid profiles. |
| 6.3 Page size | `48400c00` exercised a 16 KiB ARM64 guest. Both page sizes were retested after the Ktor change. | All 19 core tests passed on API 36 with 16 KiB pages and API 37 with 4 KiB pages. [Release probes](concord-validation.md#phase-63--16-kib-runtime) covered DNS, IPv6, rules, system proxy and repair. |
| 6.4 Profile matrix | `aebfde24` covers Shadowsocks, Trojan, VMess, VLESS, Hysteria2 and TUIC, four group strategies, HTTP and inline providers, YAML and MRS, Fake-IP and quarantine warnings. | [Profile commits and local rule checks](concord-validation.md#phase-64--profile-compatibility) passed. Remote protocol handshakes remain open. |
| 6.5 Sustained operation | `2a19ba23` records 100 cycles per guest and one hour of intermittent transfers on the pre-Ktor 16 KiB build. | [All 200 stops](concord-validation.md#phase-65--repeated-starts-and-sustained-forwarding) released the TUN descriptors. All 31 transfers of 64 MiB passed. |
| 6.6 VPN regression | `e11ff1a7`, `9e3c524c` and `ff6ed2bc` cover blocked startup, repair, worker death, a fresh VPN network, invalid reload and teardown. | Run the [integration test](../.github/test_concord_vpn.py) on an empty emulator. The [x86_64 CI run](https://github.com/Goooler/Tabby/actions/runs/50457741885) predates the recovery checks. The expanded test passed locally on both ARM64 guests. |
| 6.7 Core updates | `cda59a47` adds a [release checker](../.github/update_concord.py) and [draft PR workflow](../.github/workflows/concord.yml). Verify checksums, stop on C header or schema changes and skip unchanged versions. | Offline tests covered unchanged, simulated and incompatible releases. Scheduled execution and draft creation with a new compatible release remain to be observed. |

### What automatic recovery protects

A stop or revocation clears the restart marker before cleanup. A delayed
restart cannot supersede an active proxy session. Recovery uses the existing
VPN grant. The app's Auto Restart preference controls boot and package updates.

Android controls sticky restart timing. In the final Release traces, API 36
returned five direct responses during a 1.16-second gap without lockdown.
API 37 blocked 30 connections during a 1.42-second gap with zero direct
responses under lockdown. A second crash within a minute led to a 30-minute
restart delay in a separate run. For protection while the tunnel is absent,
enable Android's **Always-on VPN** and **Block connections without VPN**.

## Merge checks

Keep the migration branch separate until the remaining checks have evidence
or an explicit release decision. Record results in the [validation report](concord-validation.md#before-merging).

- [ ] Compare representative existing subscriptions on both builds. Check usable
  nodes, remote handshakes, actual exits, provider updates, implicit cache paths,
  routing and the system proxy with authentication on the mixed port. Include older database upgrades.
- [ ] Repeat Wi-Fi and cellular handovers with long-lived WAN traffic on physical
  devices. Cover loss, reconnection, repeated crashes, lockdown and vendor
  background restrictions. Include a physical 16 KiB device.
- [ ] Compare signed builds on the same hardware and workloads. Measure battery,
  CPU, PSS, throughput and APK sizes. Repeat sustained forwarding with the final
  build and inspect sockets, descriptors and worker activity after shutdown.
- [ ] Recheck Motorola XT2603-1 and affected Lenovo devices from Home, Quick
  Settings and external stop actions in both modes. Timestamp request, cleanup,
  stopped broadcast, UI and tile refresh, `stopSelf(startId)` and `onDestroy()`.
  Verify settings unlock promptly and rapid restart survives late destruction.
- [ ] Attach the final comparison, known compatibility changes and outstanding
  risks to the migration PR before merging into `trunk`.

### Follow-up when upstream releases change

- [ ] After a stable Android build includes the [TUN read fix](https://github.com/concord-net/concord/commit/fcc50791e1156c1e0f3c30a21bda3c1aa185bc82),
  inject a fatal device read after startup. Confirm that forwarding stops and
  reloading repairs the same VPN. The current pin predates the fix.
- [ ] Before removing the #35 workaround, rerun both cancel-before-stop
  reproducers against a fixed Android release and verify a fresh RPC session
  still answers.
- [ ] Observe the first scheduled [update workflow](../.github/workflows/concord.yml)
  on the default branch. Verify that a compatible release produces one tested
  draft PR and repeated checks skip it.
