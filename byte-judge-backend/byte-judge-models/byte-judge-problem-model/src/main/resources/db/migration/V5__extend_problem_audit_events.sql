-- Test-data maintenance adds three management facts to the audit trail: a slot file replacement,
-- a slot deletion and a display-order change. The event column is a closed set enforced by a check
-- constraint, so the constraint is widened rather than reusing ARTIFACT_UPLOAD with a new reason:
-- the action itself is the fact, and a shared event would make "which write happened" unqueryable.
ALTER TABLE problem_audit DROP CHECK ck_problem_audit_event;

ALTER TABLE problem_audit ADD CONSTRAINT ck_problem_audit_event CHECK (event IN (
    'PROBLEM_CREATE', 'PROBLEM_UPDATE', 'PROBLEM_DELETE', 'ADMIN_ACCESS', 'ARTIFACT_UPLOAD',
    'ARTIFACT_REPLACE', 'ARTIFACT_DELETE', 'ARTIFACT_ORDER'));
