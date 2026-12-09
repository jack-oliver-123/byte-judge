package com.jack.bytejudge.user.adminuser.interfaces.http.controller;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.user.adminuser.application.AdminActor;
import com.jack.bytejudge.user.adminuser.application.AdminUserService;
import com.jack.bytejudge.user.adminuser.application.UserSearchCriteria;
import com.jack.bytejudge.user.adminuser.domain.InvalidUserManagementRequestException;
import com.jack.bytejudge.user.adminuser.interfaces.http.AdminUserJson;
import com.jack.bytejudge.user.adminuser.interfaces.http.dto.PhoneRevealRequest;
import com.jack.bytejudge.user.adminuser.interfaces.http.dto.SearchUsersRequest;
import com.jack.bytejudge.user.adminuser.interfaces.http.dto.UpdateStatusRequest;
import com.jack.bytejudge.user.adminuser.interfaces.http.vo.PhoneRevealView;
import com.jack.bytejudge.user.adminuser.interfaces.http.vo.UserPageView;
import com.jack.bytejudge.user.adminuser.interfaces.http.vo.UserStatusView;
import com.jack.bytejudge.user.adminuser.interfaces.http.vo.UserSummaryView;
import com.jack.bytejudge.user.auth.domain.NotAuthenticatedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ordinary-user management. Authentication, administrator role and per-request identity
 * revalidation are enforced by the security chain before this controller runs; it never reads
 * identity headers or accepts a role from the request body.
 */
@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {
    private final AdminUserService users;

    public AdminUserController(AdminUserService users) {
        this.users = users;
    }

    @PostMapping(value = "/search", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<UserPageView> search(@AuthenticationPrincipal SessionIdentity identity,
                                     @RequestBody byte[] rawBody, HttpServletRequest request) {
        SearchUsersRequest body = AdminUserJson.read(rawBody, SearchUsersRequest.class);
        UserPageView page = UserPageView.from(users.search(UserSearchCriteria.from(body.toCommand()),
                actor(identity, request)));
        return ApiResponse.success(page, RequestLogFilter.requestId(request));
    }

    @GetMapping("/{id}")
    ApiResponse<UserSummaryView> detail(@AuthenticationPrincipal SessionIdentity identity,
                                        @PathVariable String id, HttpServletRequest request) {
        actor(identity, request);
        return ApiResponse.success(UserSummaryView.from(users.detail(parseId(id))),
                RequestLogFilter.requestId(request));
    }

    @PostMapping(value = "/{id}/phone", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<PhoneRevealView> revealPhone(@AuthenticationPrincipal SessionIdentity identity,
                                             @PathVariable String id,
                                             @RequestBody byte[] rawBody,
                                             HttpServletRequest request,
                                             HttpServletResponse response) {
        PhoneRevealRequest body = AdminUserJson.read(rawBody, PhoneRevealRequest.class);
        long targetId = parseId(id);
        PhoneRevealView reveal = PhoneRevealView.from(
                users.revealPhone(targetId, body.reason(), actor(identity, request)));
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return ApiResponse.success(reveal, RequestLogFilter.requestId(request));
    }

    @PutMapping(value = "/{id}/status", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<UserStatusView> updateStatus(@AuthenticationPrincipal SessionIdentity identity,
                                             @PathVariable String id,
                                             @RequestBody byte[] rawBody,
                                             HttpServletRequest request) {
        UpdateStatusRequest body = AdminUserJson.read(rawBody, UpdateStatusRequest.class);
        UserStatusView status = UserStatusView.from(users.changeStatus(parseId(id), body.status(),
                actor(identity, request)));
        return ApiResponse.success(status, RequestLogFilter.requestId(request));
    }

    private static AdminActor actor(SessionIdentity identity, HttpServletRequest request) {
        if (identity == null) {
            throw new NotAuthenticatedException();
        }
        return new AdminActor(identity.userId(), identity.account(), RequestLogFilter.requestId(request));
    }

    private static long parseId(String raw) {
        if (raw == null || raw.isEmpty()
                || !raw.chars().allMatch(digit -> digit >= '0' && digit <= '9')) {
            throw new InvalidUserManagementRequestException("Invalid user id.");
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException invalid) {
            throw new InvalidUserManagementRequestException("Invalid user id.");
        }
    }
}
