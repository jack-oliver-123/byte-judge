package com.jack.bytejudge.problem.artifact.domain.repository;

import com.jack.bytejudge.problem.artifact.domain.model.ArtifactKind;
import com.jack.bytejudge.problem.artifact.domain.model.ArtifactManifest;
import com.jack.bytejudge.problem.artifact.domain.model.ProblemArtifact;

import java.util.List;
import java.util.Optional;

/** Manifest storage owned by the problem service; no filesystem concerns leak through here. */
public interface ArtifactManifestRepository {

    boolean liveSlotExists(long draftId, ArtifactKind kind, int caseOrder);

    /**
     * Whether the (sample|hidden, caseOrder) group already has a live manifest. An incomplete
     * group with only its input or only its output still counts as one group.
     */
    boolean liveGroupExists(long draftId, ArtifactKind kind, int caseOrder);

    /** Distinct (sample|hidden, caseOrder) groups among live manifests of the draft. */
    int countLiveGroups(long draftId);

    /** Inserts a manifest and returns the identifier assigned by the adapter. */
    long insert(ProblemArtifact artifact);

    List<ArtifactManifest> findLiveByProblemId(long problemId);

    /** Draft-scoped live manifest list; the caller has already locked the draft row. */
    List<ArtifactManifest> findLiveByDraftId(long draftId);

    /**
     * Reads one live manifest inside the draft's scope, so an identifier from another draft can
     * never be reached.
     */
    Optional<ArtifactManifest> findLiveById(long draftId, long artifactId);

    /**
     * Replaces the content identity of one live manifest. The slot (kind, caseOrder) and the
     * display order are immutable here; only the digest, size and display name change.
     */
    boolean updateContent(long draftId, long artifactId, String contentDigest, long byteSize,
                          String fileName);

    /**
     * Physically removes one live manifest, which releases its slot for a later registration. The
     * digest object on the protected volume is intentionally left in place: the same bytes may
     * still be referenced by another manifest.
     */
    boolean deleteLive(long draftId, long artifactId);

    /** Sets the display order of one live manifest; the caller has already range-checked it. */
    boolean updateDisplayOrder(long draftId, long artifactId, int displayOrder);
}
