package com.jack.bytejudge.judge.execution.domain;

import java.util.Arrays;

/**
 * One test point of a frozen validation snapshot: the standard input, the expected output, and the
 * two frozen case-row numbers the verdict is reported against.
 *
 * <p>The arrays are copied in and out so a caller cannot mutate the snapshot after validation has
 * accepted it; {@link #toString()} is overridden so content never leaks into a log line.
 */
public record ExecutionPoint(int pointNo, String family, int caseOrder, int inputCaseNo,
                             int expectedOutputCaseNo, byte[] input, byte[] expectedOutput) {

    public ExecutionPoint {
        input = input == null ? new byte[0] : input.clone();
        expectedOutput = expectedOutput == null ? new byte[0] : expectedOutput.clone();
    }

    @Override
    public byte[] input() {
        return input.clone();
    }

    @Override
    public byte[] expectedOutput() {
        return expectedOutput.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ExecutionPoint point
                && pointNo == point.pointNo
                && caseOrder == point.caseOrder
                && inputCaseNo == point.inputCaseNo
                && expectedOutputCaseNo == point.expectedOutputCaseNo
                && family.equals(point.family)
                && Arrays.equals(input, point.input)
                && Arrays.equals(expectedOutput, point.expectedOutput);
    }

    @Override
    public int hashCode() {
        return 31 * Integer.hashCode(pointNo) + Arrays.hashCode(input) + Arrays.hashCode(expectedOutput);
    }

    @Override
    public String toString() {
        return "ExecutionPoint[pointNo=" + pointNo + ", family=" + family + ", caseOrder=" + caseOrder
                + ", inputCaseNo=" + inputCaseNo + ", expectedOutputCaseNo=" + expectedOutputCaseNo
                + ", inputBytes=" + input.length + ", expectedOutputBytes=" + expectedOutput.length + "]";
    }
}
