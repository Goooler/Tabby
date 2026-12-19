<h1 align="center">
  <img src="./assets/Foreground.webp" alt="Tabby" width="256" />
  <br>
  Tabby - Concord migration
  <br>
</h1>

The experimental `concord` branch runs Tabby's proxy and VPN services with
[Concord](https://github.com/Goooler/Tabby/issues/488). It supports unencrypted profiles,
subscription updates, proxy selection and latency tests. A failed validation leaves the
current profile running. If the core rejects a reload during activation, Tabby pauses
forwarding until a valid profile loads. If the initial profile fails to load,
Tabby keeps the VPN open and blocks traffic covered by its routes. Choose a
working profile or correct the configuration to resume without disconnecting.

Stopping Tabby releases the VPN. For protection before Android establishes the VPN
and when the service is down, enable **Always-on VPN** and **Block connections
without VPN** in Android Settings. Proxy-only mode cannot block device traffic.

Existing age-encrypted profiles remain stored but cannot be activated or updated.
Import an unencrypted copy to use one on this branch.

On Android 10 and later the VPN can advertise a dedicated loopback HTTP proxy. This
listener accepts local requests without credentials. The profile's other listeners
keep their authentication settings. Network settings offer CUBIC, Reno and BBR for
Concord's TUN stack. Check **Profile warnings** on the home screen for quarantined
nodes and ignored settings.

Use `trunk` for daily use. See the [migration test results](docs/concord-migration.md#validation-results)
for the upgrade checks, performance comparison and remaining gaps.

## Download from the stable branch

- [Nightly builds](https://github.com/Goooler/Tabby/releases/tag/nightly)
- [Latest stable release](https://github.com/Goooler/Tabby/releases/latest)
