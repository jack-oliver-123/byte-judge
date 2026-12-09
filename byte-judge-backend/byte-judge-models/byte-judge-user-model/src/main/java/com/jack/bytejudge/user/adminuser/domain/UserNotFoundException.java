package com.jack.bytejudge.user.adminuser.domain;

/**
 * The target is either absent or an administrator. Both cases answer the same 404 so the
 * management API does not disclose which administrator accounts exist.
 */
public final class UserNotFoundException extends RuntimeException {
    public UserNotFoundException() {
        super("User not found.", null, false, false);
    }
}
