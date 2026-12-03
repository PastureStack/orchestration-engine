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

The current security overlay delegates to the same signed-snapshot installer.
Its 58 exact package versions are retained in the declared 20261203T200000Z security
snapshot instead of being resolved against mutable live indexes that can remove
an older fixed version. Metadata selects only a closed snapshot/suite format;
the native installer still refuses added/removed packages or downgrades and
checks every downloaded payload's size and SHA256.

The final signed security overlay also fixes the newly reported Git, SASL,
SQLite, util-linux, Expat and OpenSSL package revisions. OpenSSL remains on the
same 3.5.5 ABI with the Ubuntu 3.8 security revision. Bootstrap inputs stay pinned;
both build recipes apply and read back the current overlay after the older one.

Test fixture readers now use an explicit frozen-schema class allowlist and graph
bounds, with rejection regressions for unexpected classes and excessive depth.
Source discovery stays in the active checkout; test properties can no longer
select arbitrary source roots or child executables. The optional native Catalog
fixture must be built at `target/catalog-private-fixture` in the test module.
The child-JVM environment probe derives its binary and classpath from the running
JVM and loaded fixed classes, not mutable executable/classpath properties.
These are test-harness changes; production authorization and configuration
interfaces remain unchanged. Full CodeQL verification remains mandatory.

The builder-only risk ledger records exact current package/version/PURL findings
against freshly hashed Canonical status, with a seven-day review deadline. Fixed
versions and High/Critical findings remain blocking. Distro pip seed findings
instead require the already installed fixed wheel, full live pip byte comparison,
seed inventory and the certifi bundle/compromised-root checks; no no-fix exception
is used for those already fixed components. Raw scans remain separate.
