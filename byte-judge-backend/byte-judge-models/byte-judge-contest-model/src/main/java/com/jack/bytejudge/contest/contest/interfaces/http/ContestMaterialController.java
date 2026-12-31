package com.jack.bytejudge.contest.contest.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.web.InternalCallGuard;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.contest.contest.application.ContestPlayService;
import com.jack.bytejudge.contest.contest.domain.ContestMaterial;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException;
import com.jack.bytejudge.contest.contest.domain.ContestRejectedException.Reason;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Hidden frozen material for one contest problem version; protected by a dedicated credential. */
@RestController
public final class ContestMaterialController {
    private final InternalCallGuard guard;
    private final ContestPlayService play;

    public ContestMaterialController(ContestPlayService play,
                                     @org.springframework.beans.factory.annotation.Qualifier("contestSubmissionMaterialGuard")
                                     InternalCallGuard submissionMaterialGuard) {
        this.play = play;
        this.guard = submissionMaterialGuard;
    }

    @GetMapping(value = "/internal/v1/contests/{id:\\d+}/problems/{position:\\d+}/material",
            produces = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<ContestMaterial> read(@PathVariable long id, @PathVariable int position,
                                      @RequestParam String versionId, HttpServletRequest request) {
        if (!guard.accepts(request)) {
            throw new ContestRejectedException(Reason.FIXTURE_DISABLED, "内部凭据不合法。");
        }
        return ApiResponse.success(play.material(id, position, Long.parseLong(versionId)),
                RequestLogFilter.requestId(request));
    }
}
