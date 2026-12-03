# Engine 0.183.398

Managed LB normal upgrades reject a lower known release before native mutation. Explicit rollback remains a separate native action. Custom repositories and unknown version schemes retain their ordinary configuration behavior.

Account upgrade now selects only a newer managed target, leaves digest pins and custom images alone, preserves both primary and secondary previous launch configs, and waits only for work actually scheduled. Inactive services retain inactive completion. Legacy conversion remains separate from modern image-only replacement.

`lb.instance.image.upgrade` is an optional public recommendation supplied by the Server release. Creation continues using `lb.instance.image`/UUID. No database row or pin rewrite is required to expose the recommendation.

Environment/account upgrades use that recommendation ahead of the creation
default, capturing it once before scanning services. Eligibility and the native
strategy therefore cannot read different targets if settings change mid-scan.

The native JDK 25 gate requires executed environment-upgrade and direct API downgrade regression cases in its Surefire receipts. Actual Web Console transactions are tracked separately.

Ubuntu base-index transport now uses the official archive for the final release
pocket only. Its signed InRelease is byte-identical to the frozen snapshot:
SHA256 `45f95ce276cdba3e41870516a130e03c58b8b7a79e9546b0efe9e526d255740c`.
Native APT still verifies signatures; the installer also requires that exact
metadata hash before planning or accepting an archive URI. Update/security
snapshots, package versions, payload hashes and retained-payload fallback remain
unchanged. Negative controls reject missing/changed metadata and an unbound
archive source before installation.
