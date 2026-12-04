# Engine 0.183.400 candidate

The Web Console uses v2-beta. Its user authorization overlay explicitly removed
`loadBalancerService.secondaryLaunchConfigs`, even after 399 repaired the typed
core and frozen v1 schemas. Expose this already persisted field for reads only;
creation, update, resource methods, actions and other service-kind denials remain
unchanged. Native upgrades continue using the existing validated action.

Five mandatory JDK tests exercise the shipped v2 role overlays and actual GET
resource formatter, including nonempty/null/empty secondary configurations and
the original deny as a negative control. A schema unit pass does not claim the
actual QA browser API or image-only upgrade lifecycle has passed.
