# Engine 0.183.401 candidate

Keep LB listener ports owned by the primary launch configuration. The former
service-update handler copied them to sidekicks too, leaving a second owner that
failed normal scheduler reservation when an old instance restarted on rollback.

Repair those historical copies before a managed shared-network LB sidekick starts.
Only remove exact published-port duplicates held by its running primary in the
same account, service and deployment unit, absent from the sidekick's matching
canonical launch-config version. Use native port removal and release the child's
ownership only. Retain declared, independent, internal-only and differently bound
ports, snapshots and normal scheduler conflict checks. No direct database rewrite,
runtime patch or broader role/schema authorization change.

Twelve new native cases cover source ownership, historical repair, idempotence,
wrong versions and account/service/deployment-unit boundaries. Component tests do
not establish browser rollback/finish or deployment acceptance; those remain
pending in the matching Server release. Existing v2 sidekick read support and
ordinary managed-image downgrade rejection remain intact.
