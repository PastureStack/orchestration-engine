# Engine 0.183.402 candidate

Actual QA recovery found that ObjectManager.children returns historical removed
Port records. Although native cleanup removed the duplicate sidekick ports,
Allocator included them again in a new reservation, leaving rollback blocked.

New scheduling requests now exclude only records with a non-null physical removed
timestamp. Active and inactive, still-owned ports keep their normal reservation
checks. Explicit release requests retain removed records so ownership can still
be released. No scheduler conflict check, role or API schema is relaxed.

Three mandatory native regressions cover mixed historical/live ports, an entirely
removed set and the separate release path. These tests and component publication
do not establish browser rollback/finish or deployment acceptance; those require
the matching Server's actual QA transactions.
