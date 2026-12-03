# Engine 0.183.398

Managed LB normal upgrades reject a lower known release before native mutation. Explicit rollback remains a separate native action. Custom repositories and unknown version schemes retain their ordinary configuration behavior.

Account upgrade now selects only a newer managed target, leaves digest pins and custom images alone, preserves both primary and secondary previous launch configs, and waits only for work actually scheduled. Inactive services retain inactive completion. Legacy conversion remains separate from modern image-only replacement.

`lb.instance.image.upgrade` is an optional public recommendation supplied by the Server release. Creation continues using `lb.instance.image`/UUID. No database row or pin rewrite is required to expose the recommendation.

The native JDK 25 gate requires executed environment-upgrade and direct API downgrade regression cases in its Surefire receipts. Actual Web Console transactions are tracked separately.
