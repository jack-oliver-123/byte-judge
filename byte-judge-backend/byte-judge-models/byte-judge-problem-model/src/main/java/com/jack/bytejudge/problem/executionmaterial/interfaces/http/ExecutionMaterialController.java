package com.jack.bytejudge.problem.executionmaterial.interfaces.http;

import com.jack.bytejudge.common.core.response.ApiResponse;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.problem.executionmaterial.application.ExecutionMaterialService;
import com.jack.bytejudge.problem.executionmaterial.application.ExecutionMaterialService.MaterialUnavailableException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Internal, authenticated read of a served version's frozen judging material. */
@RestController
public final class ExecutionMaterialController {
    private final ExecutionMaterialGuard guard;
    private final ExecutionMaterialService materials;

    public ExecutionMaterialController(ExecutionMaterialGuard guard, ExecutionMaterialService materials) {
        this.guard = guard;
        this.materials = materials;
    }

    @GetMapping(value = "/internal/v1/problems/{id:\\d+}/execution-material",
            produces = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<ExecutionMaterialService.Material> read(@PathVariable long id,
                                                        HttpServletRequest request) {
        if (!guard.accepts(request)) {
            throw new MaterialAccessDeniedException();
        }
        try {
            return ApiResponse.success(materials.read(id), RequestLogFilter.requestId(request));
        } catch (MaterialUnavailableException unavailable) {
            throw new MaterialNotFoundException();
        }
    }

    /** Both exceptions are mapped by the single ProblemErrorAdvice; no reason leaks to the caller. */
    public static final class MaterialAccessDeniedException extends RuntimeException { }
    public static final class MaterialNotFoundException extends RuntimeException { }
}
