package com.jack.bytejudge.user.message.interfaces.internal;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.user.auth.interfaces.http.InvalidRequestException;
import com.jack.bytejudge.user.auth.interfaces.http.StrictJson;
import com.jack.bytejudge.user.auth.interfaces.internal.InternalAccessDeniedException;
import com.jack.bytejudge.user.auth.interfaces.internal.InternalCallGuard;
import com.jack.bytejudge.user.message.infrastructure.persistence.mapper.ContestDisplayNameMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Public display names for contest standings; never returns account, phone or status fields. */
@RestController
public final class ContestDisplayNamesController {
    private final InternalCallGuard guard;
    private final ContestDisplayNameMapper names;

    public ContestDisplayNamesController(ContestDisplayNameMapper names,
            @Value("${byte-judge.internal.contest-credential}") String credential) {
        this.guard = new InternalCallGuard(Map.of("contest", credential));
        this.names = names;
    }

    @PostMapping(value = "/internal/v1/contest-display-names",
            consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Map<String, String>> read(@RequestBody byte[] body, HttpServletRequest request) {
        if (!guard.accepts(request)) {
            throw new InternalAccessDeniedException();
        }
        Request dto = StrictJson.read(body, Request.class);
        Map<String, String> result = new HashMap<>();
        if (dto.userIds() != null) {
            List<Long> ids = dto.userIds().stream().limit(200).map(id -> {
                if (!id.matches("[1-9][0-9]{0,18}")) {
                    throw new InvalidRequestException();
                }
                return Long.parseLong(id);
            }).toList();
            if (!ids.isEmpty()) {
                for (ContestDisplayNameMapper.NameRow row : names.findByIds(ids)) {
                    result.put(Long.toString(row.id()), row.nickname());
                }
            }
        }
        return ApiResponse.success(result, RequestLogFilter.requestId(request));
    }

    private record Request(List<String> userIds) { }
}
