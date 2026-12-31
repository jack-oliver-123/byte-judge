package com.jack.bytejudge.user.message.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.user.auth.domain.NotAuthenticatedException;
import com.jack.bytejudge.user.message.application.MessageQuery;
import com.jack.bytejudge.user.message.domain.InvalidMessageQueryException;
import com.jack.bytejudge.user.message.interfaces.http.vo.MessagePageView;
import com.jack.bytejudge.user.message.interfaces.http.vo.MessageView;
import com.jack.bytejudge.user.message.interfaces.http.vo.UnreadCountView;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MessageController {
    private final MessageQuery queries;

    public MessageController(MessageQuery queries) {
        this.queries = queries;
    }

    @GetMapping("/api/v1/me/messages")
    ApiResponse<MessagePageView> page(@AuthenticationPrincipal SessionIdentity identity,
                                      @RequestParam(required = false) String status,
                                      @RequestParam(required = false) Integer pageNum,
                                      @RequestParam(required = false) Integer pageSize,
                                      HttpServletRequest request) {
        int num = pageNum == null ? 1 : pageNum;
        int size = pageSize == null ? 20 : pageSize;
        String normalized = status == null || status.isBlank() ? null : status;
        if (num < 1 || (size != 10 && size != 20 && size != 50)
                || (normalized != null && !normalized.equals("READ") && !normalized.equals("UNREAD"))) {
            throw new InvalidMessageQueryException();
        }
        String requestId = RequestLogFilter.requestId(request);
        return ApiResponse.success(MessagePageView.from(queries.page(userId(identity), normalized, num, size),
                queries.count(userId(identity), normalized), num, size), requestId);
    }

    @GetMapping("/api/v1/me/messages/unread-count")
    ApiResponse<UnreadCountView> unreadCount(@AuthenticationPrincipal SessionIdentity identity,
                                            HttpServletRequest request) {
        return ApiResponse.success(new UnreadCountView(queries.unreadCount(userId(identity))),
                RequestLogFilter.requestId(request));
    }

    @GetMapping("/api/v1/me/messages/{id}")
    ApiResponse<MessageView> detail(@AuthenticationPrincipal SessionIdentity identity,
                                    @PathVariable String id, HttpServletRequest request) {
        return ApiResponse.success(MessageView.from(queries.detail(userId(identity), parseId(id))),
                RequestLogFilter.requestId(request));
    }

    @PostMapping("/api/v1/me/messages/{id}/read")
    ApiResponse<MessageView> markRead(@AuthenticationPrincipal SessionIdentity identity,
                                      @PathVariable String id, HttpServletRequest request) {
        return ApiResponse.success(MessageView.from(queries.markRead(userId(identity), parseId(id))),
                RequestLogFilter.requestId(request));
    }

    @DeleteMapping("/api/v1/me/messages/{id}")
    ApiResponse<Void> delete(@AuthenticationPrincipal SessionIdentity identity,
                             @PathVariable String id, HttpServletRequest request) {
        queries.delete(userId(identity), parseId(id));
        return ApiResponse.success(null, RequestLogFilter.requestId(request));
    }

    private static long userId(SessionIdentity identity) {
        if (identity == null) {
            throw new NotAuthenticatedException();
        }
        return identity.userId();
    }

    private static long parseId(String id) {
        if (id == null || !id.matches("[1-9][0-9]{0,18}")) {
            throw new InvalidMessageQueryException();
        }
        try {
            return Long.parseLong(id);
        } catch (NumberFormatException overflow) {
            throw new InvalidMessageQueryException();
        }
    }
}
