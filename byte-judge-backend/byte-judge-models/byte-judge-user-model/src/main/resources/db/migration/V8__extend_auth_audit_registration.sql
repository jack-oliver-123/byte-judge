-- FR-01 public registration joins the authentication audit stream. Old rows keep their event
-- values; new events only widen the CHECK list.
ALTER TABLE auth_audit
    DROP CHECK ck_auth_audit_event,
    ADD CONSTRAINT ck_auth_audit_event CHECK (event IN (
        'REGISTER', 'LOGIN', 'LOGOUT', 'IDENTITY_CHECK', 'ADMIN_ACCESS', 'INTERNAL_VERIFY',
        'PROFILE_UPDATE', 'PASSWORD_CHANGE'));
