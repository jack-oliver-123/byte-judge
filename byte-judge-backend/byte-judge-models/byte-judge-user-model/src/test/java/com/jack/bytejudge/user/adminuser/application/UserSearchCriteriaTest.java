package com.jack.bytejudge.user.adminuser.application;

import com.jack.bytejudge.user.account.domain.AccountStatus;
import com.jack.bytejudge.user.adminuser.application.command.SearchUsersCommand;
import com.jack.bytejudge.user.adminuser.domain.InvalidUserManagementRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserSearchCriteriaTest {
    private static final String MOBILE = "138" + "0013" + "8000";

    @Test
    void blankInputsBecomeAbsentFiltersWithDefaultPagination() {
        UserSearchCriteria criteria = UserSearchCriteria.from(new SearchUsersCommand(
                " ", "  ", "", "\t", null, null, null));

        assertThat(criteria.id()).isNull();
        assertThat(criteria.phoneDigits()).isNull();
        assertThat(criteria.nicknamePattern()).isNull();
        assertThat(criteria.accountPattern()).isNull();
        assertThat(criteria.status()).isNull();
        assertThat(criteria.pageNum()).isEqualTo(1);
        assertThat(criteria.pageSize()).isEqualTo(20);
        assertThat(criteria.offset()).isZero();
    }

    @Test
    void exactFiltersAreNormalizedAndTextFiltersAreEscaped() {
        UserSearchCriteria criteria = UserSearchCriteria.from(new SearchUsersCommand(
                " 42 ", " +" + MOBILE + " ", " 50%_! ", "  ABC_xy% ", " disabled ", 3, 50));

        assertThat(criteria.id()).isEqualTo(42L);
        assertThat(criteria.phoneDigits()).isEqualTo(MOBILE);
        assertThat(criteria.nicknamePattern()).isEqualTo("%50!%!_!!%");
        assertThat(criteria.accountPattern()).isEqualTo("%abc!_xy!%%");
        assertThat(criteria.status()).isEqualTo(AccountStatus.DISABLED);
        assertThat(criteria.offset()).isEqualTo(100L);
    }

    @Test
    void nicknameIsNotLowercasedBecauseItIsStoredVerbatim() {
        UserSearchCriteria criteria = UserSearchCriteria.from(new SearchUsersCommand(
                null, null, "  Zhang% ", null, null, null, null));
        assertThat(criteria.nicknamePattern()).isEqualTo("%Zhang!%%");
    }

    @Test
    void invalidPaginationStatusIdAndPhoneAreRejected() {
        assertThatThrownBy(() -> UserSearchCriteria.from(commandWith("pageNum", 0)))
                .isInstanceOf(InvalidUserManagementRequestException.class);
        assertThatThrownBy(() -> UserSearchCriteria.from(commandWith("pageSize", 15)))
                .isInstanceOf(InvalidUserManagementRequestException.class);
        assertThatThrownBy(() -> UserSearchCriteria.from(commandWith("status", "LOCKED")))
                .isInstanceOf(InvalidUserManagementRequestException.class);
        assertThatThrownBy(() -> UserSearchCriteria.from(commandWith("id", "12x")))
                .isInstanceOf(InvalidUserManagementRequestException.class);
        assertThatThrownBy(() -> UserSearchCriteria.from(commandWith("phone", "138-0013-8000")))
                .isInstanceOf(InvalidUserManagementRequestException.class);
    }

    private static SearchUsersCommand commandWith(String field, Object value) {
        Object[] values = {null, null, null, null, null, null, null};
        switch (field) {
            case "pageNum" -> values[5] = value;
            case "pageSize" -> values[6] = value;
            case "status" -> values[4] = value;
            case "id" -> values[0] = value;
            case "phone" -> values[1] = value;
            default -> throw new IllegalArgumentException(field);
        }
        return new SearchUsersCommand((String) values[0], (String) values[1], (String) values[2],
                (String) values[3], (String) values[4], (Integer) values[5], (Integer) values[6]);
    }
}
