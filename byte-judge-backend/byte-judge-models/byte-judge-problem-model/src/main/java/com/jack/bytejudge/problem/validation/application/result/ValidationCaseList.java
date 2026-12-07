package com.jack.bytejudge.problem.validation.application.result;

import com.jack.bytejudge.problem.validation.domain.model.ValidationCaseResult;

import java.util.List;

public record ValidationCaseList(List<ValidationCaseResult> cases) {
}
