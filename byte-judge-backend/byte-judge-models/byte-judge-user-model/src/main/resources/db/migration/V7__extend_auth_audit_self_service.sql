-- FR-02 self-service profile and password changes join the authentication audit stream. Old rows
-- keep their event values; new events only widen the CHECK list.
ALTER TABLE auth_audit
    DROP CHECK ck_auth_audit_event,
    ADD CONSTRAINT ck_auth_audit_event CHECK (event IN (
        'LOGIN', 'LOGOUT', 'IDENTITY_CHECK', 'ADMIN_ACCESS', 'INTERNAL_VERIFY',
        'PROFILE_UPDATE', 'PASSWORD_CHANGE'));
