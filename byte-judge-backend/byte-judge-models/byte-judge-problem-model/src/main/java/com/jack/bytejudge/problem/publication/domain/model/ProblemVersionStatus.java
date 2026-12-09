package com.jack.bytejudge.problem.publication.domain.model;

/**
 * The two stored version states. {@code PUBLISHED} is the version being served; {@code WITHDRAWN}
 * is history that stays readable (FR-11: 下架不删除历史). A withdrawn version never returns to
 * {@code PUBLISHED} — re-publishing the same content creates a new publication event, so the
 * timeline of what was served when stays monotonic.
 */
public enum ProblemVersionStatus { PUBLISHED, WITHDRAWN }
