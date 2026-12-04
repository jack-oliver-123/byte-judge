package com.jack.bytejudge.problem.artifact.interfaces.http.dto;

import org.springframework.web.multipart.MultipartFile;

/** Replacement multipart fields as received: only the file and the CAS revision are accepted. */
public record ReplaceArtifactRequest(MultipartFile file, long expectedRevision) {
}
