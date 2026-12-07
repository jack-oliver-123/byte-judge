package com.jack.bytejudge.problem.validation.interfaces.http.vo;

import com.jack.bytejudge.problem.validation.application.result.ValidationCaseList;

import java.util.List;

public record ValidationCaseListView(List<CaseView> cases) {

    public static ValidationCaseListView of(ValidationCaseList list) {
        return new ValidationCaseListView(list.cases().stream().map(caseResult ->
                new CaseView(caseResult.caseNo(), caseResult.kind().name(),
                        caseResult.caseOrder(), caseResult.displayOrder(),
                        caseResult.artifactDigest(),
                        caseResult.verdict() == null ? null : caseResult.verdict().name(),
                        caseResult.evidenceSummary(), caseResult.failureReason())).toList());
    }

    public record CaseView(int caseNo, String kind, int caseOrder, int displayOrder,
                           String artifactDigest, String verdict, String evidenceSummary,
                           String failureReason) {
    }
}
