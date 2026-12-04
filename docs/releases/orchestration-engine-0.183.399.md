# Engine 0.183.399

Expose persisted load-balancer secondary launch configurations through the
supported API. The native upgrade already stores these values, but the LB core
schema and frozen role views omitted them, so a browser could serialize an empty
array and remove existing sidekicks during an otherwise image-only upgrade.

Use the existing opt-in frozen-field mechanism for the LB type only. Preserve
existing HTTP methods, existing frozen field restrictions and resource ownership;
read-only views gain no create/update methods. No database migration or history
fallback is used. Five focused JDK tests, including the six packaged role views,
are mandatory in the native report.

Retain the managed-image direction checks, previous launch configurations,
current component pins and the existing permission-operation contract. Component
publication and unit evidence alone do not establish QA browser or deployment acceptance.

Native producer: `6d61ba1b479378429c8aace32fee838cdaa098f8`. Protected release merge: `8ae63c31f7f0352b40abb62e6bf8d4cd4d6c9c78` (identical full tree). JAR SHA256: `36a5e118a3f1f8b3dde8d6a802c613c75da3e33b6b3d7d8cc6d97ba7e5b07083`.

[Native build and scans](https://github.com/PastureStack/orchestration-engine/actions/runs/47240773832) executed 4,375 tests with 0 failures/errors and 1 platform-conditional skip; all 563 mandatory cases ran successfully. [Independent extended CodeQL](https://github.com/PastureStack/orchestration-engine/actions/runs/47240776637) passed at the same producer.

Deployment and the complete browser lifecycle are recorded by the [Server release](https://github.com/PastureStack/server#current-release), separately from this component publication.
