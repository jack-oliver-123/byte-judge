package com.jack.bytejudge.user.adminuser.interfaces.http;

import com.jack.bytejudge.user.adminuser.domain.InvalidUserManagementRequestException;
import com.jack.bytejudge.user.adminuser.interfaces.http.dto.PhoneRevealRequest;
import com.jack.bytejudge.user.adminuser.interfaces.http.dto.SearchUsersRequest;
import com.jack.bytejudge.user.adminuser.interfaces.http.dto.UpdateStatusRequest;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdminUserJsonTest {

    @Test
    void absentOptionalFieldsStayAbsentAndAreNotDefaultedByTheParser() {
        SearchUsersRequest request = AdminUserJson.read("{}".getBytes(StandardCharsets.UTF_8),
                SearchUsersRequest.class);
        assertThat(request.id()).isNull();
        assertThat(request.phone()).isNull();
        assertThat(request.pageNum()).isNull();
        assertThat(request.pageSize()).isNull();
    }

    @Test
    void unknownFieldsDuplicateKeysAndTrailingContentAreRejected() {
        assertThatThrownBy(() -> AdminUserJson.read(
                "{\"id\":\"1\",\"role\":\"admin\"}".getBytes(StandardCharsets.UTF_8),
                SearchUsersRequest.class)).isInstanceOf(InvalidUserManagementRequestException.class);
        assertThatThrownBy(() -> AdminUserJson.read(
                "{\"status\":\"NORMAL\",\"status\":\"DISABLED\"}".getBytes(StandardCharsets.UTF_8),
                UpdateStatusRequest.class)).isInstanceOf(InvalidUserManagementRequestException.class);
        assertThatThrownBy(() -> AdminUserJson.read(
                "{\"reason\":\"x\"} {}".getBytes(StandardCharsets.UTF_8),
                PhoneRevealRequest.class)).isInstanceOf(InvalidUserManagementRequestException.class);
    }

    @Test
    void numericToTextAndTextToNumberCoercionIsRejected() {
        assertThatThrownBy(() -> AdminUserJson.read(
                "{\"id\":123}".getBytes(StandardCharsets.UTF_8), SearchUsersRequest.class))
                .isInstanceOf(InvalidUserManagementRequestException.class);
        assertThatThrownBy(() -> AdminUserJson.read(
                "{\"pageNum\":\"2\"}".getBytes(StandardCharsets.UTF_8), SearchUsersRequest.class))
                .isInstanceOf(InvalidUserManagementRequestException.class);
        assertThatThrownBy(() -> AdminUserJson.read(
                "{\"pageNum\":2.5}".getBytes(StandardCharsets.UTF_8), SearchUsersRequest.class))
                .isInstanceOf(InvalidUserManagementRequestException.class);
    }

    @Test
    void validBodiesParseWithTheirDeclaredTypes() {
        SearchUsersRequest request = AdminUserJson.read(
                "{\"id\":\"42\",\"status\":\"DISABLED\",\"pageNum\":2,\"pageSize\":50}"
                        .getBytes(StandardCharsets.UTF_8), SearchUsersRequest.class);
        assertThat(request.id()).isEqualTo("42");
        assertThat(request.pageNum()).isEqualTo(2);
        assertThat(request.pageSize()).isEqualTo(50);
        assertThat(AdminUserJson.read("{\"reason\":\"order check\"}".getBytes(StandardCharsets.UTF_8),
                PhoneRevealRequest.class).reason()).isEqualTo("order check");
    }
}
