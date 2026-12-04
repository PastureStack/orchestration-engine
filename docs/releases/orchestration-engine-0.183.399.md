# Engine 0.183.399 candidate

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
current component pins and the existing permission-operation contract. Candidate
source and unit evidence do not claim QA browser or deployment acceptance.
