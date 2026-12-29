package com.jack.bytejudge.user.selfprofile.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.user.auth.domain.NotAuthenticatedException;
import com.jack.bytejudge.user.selfprofile.application.SelfProfileService;
import com.jack.bytejudge.user.selfprofile.interfaces.http.dto.ChangePasswordRequest;
import com.jack.bytejudge.user.selfprofile.interfaces.http.dto.UpdateProfileRequest;
import com.jack.bytejudge.user.selfprofile.interfaces.http.vo.SelfProfileView;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Authenticated self-service routes. Identity comes only from the security context. */
@RestController
public class SelfProfileController {
    private final SelfProfileService profiles;

    public SelfProfileController(SelfProfileService profiles) {
        this.profiles = profiles;
    }

    @GetMapping("/api/v1/users/me/profile")
    ApiResponse<SelfProfileView> profile(@AuthenticationPrincipal SessionIdentity identity,
                                         HttpServletRequest request) {
        return ApiResponse.success(SelfProfileView.of(profiles.profile(userId(identity))),
                RequestLogFilter.requestId(request));
    }

    @PostMapping(value = "/api/v1/users/me/profile", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<SelfProfileView> update(@AuthenticationPrincipal SessionIdentity identity,
                                        @RequestBody byte[] rawBody, HttpServletRequest request) {
        UpdateProfileRequest body = UpdateProfileRequest.parse(rawBody);
        return ApiResponse.success(SelfProfileView.of(profiles.update(userId(identity),
                        body.nickname(), body.bio(), body.phone(), RequestLogFilter.requestId(request))),
                RequestLogFilter.requestId(request));
    }

    @PostMapping(value = "/api/v1/users/me/password", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Void> changePassword(@AuthenticationPrincipal SessionIdentity identity,
                                     @RequestBody byte[] rawBody, HttpServletRequest request) {
        ChangePasswordRequest body = ChangePasswordRequest.parse(rawBody);
        String requestId = RequestLogFilter.requestId(request);
        profiles.changePassword(userId(identity), body.oldPassword(), body.newPassword(),
                body.confirmation(), requestId);
        // Every old session is stale by authEpoch. Clearing this one also drops its stored
        // credentials; the response is the signal to sign in again.
        var session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return ApiResponse.success(null, requestId);
    }

    private static long userId(SessionIdentity identity) {
        if (identity == null) {
            throw new NotAuthenticatedException();
        }
        return identity.userId();
    }
}
