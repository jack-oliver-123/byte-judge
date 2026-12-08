package com.jack.bytejudge.problem.program.domain.repository;

import com.jack.bytejudge.problem.program.domain.model.DraftProgram;
import com.jack.bytejudge.problem.validation.domain.model.ValidationLanguage;

import java.util.List;
import java.util.Optional;

/** Program storage owned by the problem service; no filesystem concerns leak through here. */
public interface DraftProgramRepository {

    /** One language's program inside the draft's scope; the caller has locked the draft row. */
    Optional<DraftProgram> find(long draftId, ValidationLanguage language);

    /** Every program of the draft, ordered by language; validation and detail both read this. */
    List<DraftProgram> findByDraftId(long draftId);

    /**
     * Inserts one program and returns the identifier assigned by the adapter.
     *
     * @throws com.jack.bytejudge.problem.program.domain.ProgramSlotOccupiedException when the slot
     *         was filled by a concurrent writer and the unique key rejected the row
     */
    long insert(NewProgram program);

    /**
     * Replaces the content identity of the draft's program for one language. The slot identity is
     * immutable here; only the digest, size, display name and updater change.
     */
    boolean replaceContent(long draftId, ValidationLanguage language, String contentDigest,
                           long byteSize, String fileName, long updatedById);

    /**
     * Removes the program so the slot can be registered again. The digest object on the protected
     * volume is intentionally left in place: the same bytes may still be referenced elsewhere.
     */
    boolean delete(long draftId, ValidationLanguage language);

    /** Flat row passed to the insert statement; {@code operatorId} becomes both actors. */
    record NewProgram(long draftId, ValidationLanguage language, String contentDigest, long byteSize,
                      String fileName, long operatorId) {
    }
}
