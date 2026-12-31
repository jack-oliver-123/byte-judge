package com.jack.bytejudge.user.message.interfaces.http;

import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.user.config.WebErrorAdvice;
import com.jack.bytejudge.user.message.application.MessageQuery;
import com.jack.bytejudge.user.message.domain.MessageRecord;
import com.jack.bytejudge.user.message.domain.MessageNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MessageControllerTest {
    private static final SessionIdentity USER = new SessionIdentity(41, "alice", "user", 0);
    private final MessageQuery queries = mock(MessageQuery.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new MessageController(queries))
            .setControllerAdvice(new WebErrorAdvice())
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();

    @Test
    void sessionDeterminesRecipientAndInvalidParametersAreRejected() throws Exception {
        var record = new MessageRecord(11, 41, "REGISTERED", 7, "报名成功", "你已成功报名。",
                "2026-12-31T10:00:00Z", null, "/contests/7");
        when(queries.page(41, null, 1, 20)).thenReturn(List.of(record));
        when(queries.count(41, null)).thenReturn(1L);
        when(queries.unreadCount(41)).thenReturn(1L);
        when(queries.detail(41, 11)).thenReturn(record);
        when(queries.markRead(41, 11)).thenReturn(new MessageRecord(11, 41, "REGISTERED", 7,
                "报名成功", "你已成功报名。", "2026-12-31T10:00:00Z", "2026-12-31T11:00:00Z", "/contests/7"));

        as(USER);
        mvc.perform(get("/api/v1/me/messages"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].id").value("11"))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].contestId").value("7"));
        mvc.perform(get("/api/v1/me/messages/unread-count"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(1));
        mvc.perform(get("/api/v1/me/messages/11"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.title").value("报名成功"));
        mvc.perform(post("/api/v1/me/messages/11/read"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.readAt").isNotEmpty());
        mvc.perform(delete("/api/v1/me/messages/11"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        verify(queries).delete(41, 11);

        mvc.perform(get("/api/v1/me/messages?pageNum=0")).andExpect(jsonPath("$.code").value(40000));
        mvc.perform(get("/api/v1/me/messages?pageSize=15")).andExpect(jsonPath("$.code").value(40000));
        mvc.perform(get("/api/v1/me/messages?status=ALL")).andExpect(jsonPath("$.code").value(40000));
        mvc.perform(get("/api/v1/me/messages/abc")).andExpect(jsonPath("$.code").value(40000));
        when(queries.detail(41, 99)).thenThrow(new MessageNotFoundException());
        mvc.perform(get("/api/v1/me/messages/99")).andExpect(jsonPath("$.code").value(40400));

        var otherQueries = mock(MessageQuery.class);
        var otherMvc = MockMvcBuilders.standaloneSetup(new MessageController(otherQueries))
                .setControllerAdvice(new WebErrorAdvice())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
        as(new SessionIdentity(42, "bob", "user", 0));
        when(otherQueries.detail(42, 11)).thenReturn(record);
        otherMvc.perform(get("/api/v1/me/messages/11"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        verify(otherQueries).detail(42, 11);
    }

    private void as(SessionIdentity identity) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken
                .authenticated(identity, null, List.of()));
    }
}
