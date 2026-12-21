# Concord migration plan and review guide

[Issue #488](https://github.com/Goooler/Tabby/issues/488) · [Merge checks](#merge-checks) · [Upstream follow-up](#upstream-follow-up) · [Validation results](#validation-results) · [Build and test instructions](../CONTRIBUTING.md#concord-android-artifacts)

**Rollout on 2026-12-19.** Phases 0–5 landed on `trunk` through
[#492](https://github.com/Goooler/Tabby/pull/492)–[#497](https://github.com/Goooler/Tabby/pull/497).
[Phase 6](#phase-6--upgrade-recovery-and-regression-coverage) covers offline
upgrades, VPN recovery and release validation in [#498](https://github.com/Goooler/Tabby/pull/498).
All 15 original goals in #488 are checked. The [merge checks](#merge-checks)
track the remaining subscription and physical device coverage.

Use [Phases 0–3](#phase-0--build-and-packaging) to review the replacement,
[Phase 4](#phase-4--compare-release-builds) to compare behavior and
[Phase 5](#phase-5--android-runtime-fixes) to trace Android regressions.
The [runtime review](#runtime-review) covers RPC, DNS, overrides and memory pressure.
The [validation results](#validation-results) identify the tested APKs,
including builds from the [original series](https://github.com/Goooler/Tabby/pull/491/commits)
before the work was split into phase PRs.

## Scope and design decisions

Ship Concord as the only core. Keep the existing [Kotlin facade](../core/src/main/kotlin/com/github/kr328/clash/core/ProxyCore.kt)
and [Binder interface](../service/remote/src/main/kotlin/com/github/kr328/clash/service/remote/ICoreManager.kt)
where practical. Leave unrelated renaming, a runtime core switch and build
flavors out of this migration. The comparison baseline is Tabby `e922ff8e`
with mihomo `0455d0d2`. Retain the signed baseline APKs and their hashes for
upgrade tests.

Checkmarks in #488 track the original goals. These decisions supersede the
implementation suggestions in the issue.

| Topic | Decision and consequence |
| --- | --- |
| Android binaries | Upstream closed [#27](https://github.com/concord-net/concord/issues/27) as not planned. Use the [fork release](https://github.com/Goooler/concord/releases/tag/android-v0.1.1%2B3) and check the C ABI and RPC schema on each upgrade. |
| Downloads | Replace the proposed OkHttp client with Ktor CIO. The [transport](../core/src/main/kotlin/com/github/kr328/clash/core/concord/SubscriptionHttp.kt) compiles in KMP common code. Android owns file writes and URI access. |
| Age | Retire key generation, key entry and decryption. Preserve existing Room columns and encrypted data. Users need an unencrypted copy to resume using a profile. |
| System proxy | Use a separate loopback HTTP listener. Android cannot send the proposed host credentials. Other local apps can reach this listener, so its empty user list must never apply to the ordinary mixed port. |

## Phase 0 — Build and packaging

Review [#492](https://github.com/Goooler/Tabby/pull/492) and the [Gradle artifact checks](../core/build.gradle.kts).

- [x] Build from stable upstream tags with the [fork workflow](https://github.com/Goooler/concord/blob/trunk/.github/workflows/android-release.yaml).
  Prefix the upstream tag with `android-`, cache build inputs and skip complete
  releases. The release notes identify the upstream revision. The fork's tag
  identifies the packaging workflow. The [catalog](../gradle/libs.versions.toml)
  selects `android-v0.1.1+3` for both ABI archives, `concord.h` and `api.json`.
  Pin the [interface hashes](../core/concord/SHA256SUMS) and verify the two
  shared libraries in each archive against its `dist.json`.
- [x] Build the JNI bridge for API 28 and newer with NDK 30. Check ELF and
  APK alignment independently. Both `arm64-v8a` and `x86_64` package
  `libconcord.so`, `libconcord_tsnet.so` and `libconcord_jni.so`.
  The [APK check](../.github/scripts/check_concord_apks.py) verifies signatures, splits
  and packaged hashes. All 16 native libraries in each universal APK (Debug
  and Release) passed the 16 KiB ELF load-segment check. See
  [6.3](#phase-63--16-kib-runtime) for runtime coverage.
- [x] Remove the Go Gradle plugin, mihomo submodule and old Go and JNI bridge.
  The fork still ships a Go-based Tailscale library. Compare whole APKs.

## Phase 1 — JNI and JSON-RPC

Review [#493](https://github.com/Goooler/Tabby/pull/493) with the [schema-checked JNI tests](../core/src/androidTest/kotlin/com/github/kr328/clash/core/concord/ConcordSmokeTest.kt).

- [x] Bind startup, host registration, callbacks, send, close and descriptor
  adoption in [concord_jni.cpp](../core/src/main/cpp/concord_jni.cpp).
- [x] Negotiate `core.hello` and `core.init`, correlate JSON-RPC 2.0 responses,
  cancel pending requests, replenish `$/credit` and resynchronize streams
  after interruption in [ConcordClient](../core/src/main/kotlin/com/github/kr328/clash/core/concord/ConcordClient.kt).
  Help displays `server.version` from the active session's `core.hello` response.
  When the VPN and proxy are stopped, the background service opens a temporary
  session for `core.hello` and closes it without calling `core.init`.
- [x] Return the result of `VpnService.protect`, resolve UIDs and packages,
  and transfer a duplicate TUN descriptor through `concord_adopt_fd` and
  `tun.start`. [ConcordVpn](../core/src/main/kotlin/com/github/kr328/clash/core/concord/ConcordVpn.kt)
  keeps the Android descriptor across profile reloads.

## Phase 2 — Profiles and runtime

Review [#494](https://github.com/Goooler/Tabby/pull/494) and the [Ktor retest](#subscription-transport-retest).

- [x] Stream subscriptions and providers through [Ktor](#subscription-transport-retest).
  Preserve `Tabby/<version>`, usage and interval headers, progress, custom
  headers and `content://` imports. Cancellation and empty or truncated
  responses leave the prior file intact.
- [x] Inspect the profile and merge persistent then session overrides. Preserve
  DNS, listeners and providers, isolate caches per profile and apply Android
  defaults. [Profiles.kt](../core/src/main/kotlin/com/github/kr328/clash/core/concord/Profiles.kt)
  writes a recipe with the snapshot path and Android patch. Pass the same
  file to `config.validate` and `config.apply` so large rule sets stay out of
  JSON-RPC responses. Set host options and saved selections under `source.whole`.
  Use `config.patch` for mode changes.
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
profile. A rejected apply can install a fallback that closes existing client
connections and refuses new ones. Intercepted DNS and core-initiated traffic
remain possible. Check `fellBack` and await provider publication before
resuming traffic.

On first-load failure, retain the VPN and allow repair or explicit stop.
Proxy-only mode stops on initial failure. On shutdown, stop the TUN reader
and engine, then close connections. Apply an idle REJECT profile to retire
DNS, controllers and provider workers. Clear runtime network state and
release memory. Cancel each watch when its collector exits.

## Phase 3 — Compatibility and UI

Review [#495](https://github.com/Goooler/Tabby/pull/495).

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

Review the [startup protection change in #496](https://github.com/Goooler/Tabby/pull/496).
Use the same signing key, version code, guest and test profile for the
[release pair](#release-pair). Probe from a separate UID.
The local SOCKS5 fixtures identify exits A and B. The direct canary answers
`DIRECT` when traffic bypasses the tunnel. See `e78d17e7` for the initial run.

| Check | Evidence and limits |
| --- | --- |
| In-place upgrade | [Profile rows, overrides, provider files and the saved exit](#upgrade-and-forwarding) survived replacement. Phase 6.1 adds offline implicit cache paths. |
| Routing | Both builds exercised VPN and proxy-only starts, A/B and REJECT rules, IPv6, DNS hijacking, private bypass, allow and deny lists, and the system HTTP proxy. Subscription refresh moved B → A → B. |
| Startup and reload | The first build exposed a direct path on invalid startup. `1938e028` retained the VPN for repair. `9e3c524c` deferred the blocked signal until Android reported the VPN and its tunnel address. [Continuous probes](#startup-protection-retest) distinguish pre-registration traffic from covered traffic. |
| Shutdown | Check a held TCP connection, mixed port, TUN descriptors and worker activity after stop. [Repeated runs](#phase-65--repeated-starts-and-sustained-forwarding) found no retained TUN descriptors. |
| Performance | [Initial split APKs](#release-performance) grew by 2.93% on ARM64 and 0.87% on x86_64. The universal APK shrank by 4.09%. The [Ktor retest](#release-performance-retest) measured lower background CPU and PSS and higher local throughput. Physical battery and WAN results remain open. |

## Phase 5 — Android runtime fixes

The [FlClash integration](https://github.com/concord-net/FlClash) informed the
changes in [#497](https://github.com/Goooler/Tabby/pull/497). The results below come from Tabby.

| Area | Failure or cost | Change and verification |
| --- | --- | --- |
| 5.1 Network handover | Duplicate callbacks and transient loss triggered unnecessary resets. | `5b7d79d9` follows the best physical network, coalesces changes for 200 ms and retries failed updates. Reset only between different known links. [API 28–30 and 37](#network-and-lifecycle-retest) covered Wi-Fi, cellular, loss and recovery. |
| 5.2 Lifecycle | Late cleanup or revocation could affect a replacement. | `d4d00c4c` serializes ownership in [ServiceRuns](../service/src/main/kotlin/com/github/kr328/clash/service/util/ServiceRuns.kt). Test rapid restarts, duplicate starts, stop during startup and takeover. |
| 5.3 TUN faults | A failed reader could leave listeners active. | `321b45a3` watches the current `engine.state` snapshot and events, rejects stale events and retires forwarding on a fault. [Injected faults](#fault-recovery-and-notification-retest) preserved the descriptor and allowed reload. |
| 5.4 Notifications | Screen-off traffic refreshes caused extra work. | `95e0ecb9` reuses `traffic.watch` and pauses counters while asleep. Profile and blocked changes still appear. Waking refreshed the counter from 16 to 48 MiB. |
| 5.5 Memory | Repeated trim requests could disrupt connections. | `c58faa4a` coalesces `core.setPressure`, ignores UI-only changes and reserves `core.releaseMemory` for critical pressure during forwarding. |
| 5.6 Provider startup | A group could temporarily contain only `COMPATIBLE`, a direct fallback. | `20b031fe` subscribes before apply and waits for each external provider's first publication. [On API 28](#provider-startup-retest), all six probes timed out with the origin offline and cache missing. Repair restored B. |

### Two distinct stop delays

- **Concord cleanup.** `04449ced` reproduced an [Android 11 timeout](#android-11-shutdown-timeout)
  by cancelling the last `proxy.watch` or `route.watch` subscription before
  `engine.stop`. The [upstream fix](#route-subscription-deadlock) shipped in
  `android-v0.1.1+3`. Tabby no longer defers cancellation through cleanup.
- **Android service destruction.** [Tabby #398](https://github.com/Goooler/Tabby/pull/398)
  and `7cb56214` concern a roughly 6.6-second delay after `stopSelf()` on
  affected hardware. Keep UI and tile state tied to cleanup completion. A
  successful Concord shutdown test cannot establish when Android calls
  `onDestroy()` on those devices.

## Phase 6 — Upgrade, recovery and regression coverage

| Area | What changed | Evidence |
| --- | --- | --- |
| 6.1 Offline upgrade | `0c927334` respects explicit provider paths. For implicit paths prefer the Concord cache, then reuse the legacy mihomo filename within the same profile and provider kind. | [With the origin disconnected](#phase-61--offline-upgrade-with-implicit-cache-paths), both proxy and rule cache hashes and the saved exit matched. |
| 6.2 Recovery | `79ec8d1f` and `27f7485a` reproduced process loss. `ff6ed2bc` separates the sticky [VPN session](../service/src/main/kotlin/com/github/kr328/clash/service/VpnSessionService.kt) from the system VPN binding in the same process. | [Release tests](#automatic-recovery-retest) covered provider startup, forwarding, boot, explicit stop, revocation, takeover and invalid profiles. |
| 6.3 Page size | `48400c00` exercised a 16 KiB ARM64 guest. Both page sizes were retested after the Ktor change. | All 19 core tests passed on API 36 with 16 KiB pages and API 37 with 4 KiB pages. [Release probes](#phase-63--16-kib-runtime) covered DNS, IPv6, rules, system proxy and repair. |
| 6.4 Profile matrix | Seven protocols, four group strategies, HTTP and inline providers, YAML and MRS, Fake-IP and quarantine warnings. | [One existing subscription](#existing-subscription-and-live-exits) preserved 164 nodes, 11 selectors and 1,030 rules. AnyTLS and VLESS exits matched. The same three VMess nodes timed out on both builds. |
| 6.5 Sustained operation | [All 200 earlier stops](#earlier-start-and-stop-cycles) released the TUN descriptors. The [Phase 6 Release](#phase-6-release-endurance-test) ran for one hour on both page sizes in parallel. | All 31 transfer and routing rounds passed on API 36. API 37 completed 721 exchanges on one TCP connection. Both guests released all TUN descriptors on stop. |
| 6.6 VPN regression | `e11ff1a7`, `9e3c524c` and `ff6ed2bc` cover blocked startup, repair, worker death, a fresh VPN network, invalid reload and teardown. | The [VPN integration test](../.github/scripts/test_concord_vpn.py) passed locally on both ARM64 guests and in [API 35 x86_64 CI](https://github.com/Goooler/Tabby/actions/runs/50472559023/job/155739666919) on `ed6f93f0`. |
| 6.7 Core updates | [Renovate](../.github/renovate.json5) updates only the catalog version in a PR with automatic merging disabled. [Build](../.github/workflows/build.yml) checks the pinned interfaces and native libraries and runs the emulator tests. | Offline simulation covered an unchanged tag and `+3` to `+10`. Gradle accepted repackaged ZIPs and rejected modified libraries, headers and schemas. [#521](https://github.com/Goooler/Tabby/pull/521) changed only the catalog version and [CI](https://github.com/Goooler/Tabby/actions/runs/50706734509) rejected the changed `api.json`. |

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

## Runtime review

Compared `ff6ed2bc` with [Concord at the pin](https://github.com/concord-net/concord/tree/62ba5f98e7de41dc517dc0166fa4b15f241a26c4)
and [FlClash v0.9.7-pre.1](https://github.com/concord-net/FlClash/tree/75e06dad8d33cb9967868e1c9e45e313b7fc7b99).
Five temporary JVM tests exercised the first four cases before and after the
fixes. These inputs establish how failures occur. Their frequency on physical
devices remains unknown.

### Reproduced with controlled inputs

1. **Null RPC IDs** · `5cd46682`. Injecting an error with `"id":null` used
   to fail both the pending and next call. [ConcordClient](../core/src/main/kotlin/com/github/kr328/clash/core/concord/ConcordClient.kt)
   now logs a fixed warning and waits for the matching reply. A missing
   reply cancels the original request after 120 seconds unless the caller
   times out sooner. A separate 256-byte limit test confirmed oversized
   requests are rejected locally. The [server](https://github.com/concord-net/concord/blob/62ba5f98e7de41dc517dc0166fa4b15f241a26c4/crates/rpc/src/session.rs#L120-L149)
   usually retains short IDs even when it rejects a reply.
2. **Bursts of replies** · `5cd46682`. Without a consumer, frame 65 used
   to signal a [broken connection](https://github.com/concord-net/concord/blob/62ba5f98e7de41dc517dc0166fa4b15f241a26c4/crates/ffi/src/hub.rs#L40-L50).
   [NativeReceiver](../core/src/main/kotlin/com/github/kr328/clash/core/concord/NativeBridge.kt)
   now accepts a [200-frame burst](../core/src/test/kotlin/com/github/kr328/clash/core/concord/ConcordClientTest.kt)
   in order. Limit concurrent requests to 32 and grant stream credits
   separately. The nonblocking queue has no byte cap. Watch memory under
   cancellation storms and unusually large responses.
3. **Delayed link properties** · `eaa80b54`. A 250 ms delay after Wi-Fi
   handover published empty DNS and could [trigger fallback](https://github.com/concord-net/concord/blob/62ba5f98e7de41dc517dc0166fa4b15f241a26c4/crates/dns/src/system.rs#L115-L163).
   Following [Android's callback guidance](https://developer.android.com/reference/android/net/ConnectivityManager.NetworkCallback#onAvailable%28android.net.Network%29)
   and [FlClash's publication check](https://github.com/concord-net/FlClash/blob/75e06dad8d33cb9967868e1c9e45e313b7fc7b99/android/service/src/main/java/com/follow/clash/service/NetworkObserver.kt#L132-L154),
   [PhysicalNetwork](../service/src/main/kotlin/com/github/kr328/clash/service/runtime/module/PhysicalNetwork.kt)
   requests a snapshot after debounce if properties are pending. It waits for
   the callback if that fails. Tests cover one reset, superseded snapshots,
   explicit empty DNS and link loss.
4. **Mode changes** · `486280e1`. Holding a `config.patch` reply for 250 ms
   blocked concurrent reads for that entire interval. [ProxyCore](../core/src/main/kotlin/com/github/kr328/clash/core/ProxyCore.kt)
   now releases its monitor before waiting. The read completed while the
   reply was still withheld. Under the runtime mutex, queued patches check
   that the override is still current and reloads read the latest session.

### Platform and ABI limits

5. **Memory pressure** · `eb57e112`. On API 34–37 the framework omits
   running trim signals, MODERATE, COMPLETE and `onLowMemory()`.
   [MemoryPressure](../core/src/main/kotlin/com/github/kr328/clash/core/concord/MemoryPressure.kt)
   checks [system memory](https://developer.android.com/reference/android/app/ActivityManager#getMemoryInfo%28android.app.ActivityManager.MemoryInfo%29)
   once per coalesced background trim on those releases. Low memory raises
   pressure from 1 to 2. There is no timer. Only a critical signal requests
   `core.releaseMemory` during forwarding. Since [`8710a33a`](https://github.com/concord-net/concord/commit/8710a33a08b624f0305d8b0de62e0c90a8ecff04),
   manual release keeps active outbound sessions open. The core's memory
   watchdog can still close them when enforcing a limit.
   Level 3 was tested synthetically. [Android's reference](https://developer.android.com/reference/android/content/ComponentCallbacks2#TRIM_MEMORY_RUNNING_CRITICAL)
   describes per-app LOW and CRITICAL signals from API 38.
6. **Empty package names** · `e55e042e`. The [Android ABI](https://github.com/concord-net/concord/blob/62ba5f98e7de41dc517dc0166fa4b15f241a26c4/bins/android/src/abi.rs#L71-L86)
   starts with 223 writable bytes and only grows the allocation. The null
   destination case is unreachable with the pin. [JNI](../core/src/main/cpp/concord_jni.cpp)
   now skips zero-length copies defensively.

### Checks against the pinned core

- [Inherited TUN startup](https://github.com/concord-net/concord/blob/62ba5f98e7de41dc517dc0166fa4b15f241a26c4/crates/engine/src/engine/tun.rs#L123-L147)
  starts the listeners when the engine is stopped. The system proxy check
  uses the published [fault fields](https://github.com/concord-net/concord/blob/62ba5f98e7de41dc517dc0166fa4b15f241a26c4/crates/proto/src/types/live.rs#L374-L384).
  The separate listener remains accessible to other local apps.
- [Provider startup](#provider-startup-retest), [offline cache reuse](#phase-61--offline-upgrade-with-implicit-cache-paths),
  [shutdown order](#tabby-shutdown-order) and [session recovery](#automatic-recovery-retest)
  have separate regression checks. Keep the [Ktor tests](#subscription-transport-retest)
  and [APK checks](#phase-0--build-and-packaging) in the upgrade path.

## Merge checks

Use this checklist for the release decision. Update the [validation results](#validation-results)
when the core or the forwarding path changes. Keep emulator measurements
separate from physical device tests.

- [x] Reproduce and retest the [RPC, DNS and mode-change fixes](#reproduced-with-controlled-inputs).
- [x] Compare one [existing subscription](#existing-subscription-and-live-exits)
  across an offline upgrade and refresh. Check live AnyTLS and VLESS exits
  and the advertised system proxy.
- [x] Compare [signed APK sizes](#release-performance) and [local throughput, CPU
  and PSS](#release-performance-retest) against the mihomo baseline.
- [x] Run the [Phase 6 Release endurance test](#phase-6-release-endurance-test)
  on both page sizes and check the listeners, sockets and TUN after stop.
- [ ] Verify a working remote VMess exit. Test additional subscriptions with
  external proxy and rule providers, implicit cache paths and authenticated
  mixed ports. Include older database upgrades.
- [ ] Repeat Wi-Fi and cellular handovers with long-lived WAN traffic on physical
  devices. Cover loss, reconnection, repeated crashes, lockdown and vendor
  background restrictions. Include a physical 16 KiB device.
- [ ] Compare battery use, CPU, PSS and WAN throughput on the same physical
  hardware with matched workloads and signed builds.
- [ ] Recheck Motorola XT2603-1 and affected Lenovo devices from Home, Quick
  Settings and external stop actions in both modes. Timestamp request, cleanup,
  stopped broadcast, UI and tile refresh, `stopSelf(startId)` and `onDestroy()`.
  Verify settings unlock promptly and rapid restart survives late destruction.
- [ ] Summarize the comparison, compatibility changes and unresolved risks
  in the release notes.

## Upstream follow-up

**Checked 2026-12-21.** Tabby pins [android-v0.1.1+3](https://github.com/Goooler/concord/releases/tag/android-v0.1.1%2B3).
It packages [upstream v0.1.1+3](https://github.com/concord-net/concord/releases/tag/v0.1.1%2B3)
at `fcd534e1`. The fork tag points to packaging commit `6560bff5`.
The C header is unchanged. The new RPC schema removes `profile.build`,
`profile.outbounds` and `config.read`. Only `profile.build` was used by Tabby.
Both profile activation and shutdown now use the new `config.apply` source format.

### Route subscription deadlock

- [x] [Concord #35](https://github.com/concord-net/concord/issues/35) includes a
  standalone IPC reproducer. The `needs-info` label was removed on December 19.
  The issue was still open on December 21.
- [x] [`0c99d4d4`](https://github.com/concord-net/concord/commit/0c99d4d4eb9e71e4bee4649f52e02adb077bb42d)
  moved subscription changes off the route state lock and deferred wakeups
  until after unlocking. The first fork release with the fix is `android-v0.1.1+3`.
  [Both original reproducers and a VPN restart](#tabby-shutdown-order)
  passed without the workaround.

The [Motorola and Lenovo service destruction delay](#two-distinct-stop-delays)
and the [three VMess timeouts on both builds](#existing-subscription-and-live-exits)
remain separate investigations.

### Upstream changes included in the Android release

The [changes since the previous pin](https://github.com/concord-net/concord/compare/62ba5f98e7de41dc517dc0166fa4b15f241a26c4...fcd534e14290150415c52bff02509ad330499105)
include the following fixes. See the [Android regression results](#android-regressions-on-v0113)
for completed checks. The remaining checks are listed below.

| Area | Upstream change | Remaining check |
| --- | --- | --- |
| TUN fault reporting | [`fcc50791`](https://github.com/concord-net/concord/commit/fcc50791e1156c1e0f3c30a21bda3c1aa185bc82) retries temporary reads and reports a stopped stack. | Inject temporary and fatal reads after startup. Verify retry, blocked forwarding on failure and recovery on the same VPN. [Existing tests](#fault-recovery-and-notification-retest) inject the event only. |
| Physical handover | [`08d5aa52`](https://github.com/concord-net/concord/commit/08d5aa526c2826c1912b568f7b355cf3b318fb0e) clears gRPC and XHTTP pools on reset. | Switch Wi-Fi to cellular and back with reused connections. Check the next dial uses the new link without waiting for the old pool to time out. |
| System DNS | [`251cf101`](https://github.com/concord-net/concord/commit/251cf1013bb5d5a5a2d3fbadaa7e648c3d2fe2eb) narrows fallback to the TUN-only case. | Check platform discovery with TUN-only and mixed resolver lists. Only the former should use default nameservers. Android passes an explicit list. [#31](https://github.com/concord-net/concord/issues/31) reports macOS behavior and remains open. |
| AnyTLS | [`5e5ab754`](https://github.com/concord-net/concord/commit/5e5ab754b291f6182e2dc0e1bad60519c6c5d4e6) changes the first write, partial writes and idle session reuse. | Repeat the [exit check](#existing-subscription-and-live-exits), bidirectional transfers, close and reconnect after idle. |
| REALITY | [#23](https://github.com/concord-net/concord/issues/23) closed with [`538065f7`](https://github.com/concord-net/concord/commit/538065f74d11e05be5018c1379bffd3f6d452830). | Verify VLESS handshakes with the current Firefox and Safari fingerprints and retain legacy profile names. |
| OpenVPN | [#21](https://github.com/concord-net/concord/issues/21) closed with [`cb1f6f88`](https://github.com/concord-net/concord/commit/cb1f6f885e1ec3863ee846cd7fd2bbe8a96216f5). | Check client certificates using X.509 v1 and v2 as well as v3. |
| Tailscale | [#24](https://github.com/concord-net/concord/issues/24) closed with [`827b487c`](https://github.com/concord-net/concord/commit/827b487c7a8b242f93ef3e498e087648ef089224). | Test a TCP-only dialer proxy. Verify control and DERP use it and document that peer UDP can leave directly. |

### Android packaging and size

- [#27](https://github.com/concord-net/concord/issues/27#issuecomment-7806131381)
  closed as **not planned**. Continue using the fork and reviewing the C ABI
  and RPC schema. Upstream [`3eb1c487`](https://github.com/concord-net/concord/commit/3eb1c48768551095ed85057169bfd1ab760c0261)
  raised the Android core size budget to 40,000,000 bytes. It did not shrink the library.
- [x] Track both ELF and compressed APK sizes per ABI in the
  [packaging check](../.github/scripts/check_concord_apks.py). The Build and Release
  job summaries include the three libraries and each APK. Review the
  [current measurements](#android-apk-sizes-on-v0113) on every upgrade.
  Repeating `llvm-strip --strip-all` on `e55e042e` saved only 1,200 raw
  bytes per ABI. Preserve the verified library bytes in Tabby.
- [ ] Evaluate `--pack-dyn-relocs=android` for the Go library in the fork.
  A local comparison on `62ba5f98` saved about 1.48 MiB raw and 133 KiB
  compressed per ABI. Both variants retained all 102 exports and passed
  16 KiB ELF checks. Repeat with the release toolchain (Go 1.27.3 and
  NDK 28). The trial used Go 1.27.5 and NDK 29. Verify actual
  Tailscale startup and forwarding before publishing.
- [ ] Revisit optional Tailscale packaging if product requirements change.
  Omitting `libconcord_tsnet.so` would save 5.54 MiB compressed on ARM64
  and 6.03 MiB on x86_64 at the cost of Tailscale support. Keep it enabled
  pending a compatibility decision.

### On each stable release

1. Check the upstream revision recorded by the fork. In a Concord checkout,
   run `git merge-base --is-ancestor <fix> <upstream-revision>` for each row.
   For backports with different hashes, inspect the patch and link it.
2. Follow the [upgrade procedure](../CONTRIBUTING.md#concord-android-artifacts).
   Confirm that the Renovate PR changes only the catalog version.
   Review any header or schema changes before updating the interface hashes.
   Check the Build results, including the VPN integration test.
3. Record the source revision, Android tag, Tabby build and test evidence in
   [validation results](#validation-results). Move a row out of this list
   once verified. Keep failed checks and any required workaround visible.

## Validation results

- [Android regressions on v0.1.1+3](#android-regressions-on-v0113) and [APK sizes](#android-apk-sizes-on-v0113)
- [Release pair](#release-pair), [workload](#workload), [upgrade](#upgrade-and-forwarding) and [performance](#release-performance)
- [Startup protection](#startup-protection-retest), [network changes](#network-and-lifecycle-retest), [fault recovery](#fault-recovery-and-notification-retest) and [shutdown](#android-11-shutdown-timeout)
- [Offline upgrade](#phase-61--offline-upgrade-with-implicit-cache-paths), [process loss](#automatic-recovery-retest) and [16 KiB pages](#phase-63--16-kib-runtime)
- [Profile compatibility](#phase-64--profile-compatibility), [Ktor downloads](#subscription-transport-retest) and [repeated starts](#earlier-start-and-stop-cycles)
- [Phase 6 Release endurance test](#phase-6-release-endurance-test), [pre-Ktor baseline](#pre-ktor-baseline) and [interrupted runs](#interrupted-release-runs)

### Android regressions on v0.1.1+3

Tabby `e3765551` used `android-v0.1.1+3` (upstream `fcd534e1`, fork
`6560bff5`). All 51 host tests passed across core, service and Home. All
26 JNI and model tests passed on an API 33 ARM64 emulator. The tests used
loopback fixtures and explicit network updates. Physical Wi-Fi and cellular
handovers remain in the [merge checks](#merge-checks).

| Change | Result |
| --- | --- |
| [Shutdown](#tabby-shutdown-order) | After removing the deferred cancellation in `6e4c4042`, both watch types passed the cancel-before-stop loop. A separate API 33 ARM64 emulator passed the VPN test including process loss, repair, explicit stop and restart. |
| Fallback and memory release | The tests added in `66caac27` confirmed that a rejected apply closed an existing connection and prevented a new one from reaching the origin. A live VMess connection transferred data both ways before and after `core.releaseMemory`. |
| [RPC request IDs](https://github.com/concord-net/concord/commit/3813020448a96929caee5fe29d4d653d298472a3) | While `route.watch` held an ID, both a known and an unknown method using it received `-32600` with a null ID. The ID became reusable after cancellation. Host tests also cover null IDs and late replies after cancellation. |
| [Typed fields](https://github.com/concord-net/concord/commit/3803349505e7a205a0a731f11e7ca84933f64195) and [regex filters](https://github.com/concord-net/concord/commit/e704c3d0079967951d2524a7475fd7a908605bac) | A content URI import and refresh retained the expected name order for `include-all-proxies`. The filter accepted hyphens, dots and underscores and excluded a slash. A list in `dns.prefer-h3` failed before replacing the active profile, group or selection. |
| [Probe results](https://github.com/concord-net/concord/commit/e59b1a8f06d984f1ac5ac9274a21e639beb52360) | A DNS-only update kept the measured delay. An interface reset replaced Tabby's delay cache. A held HTTP response completed after the new batch without changing the new delays or selection. |
| [System DNS](https://github.com/concord-net/concord/commit/251cf1013bb5d5a5a2d3fbadaa7e648c3d2fe2eb) | A local UDP resolver returned the expected A record through `system://`. After an explicit empty update a fresh query failed and neither the old nor the default resolver received a packet. Android observes non-VPN networks. Its explicit list bypasses [platform discovery](https://github.com/concord-net/concord/blob/fcd534e14290150415c52bff02509ad330499105/crates/dns/src/system.rs#L57-L77). |

### Android APK sizes on v0.1.1+3

Release APKs built from `e3765551` passed signature, ABI, hash and 16 KiB
ZIP alignment checks. A separate inspection of the ELF load segments passed
for all eight libraries per ABI. The library totals below include Concord,
Tailscale and the JNI bridge. Compressed sizes are ZIP entry payloads.

| Release APK | Whole APK bytes | Concord ELF bytes | Compressed bytes | Compressed MiB | MiB on `e55e042e` |
| --- | ---: | ---: | ---: | ---: | ---: |
| arm64-v8a | 44,355,148 | 52,308,608 | 22,331,541 | 21.30 | 20.52 |
| x86_64 | 46,023,992 | 58,456,496 | 23,657,745 | 22.56 | 21.75 |
| Universal | 71,070,807 | 110,765,104 | 45,989,286 | 43.86 | — |

The upstream budget applies to `libconcord.so` alone on
[ARM64](https://github.com/concord-net/concord/blob/fcd534e14290150415c52bff02509ad330499105/.github/workflows/ci.yaml#L370-L375)
and [x86_64](https://github.com/concord-net/concord/blob/fcd534e14290150415c52bff02509ad330499105/.github/workflows/platforms.yaml#L128-L131).
The fork shipped 35,680,312 and 40,440,224 bytes respectively. The packaging
check warns once about the 440,224-byte x86_64 excess. It keeps the verified
binaries intact and reports each library separately in the job summary.

### Release pair

| Build | Tabby revision | Core | ARM64 APK SHA-256 |
| --- | --- | --- | --- |
| Baseline | `e922ff8e` | mihomo `0455d0d2` | `842f086682aee055d1dc4086e96ee333ca5ba1e213ee38e6c567a24d56b8fdfe` |
| Candidate | `d01c6ee2` | Concord `android-v0.1.0+3` | `9312d5eab8c8511bd54e82717402750630c9ea6cef69c1e57424bf1fe61e44db` |

Both local Release APKs use the same signing certificate, package and version
(`3.3.1`, code `3003001`). The test ran on a dedicated Android 17 ARM64 emulator
(`CE2A.260420.051.A2`, 4 KiB pages, four cores, 3 GiB RAM, Apple M5 Pro host).
The test driver granted VPN consent via ADB. Android lockdown was disabled
except for the final startup test.

### Workload

- Seed the baseline with a file profile and a URL profile, usage counters, a provider
  cache at `providers/nodes.yaml`, a saved `Pick → LocalB` selection and a persistent
  mixed port override of 17890 over the profile's 17891. Use a separate test UID for
  traffic. The test app has local network permission so it can reach the direct canary.
- Enable IPv6, DNS hijacking and Android's HTTP proxy. Disable private bypass
  except when testing that option. Open fresh TCP sockets with `Proxy.NO_PROXY`
  through the Android VPN. Check the HTTP listeners separately using absolute URLs.
- Two local SOCKS5 fixtures return distinct HTTP bodies for port 18080. The file
  profile selects A. The URL profile uses A for `198.51.100.9`, rejects
  `198.51.100.8` and uses the saved selector for other test destinations including
  `198.51.100.77`, `2001:db8::7` and `10.0.2.2`. Only the last address has a
  reachable direct HTTP server, which returns `DIRECT`. Cross-check client results
  with the fixture's destination and exit logs.
- Map the SOCKS servers and subscription server to guest loopback via `adb reverse`
  on TCP ports 18081, 18082 and 18090. A direct connection from the baseline to a
  SOCKS server on the host LAN alias timed out with local network access restricted.
  A guest DNS fixture on UDP 18053 answers `phase.test` with `198.51.100.7`.
  Query both `192.0.2.53:53` and the VPN's advertised `172.19.0.2:53`.

### Upgrade and forwarding

Stop the baseline, snapshot the rows and files, install the ARM64 candidate with
`adb install -r` and repeat the snapshot before changing settings. The UID and first
installation time stayed fixed. Both profile rows including usage and source,
the active UUID, test preferences and selection row matched. SHA-256 matched for
both YAML files, the override and the explicit provider cache. First launch used B
and port 17890. A second start with the subscription server disconnected also used B.
This covers replacement at the same version code with existing Room data. It does
not exercise older database schemas or providers without explicit paths.

| Probe | mihomo | Concord |
| --- | --- | --- |
| File profile | A | A |
| URL profile, saved selector, IPv4 and IPv6 | B | B |
| Explicit A and REJECT rules | A and closed | A and closed |
| UDP DNS to both addresses | Fixture IP | Fixture IP |
| Advertised HTTP proxy and mixed port | B and B | B and B |
| Private bypass enabled | Direct to host, B to test IP | Direct to host, B to test IP |
| Allow only the test package | B | B |
| Exclude the test package | Direct to host | Direct to host |
| Proxy-only start and restart | VPN absent, mixed port B | VPN absent, mixed port B |

#### Network changes, subscription refresh and shutdown

On Concord, Android's default network switched from Wi-Fi to emulated LTE and back.
New connections, IPv6, DNS and the system proxy passed on both networks and the proxy
address stayed fixed. The SOCKS exits were on guest loopback, so this exercise
covers network callbacks and forwarding after a change. It cannot establish whether
an existing WAN connection survives a handover.

While connected, request a subscription update with a new provider cache path.
The fixture logged both `/profile` and `/nodes`. Repointing LocalB to A's port
changed the observed exit to A. Restoring the original subscription returned it
to B. With authentication enabled, the ordinary mixed port returned HTTP 407 to
an unauthenticated client while the advertised system proxy forwarded to A.

In a separate instrumented run of the Release background process, start and stop
the VPN five times in one PID. Each start used B. Each stop removed Android's VPN
network and closed port 17890. TUN descriptors alternated between three and zero.
Total open descriptors after each stop were 105, 105, 105, 104 and 104. Socket
counts settled at four after the first start, up from one before initialization.
The service process remained available for IPC. These short runs cannot exclude
slow leaks or periodic background work.

Stopping during a held TCP request reset the client connection. Over the next
ten seconds, the background process used one CPU tick and the fixture saw no
new requests.

### Failure behavior

Send new requests to the direct canary every 45 ms after each response. For a live
reload, replace the imported YAML with `proxies: [`, signal a reload, then restore the
valid file and signal again three seconds later. The release service performs the
reload. A test driver controls the file and broadcasts in the main process.

| Scenario | mihomo | Concord |
| --- | --- | --- |
| Nine-second live window | 21 B, 15 DIRECT | 167 B, one socket error, zero DIRECT |
| Five-second window straddling invalid startup | 10 DIRECT | 10 DIRECT |
| Separate request after startup failure | DIRECT | DIRECT |

The baseline stopped its VPN on the bad reload. Concord logged the parse failure,
kept the VPN and system proxy endpoint and reloaded the valid file. The socket
error means the transition was not lossless. Counts depend on response latency.
A malformed file tests validation failure. The JNI test
`rejectedCommitStopsForwardingUntilRecovery` separately injects failure at commit.

**Android v0.1.1+3.** On API 33 ARM64 the [native fallback test](../core/src/androidTest/kotlin/com/github/kr328/clash/core/concord/ProfileTest.kt)
bypassed Tabby's validation and pause to trigger a rejected apply during a TCP
transfer. The existing stream closed. After reopening the mixed port in direct
mode, a SOCKS5 attempt did not reach the loopback origin. Applying a valid
profile restored forwarding. A separate test exchanged bytes in both directions
on the same loopback VMess connection before and after `core.releaseMemory`.
These checks cover client TCP and manual release. They do not exercise UDP
or a watchdog-enforced memory limit.

**Original startup failure.** Both tested revisions terminated on invalid YAML before a
working tunnel existed. The direct responses came over the underlying Android
network.

A separate run enabled **Always-on VPN** and **Block connections without VPN**
in Android Settings. `dumpsys vpn_management` confirmed both flags.
All 106 attempts in the invalid startup window failed to connect, with zero direct
responses. Restoring a valid profile returned traffic to B. Stopping then blocked
traffic again. This protection depends on Android settings.

#### Startup protection retest

The follow-up ARM64 Release APK had SHA-256
`ee00deb5845dae9a98cd079b0b666d61d6d72ebf37885db2765780a8c37c751c`.
The performance table below still refers to the original release pair.

On a fresh Android 17 guest with always-on and lockdown off, start VPN mode
with the malformed YAML already on disk. Repeat the reload with the same bad file,
then restore the valid file without restarting the service.

- Both static and dynamic notifications and the home screen showed **VPN traffic
  blocked**. In two five-second windows after startup, all 12 new connections
  timed out. The direct server received none.
- After repair, the Android network ID and proxy endpoint stayed unchanged in
  each run. The saved B selection, A and REJECT rules, DNS, IPv6 and system
  proxy passed. A later bad reload kept B active. Selecting the valid local
  profile from the blocked state also recovered forwarding through A.
- Tapping the blocked status card released the VPN. Proxy-only startup still
  stopped on an invalid profile.
- In a separate trace spanning startup, two requests initiated on the underlying
  network reached the direct server. Both preceded VPN registration. All seven
  new requests on the VPN timed out. The app can protect only covered routes
  once Android installs the VPN. Use Android lockdown for the remaining window.

### Release performance

Each APK started a fresh background process with the same URL profile. After the
functional probes and a 64 MiB warm-up, the client downloaded 128 sequential 16 MiB
HTTP bodies per trial over fresh VPN TCP connections through B. The client checked
each body length. Throughput, CPU time and load PSS are medians of three 2 GiB
trials.

| Metric | mihomo | Concord | Change |
| --- | ---: | ---: | ---: |
| Throughput, MiB/s | 620.3 | 688.2 | +10.9% |
| Background CPU seconds per 2 GiB | 1.62 | 1.28 | −21.0% |
| Background idle PSS, MiB | 53.44 | 34.59 | −35.3% |
| Background load PSS, MiB | 54.15 | 36.97 | −31.7% |
| ARM64 APK, MiB | 41.03 | 42.24 | +2.93% |
| x86_64 APK, MiB | 43.41 | 43.79 | +0.87% |
| Universal APK, MiB | 69.17 | 66.34 | −4.09% |

| Raw samples, in run order | mihomo | Concord |
| --- | --- | --- |
| Client elapsed seconds | 3.321, 3.227, 3.301 | 2.976, 2.977, 2.959 |
| Background CPU ticks | 162, 162, 165 | 128, 128, 133 |
| Load PSS, KiB | 54747, 55449, 56941 | 35729, 37853, 37937 |

Measure elapsed time in the client with a monotonic clock. Sample user and system
ticks in `/proc/<pid>/stat` at 100 Hz around each instrumentation invocation.
Use `dumpsys meminfo` total PSS for `:background` just before the first trial and
one second into each invocation. These samples exclude the UI and test client.
The loopback path includes ADB transport and the host fixture. The results describe
this workload only. They cannot predict WAN throughput or sustained thermal behavior.

With simulated unplug and a fresh BatteryStats window per build, Android attributed
0.00117 and 0.00110 mAh to the respective Tabby UIDs, dominated by display accounting.
These are emulator model estimates. Physical battery consumption remains unverified.

### Network and lifecycle retest

Phase 5.1 and 5.2 used a separate Android 17 ARM64 emulator with the same test
exits. The service unit tests replay network changes and overlapping commands
with a virtual clock. For the device checks, use the explicit start and stop
actions and check the VPN network ID, mixed port and actual exit after each burst.

- Wi-Fi to cellular, loss of all physical networks, mobile reconnection and
  return to Wi-Fi kept the VPN network and HTTP proxy address stable. Debug logs
  showed no full reset on initial selection or loss. Each move to a different
  physical network ID requested one reset, including the new mobile ID after loss.
- Start followed immediately by stop left no VPN. Start, stop and start ended
  on B. Three consecutive starts kept the same tunnel and proxy address.
  Across five Release start/stop cycles the process held zero TUN descriptors
  after every stop. Total descriptor counts after stop were 103, 103, 103, 103
  and 102.
- A second authorized test app called `VpnService.prepare` to take VPN ownership.
  Android revoked Tabby's VPN. The mixed listener closed, and a new authorized
  start restored B, DNS and IPv6. A separate invalid-start retest kept the VPN
  blocked until profile repair.
- In proxy-only mode, a rapid restart and duplicate starts kept the mixed port
  routing to B without establishing a VPN. Stop closed the port. A malformed
  initial profile left both the VPN and the mixed listener inactive.
- Repeat the Release handover test on Android 9, 10 and 11 ARM64 emulators.
  Wait for Wi-Fi to become the default before disabling it. All three exercised
  the older network request path. Each requested three resets across cellular
  handover, reconnection after loss and return to Wi-Fi. A and B, rejection,
  IPv6 and DNS passed at all four connected checkpoints. System HTTP proxy
  probes passed on API 29 and 30 and were skipped on API 28. Local exits
  cannot verify long-lived WAN flows across handover.

### Fault recovery and notification retest

- Phase 5.3 injected an `engine.state` TUN failure in the JNI test. The native
  listener closed, the Android socket pair stayed open and the same profile
  could start the listener again. This tests Tabby's response to a fault.
  Repeat with an actual fatal read on `android-v0.1.1+3` or later.
- On the API 37 emulator, first verify the separate probe can reach the private
  canary with the VPN off. Grant the probe local network access for this check.
  All six requests timed out during invalid startup. Repair restored B and a
  subsequent bad reload retained B. Stopping restored the direct canary.
- For Phase 5.4, transfer 16 MiB while awake, turn the screen off and transfer
  another 32 MiB. The dynamic notification stayed at 16 MiB while asleep and
  showed 48 MiB after wake. Forwarding, DNS and IPv6 still passed.
- For Phase 5.5, send `RUNNING_MODERATE`, `RUNNING_LOW` and `RUNNING_CRITICAL`
  with `adb shell am send-trim-memory io.github.goooler.tabby:background LEVEL`.
  The API 37 emulator reported levels 1, 2 and 3 in order. Subsequent IPv4,
  IPv6, DNS and system HTTP proxy requests reached the expected exits. Android
  rejected synthetic `HIDDEN` for the foreground service. Unit tests cover that
  case, duplicate requests, escalation and cancellation during shutdown.

### Provider startup retest

On API 28, four of eight clean runs of the original 11-test suite failed the
initial cached provider assertion. Diagnostics showed `COMPATIBLE` and no update
timestamp while the cache contained Loop1. Concord implements that fallback as
a direct outbound. The test identified an unsafe window without demonstrating
an actual direct request through it.

Phase 5.6 waits for the first publication of each external provider before
starting forwarding. The expanded suite covers a delayed HTTP response, HTTP
failure and retry, a missing rule file and repair, and the cached-node assertion.
For the Release VPN check, remove the explicit group members, take the provider
cache away and disconnect the fixture endpoint on API 28. The probe reached the
direct canary before starting. All six requests timed out while blocked. Restore
the cache and reload without stopping the VPN. Exit B, IPv6 and DNS returned.
The probe reached the direct canary again after stop.

The original 13-test JNI suite ran with fresh instrumentation app data before each pass.
API 28, 29 and 37 each passed ten consecutive runs. On API 30, five passed
before one process timed out during cleanup in the profile warning test, then
failed to answer new sessions. After restarting the test process, twelve
consecutive runs passed. The isolated reproducer below matched the original
native waits.

### Android 11 shutdown timeout

On an API 30 ARM64 emulator (two CPUs, `RSR1.210722.013.A4`) with
`android-v0.1.0+3`, repeating the warning test alone passed 500 times in one
process and 150 times in fresh processes. To isolate the race, run the following
inside a dedicated `:core` instrumentation test with `context` set to the target
context. No profile, VPN permission or network switch is needed. Use a fresh
test process for each variant because a stall also affects new RPC sessions.

```kotlin
ConcordClient().use { client ->
  client.init(context)
  repeat(100_000) {
    withTimeout(2_000) {
      client.watch("proxy.watch").first()
      client.call("engine.stop")
    }
  }
}
```

| Operation in one iteration | Result |
| --- | --- |
| Cancel the last `proxy.watch` on its snapshot, then stop | `engine.stop` timed out at zero-based indices 8312 and 9170 in two runs |
| Substitute `route.watch` | 20,000 passed in one run, timeout at index 10579 in another |
| Substitute `traffic.watch` | 20,000 passed |
| Hold an additional `proxy.watch` open throughout | 20,000 passed |
| Stop inside the snapshot predicate, then cancel the watch | 100,000 passed |

For the last variant, replace the two calls inside `withTimeout` with this block.

```kotlin
client.watch("proxy.watch").first {
  client.call("engine.stop")
  true
}
```

The counts measure the stress workload only. In all three
stalls, a second client opened a session but `core.hello` timed out after 1.7 s.
Two native workers were waiting on distinct futexes. Their first library frames
matched the original process at `0x1f24920 → 0xb33e28 → 0xb18f5c` and
`0x1f24920 → 0xbb7eec → 0xb5b41c`. The Release library is stripped. The lock
identification comes from source inspection and the controlled variants.

#### Lock order in Concord

- [Stopping listeners](https://github.com/concord-net/concord/blob/62ba5f98e7de41dc517dc0166fa4b15f241a26c4/crates/engine/src/engine/reconcile.rs#L219-L231)
  resets the route. [RouteCounters](https://github.com/concord-net/concord/blob/62ba5f98e7de41dc517dc0166fa4b15f241a26c4/crates/engine/src/route.rs#L46-L61)
  holds the state mutex while publishing. After observing an active topic,
  delivery takes the subscriber mutex.
- [Proxy subscriptions](https://github.com/concord-net/concord/blob/62ba5f98e7de41dc517dc0166fa4b15f241a26c4/crates/api/src/watch.rs#L225-L227)
  use the route topic. [Removing the last subscriber](https://github.com/concord-net/concord/blob/62ba5f98e7de41dc517dc0166fa4b15f241a26c4/crates/api/src/bus.rs#L70-L85)
  holds the subscriber mutex while [the hook](https://github.com/concord-net/concord/blob/62ba5f98e7de41dc517dc0166fa4b15f241a26c4/crates/api/src/bus.rs#L343-L350)
  calls `watch_route(false)`, which takes the state mutex.

#### Tabby shutdown order

Sending `$/cancel` does not wait for native subscription removal. If removal
overlaps the route reset, both five-second cleanup attempts can time out before
Tabby sends the stopped broadcast. The [upstream report](https://github.com/concord-net/concord/issues/35)
includes a standalone IPC reproducer. The official macOS ARM64 binary also
stalled at indices 49 and 4829 with two Tokio workers.

On `android-v0.1.0+3`, Tabby `208c0867` deferred the final `proxy.watch`
cancellation through cleanup, including on parent cancellation and while
a snapshot was pending. Resubscription retired the stale stream immediately.

On the same API 30 emulator, the deferred cancellation passed 100,000 cycles
using `client.watch("proxy.watch", cancelAfter = coroutineContext.job).first()`
and `client.call("engine.stop")` inside a fresh `coroutineScope` per cycle.
The 14-test JNI suite passed ten consecutive runs with fresh app data. It checks
the order of `engine.stop`, `core.releaseMemory` and proxy cancellation on normal
return and service cancellation, plus recovery after a disconnect. Release VPN
checks passed rapid restarts, takeover by another VPN and reauthorization.
Exit B, IPv6 and DNS returned after recovery, and the mixed listener closed on stop.

On December 21, the original cancel-before-stop loops ran against
`android-v0.1.1+3` on API 33 ARM64 in separate fresh processes. Each of
`proxy.watch` and `route.watch` completed 100,000 cycles with a two-second
timeout per cycle. A second session answered `core.hello` after each loop.
The permanent JNI check runs 256 cycles per method. The VPN fixture now
also checks that explicit stop, restart and stop route through DIRECT,
the SOCKS5 proxy and DIRECT again. The original API 30 guest was not retested.

Track [#398](https://github.com/Goooler/Tabby/pull/398) separately. On the
Motorola XT2603-1 the original delay followed `stopSelf()`. Record stop request,
cleanup completion, stopped broadcast, UI and tile refresh, `stopSelf(startId)`
and `onDestroy()` separately on affected hardware.

### Phase 6.1 — Offline upgrade with implicit cache paths

On API 37 ARM64, omit both HTTP provider paths. Let the pinned mihomo APK
download a SOCKS5 node list and an IP-CIDR rule set. Stop the VPN, remove the
ADB reverse mapping to the provider origin and install the Concord Release APK
over it. Both cache files, configuration hashes, selection and profile rows
matched before and after installation. The saved B exit, explicit A route,
rule-set rejection, IPv6, system proxy and DNS passed offline on Concord.
The original mihomo probe sent the rule-set target to B on its first run,
so this run only establishes rejection on the upgraded build.

### Phase 6.2 — Restart and process loss

On API 37 ARM64, enabling the same `RestartReceiver` component as the app's
auto-restart setting restored B after package replacement and boot. With the
setting off, replacement left the VPN off. In a separate boot with malformed
YAML, the direct canary was reachable before registration. After registration
the notification said “VPN traffic blocked” and all six probes timed out.

A repeat of the malformed-profile test caught one DIRECT response **after**
the blocked broadcast. Android had returned the TUN descriptor but had not
yet moved the default route. Tabby now waits for the VPN transport and its
tunnel address on the default network before reporting the block. A reload
or stop cancels that wait. Ten consecutive API 37 integration runs checked
the active transport immediately on the broadcast and got no direct response
from the shell UID. This does not close the window before VPN registration.

#### Before separating the session from the VPN binding

Run the probe from a separate UID every 45 ms after the previous response,
then interrupt the background process during the 12-second trace.

| Guest and interruption | Before interruption | After interruption |
| --- | --- | --- |
| API 37, `am crash` | 21 B | 82 DIRECT |
| API 36, SIGKILL | 21 B | 24 DIRECT |
| API 37, `am crash`, always-on and lockdown | 21 B | 231 connection failures, zero DIRECT |

Android restarted the bound IPC service in the SIGKILL case but left the VPN
service without a process. None of the three runs recovered forwarding within
the trace. Explicit restart restored B. Enable **Always-on VPN** and **Block
connections without VPN** in Android Settings and confirm both flags in
`dumpsys vpn_management`. Writing secure settings alone did not activate them
on this image. With both enabled a reboot also restored B.

To interrupt startup, hold the node-provider response until after the Android
VPN is active. The API 37 background process died 700 ms after configuration
initialization, while the fixture was holding the HTTP request. IPC returned
in a new process. Home showed **Stopped**, the tile changed to **Tabby** and
the direct canary was reachable. With the provider back online, explicit start
restored **Running**, the **Remote** tile, B, IPv6 and both DNS probes.

#### Automatic recovery retest

After the original crash, Android still listed `TunService` as started with
`app=null` and no scheduled restart after 30 seconds. In the proxy-only
control run Android scheduled `ClashService` for restart in one second.
The VPN now uses a separate sticky foreground service in the same process.
It binds the VPN interface for the lifetime of the run. No alarm, polling
loop or UI process is needed to restart the session.

On API 37, hold the first HTTP provider request and crash the worker during
startup. The replacement requested the same provider, loaded the profile
and restored B, IPv6, system proxy and DNS. Home showed **Running** with
**Remote** active. The Release build also started from Android's always-on
VPN entry point after a reboot with the app's boot receiver disabled.

On API 36, an explicit stop during the pending restart left the listener
closed. Another VPN taking ownership during the delay prevented Tabby from
establishing a new tunnel. A takeover during forwarding also stopped Tabby.
Reauthorization and three rapid stop/start pairs restored B. With malformed
YAML, killing the worker restored the blocked VPN and closed listeners.

The integration test checks a new process ID, a new VPN network and the proxy
exit without a second start command. It passed on both ARM64 guests. Separate
Release probes sampled the gap every 45 ms after the previous response.
The following nine-second traces used ARM64 APK SHA-256
`50803dfa694beb10ddbc72d7b45f75ea26ac73dc78dc1a0bf03031d0ba3fd8e1`.
Times run from the first non-B request to the first request routed through B
again, using the probe's socket start timestamps.

| Guest and interruption | During recovery | Return to B |
| --- | --- | ---: |
| API 36, 16 KiB, SIGKILL, lockdown off | 5 DIRECT | 1.16 s |
| API 37, 4 KiB, `am crash`, always-on and lockdown | 30 connection failures, zero DIRECT | 1.42 s |

Both guests scheduled the sticky restart in one second. In a separate API 37
run a second crash within a minute led Android to schedule a 30-minute delay.
Tabby leaves retry timing to Android. A missing tunnel can permit direct
connections during that gap. Use Android's **Always-on VPN** and **Block
connections without VPN** when direct fallback is unacceptable.

### Phase 6.3 — 16 KiB runtime

The Android 16 ARM64 emulator (`BE2A.250530.026.F3`) reported 16384 from
`adb shell getconf PAGE_SIZE`. All 15 JNI tests at the time passed. The ARM64
Release APK installed, forwarded through B, applied A and REJECT rules and
passed IPv6, system HTTP proxy and both DNS probes. Stop closed the mixed
listener and a new start returned to B. With malformed YAML the VPN stayed
registered and the canary timed out. Repair restored B on the same proxy
endpoint. A later invalid reload retained B.

### Phase 6.4 — Profile compatibility

The initial 17 JNI tests passed on the 4 KiB API 37 and 16 KiB API 36 ARM64 guests.
The expanded matrix commits AnyTLS, Shadowsocks, Trojan, VMess, VLESS,
Hysteria2 and TUIC nodes in select, fallback, URL test and load balance
groups with Fake-IP DNS.
It checks membership, quarantine status and the saved selection. These nodes
point to a closed local port. See the [live checks](#existing-subscription-and-live-exits) below.
An inline proxy provider and a file-backed MRS IP-CIDR set load together.
Other cases cover HTTP and YAML providers and a quarantined node.

The API 37 Release build used the packaged geodata. Through its mixed listener,
`GEOSITE,google` sent `www.google.com` to the local A fixture and `GEOIP,US`
sent `8.8.8.8` there. The unmatched `198.51.100.77` used B. The local SOCKS
fixtures returned distinct bodies without connecting to those destinations.

#### Existing subscription and live exits

On the 4 KiB API 37 ARM64 guest, compare the [mihomo baseline](#release-pair)
with the `ff6ed2bc` [recovery build](#automatic-recovery-retest). Both signed
APKs ran the profile update worker against a temporary loopback server.
First compare a sanitized copy, then serve the same cached subscription bytes
to both builds. This avoids fetching the private subscription URL. The loopback server
observed the expected `Tabby/3.3.1` user agent.

The profile contained 108 AnyTLS, 53 VLESS with REALITY and Vision, and
three VMess TCP nodes. It used Fake-IP DNS and 11 nested selectors. After
import on mihomo, disconnect the origin and upgrade in place. Start Concord
from the cache, reconnect the origin and refresh via Ktor. Both Concord
snapshots matched the baseline on all 164 node types, ordered group members,
1,030 ordered rule types, payloads and targets, routing mode, listener ports
and LAN access. The profile had no external providers.

From a separate app UID, select five nodes one at a time. Check the selected
chain through the controller and make fresh HTTPS requests to Cloudflare's
trace endpoint with eight-second connect and read timeouts. Compare each
observed exit with a VPN-off control and the same node on the other build.

| Path | mihomo | Concord | Exit comparison |
| --- | --- | --- | --- |
| AnyTLS over VPN | HTTP 200 | HTTP 200 | Same exit on both, different from direct |
| VLESS over VPN | HTTP 200 | HTTP 200 | Same exit on both, different from direct |
| AnyTLS via Android's HTTP proxy | HTTP 200 | HTTP 200 | Matched the AnyTLS VPN exit |
| VMess over VPN | 3 timeouts | 3 timeouts | No exit observed |
| VMess via Android's HTTP proxy | 1 timeout | 1 timeout | Retried one of the three nodes |

The timeouts leave remote VMess compatibility unresolved. The local
[VMess test](../core/src/androidTest/kotlin/com/github/kr328/clash/core/concord/ProfileTest.kt)
restores two nested selectors that default to REJECT. An HTTP CONNECT through
the mixed port must reach a loopback VMess TCP listener and exchange data in
both directions with the origin. The fixture uses synthetic credentials.
All 20 core device tests passed on API 37.

### Subscription transport retest

After switching downloads to Ktor CIO, the API 37 ARM64 Release app refreshed
the same remote profile twice through an HTTP 302 redirect. Both the profile
and node provider were gzipped. The fixture received `Tabby/3.3.1` at every
hop. The usage counters and expiry reached the database. Changing the node
destination and its cache path moved the VPN, mixed port, system proxy and IPv6
from B to A and back to B. The advertised proxy endpoint stayed fixed.

All 19 core device tests passed on the 4 KiB API 37 and 16 KiB API 36 guests.
The download tests include header overrides,
gzip, empty and truncated responses, HTTP errors and cancellation. A separate
stalled-body test hit the 10-second socket timeout, preserved the prior file
and omitted the subscription path and query from the reported error.

On API 36, disconnecting the provider origin and upgrading in place to
`9e3c524c` retained the cached exits, mixed port, system proxy, IPv6 and DNS.
The [Ktor build](https://github.com/Goooler/Tabby/actions/runs/50457741885)
also passed on GitHub, including the x86_64 VPN job. That run predates the
blocked-status timing fix.

For a portability check, copy `SubscriptionHttp.kt` unchanged into a temporary
KMP project's `commonMain` with Kotlin 2.5.0 and the same Ktor 3.6.2 core, CIO
and encoding dependencies. Common metadata, JVM and iOS ARM64 compilation
passed. The Android URI and file adapter stayed outside this check. No iOS
runtime test was performed.

### Phase 6.5 — Repeated starts and sustained forwarding

#### Phase 6 Release endurance test

On 2026-12-19 two ARM64 emulators ran the same signed Tabby 3.3.1 Release
from [`ed6f93f0`](https://github.com/Goooler/Tabby/commit/ed6f93f018f7f54625c7755d825efe6292d5fc8b)
with Concord `android-v0.1.0+3`. The APK installed on both guests had SHA-256
`86d4fc03c3f7137902d0fe7f1e3ed3a4bd10c7c1ec9b3acfd0ee35dcc1e0b3a7`.

An ADB disconnect broke port forwarding about nine seconds into the initial
attempt. Both workloads restarted from zero using local SOCKS5 fixtures
independent of ADB forwarding. A separate app UID generated the traffic.

- **API 36, 16 KiB** (`BE2A.250530.026.F3`). Every two minutes, download
  four 16 MiB bodies through B and verify each length. Check the private and
  public targets, mixed listener, A and REJECT rules, IPv6, Android HTTP
  proxy and both DNS targets. The emulator's host alias reaches the fixtures.
- **API 37, 4 KiB** (`CE2A.260420.051.A2`). Send one numbered request every
  five seconds on a single TCP connection. Check each reply and hold the
  connection until VPN stop. The server in the guest closes its listening
  socket after accepting the connection, so the client cannot reconnect.

**All 31 transfer and routing rounds passed** from minute 0 through 60.
The server logged 124 transfers through B (1,984 MiB) and no requests to
the direct canary. **All 721 TCP exchanges passed** in 3,600.005 seconds
with a maximum round trip of 48 ms. Stopping the VPN reset the client
connection and the server observed EOF.

Each guest kept the same background PID across 61 samples taken once per
minute before any scheduled transfer. The counts include the in-process
recorder. CPU time is the difference between samples 0 and 60, excluding
the final transfer. PSS peaks refer to sampled values.

| Guest | PSS at minutes 0 → 10 → 60 (KiB) | Peak PSS (KiB) | CPU (s) | FDs / sockets / TUN | Threads |
| --- | --- | ---: | ---: | --- | --- |
| API 36, 16 KiB | 40,999 → 37,395 → 35,643 | 41,632 | 33.882 | 101 / 7 / 3 | 22 |
| API 37, 4 KiB | 33,275 → 33,903 → 34,377 | 34,427 | 9.815 | 109 / 7 / 3 | 22–27 |

After stop, both mixed ports and both advertised HTTP proxy addresses
refused new connections. TUN counts stayed at zero at 5, 30 and 75 seconds.
Both processes stayed alive. FD and socket counts held steady across all
three observations.

| Guest | FDs / sockets | Threads at 5 → 30 → 75 s | PSS at 75 s (KiB) | CPU from 5 to 75 s (ms) |
| --- | --- | --- | ---: | ---: |
| API 36, 16 KiB | 94 / 5 | 28 → 25 → 22 | 38,813 | 91 |
| API 37, 4 KiB | 101 / 4 | 28 → 26 → 22 | 33,611 | 97 |

The API 37 process gained 1,102 KiB of PSS during forwarding. The API 36
process used more memory after stop than at minute 60. A single hour cannot
establish a long-term memory trend. The workloads differ, so these measurements
cannot isolate page-size effects or predict physical battery use.

#### Earlier start and stop cycles

Each ARM64 Release test used a single background process for 100 start/stop
cycles. On every start the private, public and mixed probes reached B. Every
stop closed the listener and reduced the TUN descriptor count from three to
zero. The counts include the test instrumentation.

| Guest | File descriptors after stop | Sockets after stop | Threads at stops 10 and 100 | PSS at stops 10 and 100 (KiB) |
| --- | --- | --- | --- | --- |
| API 36, 16 KiB, before Ktor | 94–95 | 5 | 35 → 48 | 35,335 → 44,531 |
| API 37, 4 KiB, Ktor | 102–104 | 4 | 35 → 45 | 31,733 → 35,254 |

On the Ktor build, Binder threads rose from 7 to 16 and threads named
`concord` from 3 to 4. The latter disappeared within 30 seconds after the last
stop. Total threads fell to 34 at 75 seconds and stayed there at five minutes.

#### Pre-Ktor baseline

The 16 KiB guest ran for one hour in a fresh process. The test sampled every
minute and transferred 64 MiB every two minutes, including both endpoints. All 31
transfers and exit checks passed. Across 61 samples the process retained 99
file descriptors, seven sockets and three TUN descriptors. PSS grew from
28,061 KiB to 37,370 at minute 10 and 38,178 at minute 60. Threads ranged from
22 to 25. Stop closed the listener and released all three TUN descriptors.
The ARM64 APK SHA-256 was
`cf0431da27732c98c1d2f7d606fb10bb5fa44a69c0d1d921ddaeec0968b4941e`.

#### Interrupted Release runs

These earlier runs stopped manually during review. Their samples are excluded
from the one-hour results. All sustained tests used local SOCKS5 fixtures
and separate app UIDs without sending traffic to subscription nodes.

| ARM64 Release | Guest | Observed before stop |
| --- | --- | --- |
| `ff6ed2bc` | API 36, 16 KiB | 30 samples at minutes 0–29. All 15 transfers of 64 MiB and all 15 routing, system proxy, IPv6 and DNS checks passed. |
| `ff6ed2bc` | API 37, 4 KiB | The fixture received 248 sequential requests on one TCP connection over 20 min 35 s. Stopping the VPN reset the connection. |
| `e55e042e` | API 36, 16 KiB | Only the initial 64 MiB transfer and route checks ran. Stop closed the listener and released the three TUN descriptors. |

The first run retained the same process and three TUN descriptors.
Descriptors ranged from 99 to 100, sockets from 7 to 8 and threads from 21
to 24. PSS rose from 35,325 KiB to 38,189 at minute 10 and 38,953 at minute
29. The peak was 40,456 KiB. Stop released the TUN descriptors. These partial
samples cannot establish long-term memory or battery behavior.

The signed `e55e042e` ARM64 APK SHA-256 was
`81c2b4a60e158247f1118f443cc1d0cf440cff7788efee9f620d172cf88d4ec9`.
All three APKs passed packaging checks. The post-review build passed 47
host tests. On each ARM64 guest, all 20 core device tests and the VPN
integration test passed. The [live subscription comparison](#existing-subscription-and-live-exits)
used the earlier build.

#### Release performance retest

Repeat the local SOCKS5 test on the API 37 guest using the original mihomo
baseline and the Ktor build with the blocked-status fix. The latter's ARM64
APK SHA-256 was
`df7f94373f03f4da7aee914035d073c3324b0ecee6f751af6129d80c496f34d2`.
After a 64 MiB warmup, record idle PSS at seven seconds. Use the median of
three 2 GiB trials for throughput, background CPU time and PSS one second
into each transfer.

| Release | Throughput (MiB/s) | CPU seconds per 2 GiB | Idle PSS (MiB) | Load PSS (MiB) |
| --- | ---: | ---: | ---: | ---: |
| mihomo | 552.2 | 1.78 | 53.74 | 54.42 |
| Concord with Ktor | 631.4 | 1.40 | 33.20 | 35.37 |

The 16 KiB guest was running on the same host. These measurements cover local
VPN forwarding. They do not isolate the HTTP client or predict WAN throughput
or battery use on physical devices.
