package com.jack.bytejudge.problem.interfaces.http;

import com.jack.bytejudge.common.web.ContractErrorFilter;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.problem.artifact.domain.ArtifactGroupLimitException;
import com.jack.bytejudge.problem.artifact.domain.ArtifactTooLargeException;
import com.jack.bytejudge.problem.artifact.domain.InvalidArtifactException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** The HTTP exit must keep the two upload-limit reasons distinct from generic invalid input. */
class ProblemErrorAdviceTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new ProbeController())
                .setControllerAdvice(new ProblemErrorAdvice())
                .addFilters(new RequestLogFilter(false), new ContractErrorFilter())
                .build();
    }

    @Test
    void oversizedArtifactUsesThePayloadTooLargeContract() throws Exception {
        var response = mvc.perform(get("/too-large")).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(JSON.readTree(response.getContentAsString()).path("code").asInt(-1)).isEqualTo(41300);
    }

    @Test
    void twentyFirstGroupUsesTheGroupLimitContract() throws Exception {
        var response = mvc.perform(get("/group-limit")).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(JSON.readTree(response.getContentAsString()).path("code").asInt(-1)).isEqualTo(40001);
    }

    @Test
    void genericInvalidArtifactStillUsesInvalidRequest() throws Exception {
        var response = mvc.perform(get("/invalid")).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(JSON.readTree(response.getContentAsString()).path("code").asInt(-1)).isEqualTo(40000);
    }

    @RestController
    static class ProbeController {
        @GetMapping("/too-large")
        void tooLarge() {
            throw new ArtifactTooLargeException(1_048_576);
        }

        @GetMapping("/group-limit")
        void groupLimit() {
            throw new ArtifactGroupLimitException(20);
        }

        @GetMapping("/invalid")
        void invalid() {
            throw new InvalidArtifactException("bad kind");
        }
    }
}
