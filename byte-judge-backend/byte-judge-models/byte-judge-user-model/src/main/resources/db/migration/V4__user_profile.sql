-- Optional contact/profile facts for ordinary users. Existing rows keep NULL and are rendered as
-- "—" by the console; none of these values is used for authentication or account lookup.
ALTER TABLE user_account
    ADD COLUMN nickname VARCHAR(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
    ADD COLUMN phone VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD COLUMN phone_digits VARCHAR(15) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD KEY ix_user_account_phone_digits (phone_digits),
    ADD KEY ix_user_account_role_created (role, created_at, id);
