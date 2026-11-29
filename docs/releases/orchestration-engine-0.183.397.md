# Orchestration Engine 0.183.397

Install Node Agent 0.13.40 alongside Host API 0.38.12. Node 0.13.39 retained an
exact 0.38.11 admission contract, so an active node could refuse the newer Host
API process. The independently released Node correction and its native published
producer test restore that contract without an embedded fallback or weakened
authorization. The wrapper image remains 1.2.37.

No Java authorization, schema, service lifecycle or endpoint behavior changes.
The new default package URL is consumed through the normal authenticated,
SHA-256-verified configcontent installer. Existing operator overrides remain.
Adopt through a new immutable Server release; retain its predecessor and native
rollback points. Browser stream and three-host binary readback are separate QA
requirements and are not inferred from the native build result.
