package com.jack.bytejudge.user.message.interfaces.internal;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.user.auth.interfaces.http.InvalidRequestException;
import com.jack.bytejudge.user.auth.interfaces.http.StrictJson;
import com.jack.bytejudge.user.auth.interfaces.internal.InternalAccessDeniedException;
import com.jack.bytejudge.user.auth.interfaces.internal.InternalCallGuard;
import com.jack.bytejudge.user.message.application.MessageService;
import com.jack.bytejudge.user.message.domain.ContestEvent;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class ContestMessageController {
    private final MessageService messages;
    private final InternalCallGuard guard;

    public ContestMessageController(MessageService messages,
            @Value("${byte-judge.internal.contest-credential}") String credential) {
        if (credential.isBlank() || credential.contains("${")) {
            throw new IllegalStateException("Missing contest credential");
        }
        this.guard = new InternalCallGuard(Map.of("contest", credential));
        this.messages = messages;
    }

    @PostMapping(value = "/internal/v1/contest-messages", consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Void> deliver(@RequestBody byte[] body, HttpServletRequest request) {
        if (!guard.accepts(request)) {
            throw new InternalAccessDeniedException();
        }
        Delivery event = StrictJson.read(body, Delivery.class);
        if (event.eventType() == null) {
            throw new InvalidRequestException();
        }
        ContestEvent type;
        try {
            type = ContestEvent.valueOf(event.eventType());
        } catch (IllegalArgumentException invalid) {
            throw new InvalidRequestException();
        }
        messages.deliver(positive(event.recipientId()), type, positive(event.contestId()),
                positive(event.objectRevision()));
        return ApiResponse.success(null, RequestLogFilter.requestId(request));
    }

    private static long positive(String value) {
        if (value == null || !value.matches("[1-9][0-9]{0,18}")) {
            throw new InvalidRequestException();
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException overflow) {
            throw new InvalidRequestException();
        }
    }

    private record Delivery(String recipientId, String eventType, String contestId, String objectRevision) { }
}
