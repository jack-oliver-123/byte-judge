package com.jack.bytejudge.problem.validation.domain.model;

/** The four stored round states. UNVERIFIED is computed when no round exists (spec 004 D3). */
public enum ValidationStatus { RUNNING, PASSED, FAILED, INVALIDATED }
