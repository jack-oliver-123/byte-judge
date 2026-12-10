package com.jack.bytejudge.problem.program.interfaces.http.controller;

import com.jack.bytejudge.common.core.security.SessionIdentity;
import com.jack.bytejudge.common.web.ContractErrorFilter;
import com.jack.bytejudge.common.web.RequestLogFilter;
import com.jack.bytejudge.problem.artifact.application.DefaultRevisionCheckedDraftMutation;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactStore;
import com.jack.bytejudge.problem.artifact.application.port.ArtifactUnitOfWork;
import com.jack.bytejudge.problem.artifact.application.port.DraftArtifactSeam;
import com.jack.bytejudge.problem.audit.application.port.ProblemAudit;
import com.jack.bytejudge.problem.audit.domain.model.ProblemAuditEntry;
import com.jack.bytejudge.problem.interfaces.http.ProblemErrorAdvice;
import com.jack.bytejudge.problem.program.application.DraftProgramService;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import com.jack.bytejudge.problem.program.domain.repository.DraftProgramRepository;
import com.jack.bytejudge.problem.validation.application.port.DraftValidationInvalidator;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

/**
 * Locks the new endpoint contract: multipart field names, the path, the receipt shape and the
 * error exit. Authentication and CSRF live in the filter chain and are not exercised here, so this
 * test covers the protocol translation only.
 */
class DraftProgramControllerTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String DIGEST = "a".repeat(64);
    private static final String URL = "/api/v1/admin/problems/1/draft/program";
    private static final byte[] CONTENT = "class Validation {}\n".getBytes(StandardCharsets.UTF_8);
    private static final java.time.Instant UPDATED = java.time.Instant.parse("2026-12-09T10:00:00Z");

    private final InMemoryPrograms programs = new InMemoryPrograms();
    private final List<ProblemAuditEntry> audits = new ArrayList<>();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var store = new ArtifactStore() {
            @Override
            public StoredArtifact store(java.io.InputStream content) {
                return new StoredArtifact(DIGEST, CONTENT.length);
            }

            @Override
            public byte[] read(String contentDigest, long expectedByteSize) {
                throw new UnsupportedOperationException("read is not used by this test");
            }
        };
        var unitOfWork = new ArtifactUnitOfWork() {
            @Override
            public <T> T execute(Supplier<T> work) {
                return work.get();
            }
        };
        var seam = new DraftArtifactSeam() {
            @Override
            public long lockForArtifact(long problemId, long expectedRevision) {
                return 77L;
            }

            @Override
            public boolean advanceRevision(long draftId, long expectedRevision) {
                return true;
            }
        };
        var invalidator = new DraftValidationInvalidator() {
            @Override
            public void invalidateDraft(long problemId, long draftId, long operatorId,
                                        String operatorAccount, String requestId, String reason) {
                // No validation rounds exist in this contract test.
            }
        };
        ProblemAudit audit = audits::add;
        var service = new DraftProgramService(store, programs,
                new DefaultRevisionCheckedDraftMutation(seam, unitOfWork, invalidator, audit), audit);
        mvc = MockMvcBuilders.standaloneSetup(new DraftProgramController(service))
                .setControllerAdvice(new ProblemErrorAdvice())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .addFilters(new RequestLogFilter(false), new ContractErrorFilter())
                .build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new SessionIdentity(9L, "admin", "admin", 0),
                        null, List.of(new SimpleGrantedAuthority("ROLE_admin"))));
    }

    @Test
    void uploadRegistersTheProgramAndReturnsTheReceipt() throws Exception {
        JsonNode body = send(multipart(URL).file(file()).param("language", "JAVA_21")
                .param("expectedRevision", "10"), "POST");

        assertThat(body.path("code").asInt(-1)).isZero();
        assertThat(body.path("data").path("language").asString()).isEqualTo("JAVA_21");
        assertThat(body.path("data").path("contentDigest").asString()).isEqualTo(DIGEST);
        assertThat(body.path("data").path("byteSize").asLong()).isEqualTo(CONTENT.length);
        assertThat(body.path("data").path("fileName").asString()).isEqualTo("Validation.java");
        assertThat(body.path("data").path("revision").asLong()).isEqualTo(11L);
        assertThat(programs.live).containsKey(ValidationLanguage.JAVA_21);
        assertThat(audits).singleElement().satisfies(entry ->
                assertThat(entry.event().name()).isEqualTo("PROGRAM_UPLOAD"));
    }

    @Test
    void replacementKeepsTheSlotAndReturnsTheNextRevision() throws Exception {
        programs.live.put(ValidationLanguage.JAVA_21, new DraftProgram(31L, 77L,
                ValidationLanguage.JAVA_21, DIGEST, 4L, "Validation.java", UPDATED));

        JsonNode body = send(multipart(URL).file(file()).param("language", "JAVA_21")
                .param("expectedRevision", "12"), "PUT");

        assertThat(body.path("code").asInt(-1)).isZero();
        assertThat(body.path("data").path("revision").asLong()).isEqualTo(13L);
        assertThat(audits).singleElement().satisfies(entry ->
                assertThat(entry.event().name()).isEqualTo("PROGRAM_REPLACE"));
    }

    @Test
    void deletionNeedsOnlyTheRevisionAndReportsTheRemovedProgram() throws Exception {
        programs.live.put(ValidationLanguage.JAVA_21, new DraftProgram(31L, 77L,
                ValidationLanguage.JAVA_21, DIGEST, 4L, "Validation.java", UPDATED));

        var response = mvc.perform(delete(URL).param("expectedRevision", "14")).andReturn()
                .getResponse();

        assertThat(response.getStatus()).isEqualTo(200);
        JsonNode body = JSON.readTree(response.getContentAsString());
        assertThat(body.path("data").path("language").asString()).isEqualTo("JAVA_21");
        assertThat(body.path("data").path("revision").asLong()).isEqualTo(15L);
        assertThat(body.path("data").path("contentDigest").asString()).isEqualTo(DIGEST);
        assertThat(programs.live).isEmpty();
    }

    @Test
    void deletingAnAbsentProgramIsNotFound() throws Exception {
        var response = mvc.perform(delete(URL).param("expectedRevision", "14")).andReturn()
                .getResponse();

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(JSON.readTree(response.getContentAsString()).path("code").asInt(-1)).isEqualTo(40400);
    }

    @Test
    void anUploadWithoutTheLanguagePartIsAnInvalidRequest() throws Exception {
        var response = mvc.perform(multipart(URL).file(file()).param("expectedRevision", "10"))
                .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(JSON.readTree(response.getContentAsString()).path("code").asInt(-1)).isEqualTo(40000);
    }

    private JsonNode send(MockMultipartHttpServletRequestBuilder builder, String method)
            throws Exception {
        builder.with(request -> {
            request.setMethod(method);
            return request;
        });
        var response = mvc.perform(builder).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        return JSON.readTree(response.getContentAsString());
    }

    private static MockMultipartFile file() {
        return new MockMultipartFile("file", "Validation.java", "text/plain", CONTENT);
    }

    private static final class InMemoryPrograms implements DraftProgramRepository {
        private final Map<ValidationLanguage, DraftProgram> live = new LinkedHashMap<>();

        @Override
        public java.util.Optional<DraftProgram> find(long draftId, ValidationLanguage language) {
            return java.util.Optional.ofNullable(live.get(language));
        }

        @Override
        public List<DraftProgram> findByDraftId(long draftId) {
            return List.copyOf(live.values());
        }

        @Override
        public long insert(NewProgram program) {
            live.put(program.language(), new DraftProgram(31L, program.draftId(),
                    program.language(), program.contentDigest(), program.byteSize(),
                    program.fileName(), UPDATED));
            return 31L;
        }

        @Override
        public boolean replaceContent(long draftId, ValidationLanguage language,
                                      String contentDigest, long byteSize, String fileName,
                                      long updatedById) {
            DraftProgram current = live.get(language);
            if (current == null) {
                return false;
            }
            live.put(language, new DraftProgram(current.id(), draftId, language, contentDigest,
                    byteSize, fileName, UPDATED));
            return true;
        }

        @Override
        public boolean delete(long draftId, ValidationLanguage language) {
            return live.remove(language) != null;
        }
    }
}
