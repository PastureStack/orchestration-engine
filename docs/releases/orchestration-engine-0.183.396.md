# Orchestration Engine 0.183.396

Update the checksum-pinned Docker CLI to 29.10.1 and its compiler to Go 1.27.4.
Add the exact Docker Host 29.10.1 release to the tested support set; retain all
previously supported releases without allowing untested intermediate versions.

Default Linux bootstrap references use the published Agent 1.2.37, Host API
0.38.12 and the security rebuild of the Node Agent binary. The default managed
load balancer image is 0.9.36. Server assembly may supply explicit component
settings; existing operator settings are preserved.

No authorization, schema, service process or endpoint semantics change. The
prior source-scoped operation review remains applicable because those source
inputs are unchanged; it is not new artifact or deployment acceptance evidence.

Upgrade through a newly assembled Server release with its published component
checksums. Retain the previous Server image and backup, and use native service
rollback transactions for separately upgraded managed services. This release
does not require direct database changes or firewall backend changes.

The builder retains the frozen bootstrap snapshot and separately applies signed, installed-only current Ubuntu security updates for glibc, Expat, Kerberos and Perl. The distro pip seed metadata remains unchanged; native inventory and exact wheel hashes must prove that both seed loaders use the fixed urllib3 2.8.0 payload. The two released urllib3 advisories are reported as fixed, never as vendor-unfixed exceptions. Actual package-scoped Medium/Low findings without compatible official fixes remain tracked with a review deadline.
