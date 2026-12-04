# Engine 0.183.401

Historical LB listener updates copied the primary's published ports onto its
sidekicks. A retained sidekick could then fail scheduling during rollback because
the restored primary already owned those ports.

Listener updates now target only the primary launch config. Before sidekick
start, native port removal reconciles only undeclared exact duplicates within
the same managed LB, account, service, deployment unit and canonical config
version. The implementation reads the physical instance version through its
typed getter. Default IPv4 binding representations are normalized; explicit
addresses, IPv6, protocols, declared ports and independent ports remain distinct.
No database rewrite or scheduler conflict exception is introduced.

Canonical v2 secondary read projection and strict managed-image upgrade direction
remain. The HTTP operation inventory and authorization schemas are unchanged.

Native producer: `04fb521039e008169d75dba55fe979095b332cee`. Protected merge:
`4271a16f25777d661f2899a99420029b0a51a0df` (identical full tree). JAR SHA256:
`7f4c1c09432e678a8ce46635589160f13c1d5f2813ea6cf619ba186528af28c6`.

[Native gate](https://github.com/PastureStack/orchestration-engine/actions/runs/47270980842)
executed 4,392 tests with zero failures/errors and one existing platform-conditional
skip. All 580 mandatory cases ran, including 12 new ownership/repair cases.
[Independent extended CodeQL](https://github.com/PastureStack/orchestration-engine/actions/runs/47270980820)
passed at the same producer. The CI result parser is tested against incomplete,
skipped, duplicated, failing and falsified reports; those synthetic controls are
not product runtime acceptance.

Component publication does not establish Server deployment or browser lifecycle
acceptance. Use the matching [Server release scope](https://github.com/PastureStack/server#current-release)
for actual UI rollback, independent upgrade/finish, data and restart evidence.
