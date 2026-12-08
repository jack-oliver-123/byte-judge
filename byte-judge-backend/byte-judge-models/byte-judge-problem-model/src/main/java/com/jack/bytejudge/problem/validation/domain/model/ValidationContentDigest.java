package com.jack.bytejudge.problem.validation.domain.model;

import com.jack.bytejudge.problem.admin.domain.model.DraftContent;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest;
import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The single frozen algorithm for the publish-validation content fingerprint (spec 004 D2.3).
 *
 * <p>Canonical form is a JSON object with a fixed key order, explicit nulls (a null field and an
 * absent field are different documents), decimal integers and UTF-8 strings. The artifact list is
 * sorted by (kind, caseOrder, displayOrder, artifactId) and contains only the identity and size
 * facts from the frozen manifest; the file name is display metadata and is deliberately excluded.
 * The program list is sorted by language and carries the identity of the bytes being verified with,
 * so editing, replacing or deleting the program changes the digest exactly as editing test data
 * does; a program's row identifier is excluded because the digest describes content, and deleting
 * a program then re-uploading the same bytes restores the same content.
 *
 * <p>Any failure while building or serialising the document is reported as unknown, never as an
 * empty list or a conditionally-equal document.
 */
public final class ValidationContentDigest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Comparator<ArtifactManifest> ARTIFACT_ORDER =
            Comparator.comparing((ArtifactManifest artifact) -> artifact.kind().name())
                    .thenComparingInt(ArtifactManifest::caseOrder)
                    .thenComparingInt(ArtifactManifest::displayOrder)
                    .thenComparingLong(ArtifactManifest::id);
    /** One program per language is the domain invariant; the digest tie-breaker keeps the
     * canonical order total even if a caller ever hands over two entries for the same language. */
    private static final Comparator<DraftProgram> PROGRAM_ORDER =
            Comparator.comparing((DraftProgram program) -> program.language().name())
                    .thenComparing(DraftProgram::contentDigest);

    private ValidationContentDigest() {}

    /** Thrown when the frozen input cannot be represented canonically; the digest is unknown. */
    public static final class UnknownContentException extends RuntimeException {
        public UnknownContentException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static String compute(DraftContent content, List<ArtifactManifest> artifacts,
                                 List<DraftProgram> programs, String language,
                                 String environmentId) {
        if (content == null || artifacts == null || programs == null || language == null
                || environmentId == null) {
            throw new UnknownContentException("Validation input is incomplete.", null);
        }
        try {
            Map<String, Object> document = new LinkedHashMap<>();
            document.put("title", content.title());
            document.put("statement", content.statement());
            document.put("inputDescription", content.inputDescription());
            document.put("outputDescription", content.outputDescription());
            document.put("difficulty", content.difficulty() == null ? null : content.difficulty().name());
            document.put("tags", new ArrayList<>(content.tags()));
            document.put("timeLimitCpuMs", content.timeLimitCpuMs());
            document.put("timeLimitWallMs", content.timeLimitWallMs());
            document.put("memoryLimitMiB", content.memoryLimitMiB());
            List<Map<String, Object>> sorted = new ArrayList<>(artifacts.size());
            for (ArtifactManifest artifact : new ArrayList<>(artifacts).stream().sorted(ARTIFACT_ORDER).toList()) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("artifactId", artifact.id());
                entry.put("kind", artifact.kind().name());
                entry.put("caseOrder", artifact.caseOrder());
                entry.put("displayOrder", artifact.displayOrder());
                entry.put("contentDigest", artifact.contentDigest());
                entry.put("byteSize", artifact.byteSize());
                sorted.add(entry);
            }
            document.put("artifacts", sorted);
            List<Map<String, Object>> frozenPrograms = new ArrayList<>(programs.size());
            for (DraftProgram program : new ArrayList<>(programs).stream().sorted(PROGRAM_ORDER).toList()) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("language", program.language().name());
                entry.put("contentDigest", program.contentDigest());
                entry.put("byteSize", program.byteSize());
                frozenPrograms.add(entry);
            }
            document.put("programs", frozenPrograms);
            document.put("language", language);
            document.put("environmentId", environmentId);

            byte[] bytes = JSON.writeValueAsString(document).getBytes(StandardCharsets.UTF_8);
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(sha256.digest(bytes));
        } catch (RuntimeException | NoSuchAlgorithmException failure) {
            throw new UnknownContentException("Validation content digest cannot be computed.", failure);
        }
    }
}
