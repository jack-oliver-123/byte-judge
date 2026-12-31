package com.jack.bytejudge.user.selfprofile.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiError;
import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.ContractErrorFilter;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.user.auth.domain.PasswordMismatchException;
import com.jack.bytejudge.user.config.WebErrorAdvice;
import com.jack.bytejudge.user.selfprofile.application.SelfProfileService;
import com.jack.bytejudge.user.selfprofile.domain.model.SelfProfile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Protocol-level guard: only the principal's own data is read or written. */
class SelfProfileControllerTest {
    private final SelfProfileService service = mock(SelfProfileService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new SelfProfileController(service))
            .setControllerAdvice(new WebErrorAdvice())
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .addFilters(new RequestLogFilter(false), new ContractErrorFilter())
            .build();

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void profileReadUsesOnlyThePrincipal() throws Exception {
        signIn(42L);
        when(service.profile(42L)).thenReturn(new SelfProfile("昵称", null, null));

        mvc.perform(get("/api/v1/users/me/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nickname").value("昵称"))
                .andExpect(jsonPath("$.data.bio").doesNotExist())
                .andExpect(jsonPath("$.data.phone").doesNotExist());

        verify(service).profile(42L);
    }

    @Test
    void profileUpdatePassesTheNormalizedOwnedFieldsOnly() throws Exception {
        signIn(42L);
        when(service.update(eq(42L), eq("昵称"), eq("简介"), eq(" 13800138000 "), any()))
                .thenReturn(new SelfProfile("昵称", "简介", "13800138000"));

        mvc.perform(post("/api/v1/users/me/profile")
                        .contentType("application/json")
                        .content("{\"nickname\":\"昵称\",\"bio\":\"简介\",\"phone\":\" 13800138000 \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.phone").value("13800138000"));
    }

    @Test
    void profileBodyWithServerControlledFieldIsRejected() throws Exception {
        signIn(42L);
        mvc.perform(post("/api/v1/users/me/profile")
                        .contentType("application/json")
                        .content("{\"nickname\":\"n\",\"bio\":null,\"phone\":null,\"role\":\"admin\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ApiError.INVALID_REQUEST.code()));
    }

    @Test
    void passwordBodyWithServerControlledFieldIsRejected() throws Exception {
        signIn(42L);
        mvc.perform(post("/api/v1/users/me/password")
                        .contentType("application/json")
                        .content("{\"oldPassword\":\"a\",\"newPassword\":\"b\",\"confirmation\":\"b\",\"role\":\"admin\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ApiError.INVALID_REQUEST.code()));
    }

    @Test
    void wrongOldPasswordUsesItsOwnBusinessCode() throws Exception {
        signIn(42L);
        doThrow(new PasswordMismatchException()).when(service)
                .changePassword(anyLong(), anyString(), anyString(), anyString(), any());

        mvc.perform(post("/api/v1/users/me/password")
                        .contentType("application/json")
                        .content("{\"oldPassword\":\"bad\",\"newPassword\":\"new-password\",\"confirmation\":\"new-password\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ApiError.CURRENT_PASSWORD_MISMATCH.code()));
    }

    private static void signIn(long userId) {
        var identity = new SessionIdentity(userId, "member" + userId, "user", 1L);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                identity, null, List.of()));
    }
}
