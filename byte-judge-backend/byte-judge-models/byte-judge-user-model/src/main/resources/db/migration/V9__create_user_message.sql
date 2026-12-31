CREATE TABLE user_message (
    id BIGINT NOT NULL AUTO_INCREMENT,
    recipient_id BIGINT NOT NULL,
    event_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    contest_id BIGINT NOT NULL,
    object_revision BIGINT NOT NULL,
    title VARCHAR(100) NOT NULL,
    summary VARCHAR(300) NOT NULL,
    target_path VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    read_at TIMESTAMP(6) NULL,
    deleted_at TIMESTAMP(6) NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_user_message_event UNIQUE
        (recipient_id, event_type, contest_id, object_revision),
    CONSTRAINT ck_user_message_event CHECK (event_type IN
        ('REGISTERED', 'RESCHEDULED', 'CANCELLED', 'SETTLED', 'REJUDGED')),
    CONSTRAINT ck_user_message_revision CHECK (object_revision > 0),
    CONSTRAINT fk_user_message_recipient FOREIGN KEY (recipient_id)
        REFERENCES user_account (id),
    INDEX idx_user_message_inbox (recipient_id, deleted_at, created_at, id),
    INDEX idx_user_message_unread (recipient_id, deleted_at, read_at)
) ENGINE = InnoDB;
