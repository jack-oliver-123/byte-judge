-- Optional self-service biography. Existing rows keep NULL; migration leaves every other profile
-- field and the authentication epoch untouched.
ALTER TABLE user_account
    ADD COLUMN bio VARCHAR(2000) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL;
