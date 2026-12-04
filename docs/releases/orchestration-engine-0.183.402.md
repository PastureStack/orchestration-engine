# Engine 0.183.402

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

Native producer: `33a286c829693f0be99d5f3e1ad4fd9a1c308e1a`. Protected merge:
`d6d06c7f0fd809522ca04883fc659f3a4209bff0` (identical full tree). JAR SHA256:
`4d78a5de239ed23397653b9c4f0326505be05b3afc0d2c7c918616ebc4f1a6e1`.

[Native gate](https://github.com/PastureStack/orchestration-engine/actions/runs/47276756355)
executed 4,395 tests, zero failures/errors and one existing platform-conditional
skip. All 583 mandatory cases ran. [Independent extended CodeQL](https://github.com/PastureStack/orchestration-engine/actions/runs/47276756562)
passed at the same producer. The exact CI report parser rejected eight deliberately
incomplete or falsified report variants. Component evidence does not establish
Server or browser acceptance; consult the matching [Server release scope](https://github.com/PastureStack/server#current-release).
