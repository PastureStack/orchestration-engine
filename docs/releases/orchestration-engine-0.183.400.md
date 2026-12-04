# Engine 0.183.400

The Web Console uses v2-beta. Its user authorization overlay explicitly removed
`loadBalancerService.secondaryLaunchConfigs`, even after 399 repaired the typed
core and frozen v1 schemas. Expose this already persisted field for reads only;
creation, update, resource methods, actions and other service-kind denials remain
unchanged. Native upgrades continue using the existing validated action.

Five mandatory JDK tests exercise the shipped v2 role overlays and actual GET
resource formatter, including nonempty/null/empty secondary configurations and
the original deny as a negative control. A schema unit pass does not claim the
actual QA browser API or image-only upgrade lifecycle has passed.

Native producer: `a719db5f87dd1111396a833d808dbb08c2907f47`. Protected release merge: `e28a7b09af5fb2c75f207b8653b0d5cd33cf6cae` (identical full tree). JAR SHA256: `743f227a2773f9c5136e1d498e0563efd3a1c64c9f506d577f0331d0ed852d25`.

[Native gate](https://github.com/PastureStack/orchestration-engine/actions/runs/47256998606) executed 4,380 tests, 0 failures/errors and 1 platform-conditional skip; all 568 mandatory cases ran. [Independent extended CodeQL](https://github.com/PastureStack/orchestration-engine/actions/runs/47256998865) passed at the same producer. Component publication does not establish Server or browser lifecycle acceptance; see the matching [Server release scope](https://github.com/PastureStack/server#current-release).
