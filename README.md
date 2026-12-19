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
forwarding until a valid profile loads.

Existing age-encrypted profiles remain stored but cannot be activated or updated.
Import an unencrypted copy to use one on this branch.

Use `trunk` for daily use. Device routing tests are still pending. Age encryption, the
Android system HTTP proxy and TUN stack selection are not available on this branch.

## Download from the stable branch

- [Nightly builds](https://github.com/Goooler/Tabby/releases/tag/nightly)
- [Latest stable release](https://github.com/Goooler/Tabby/releases/latest)
