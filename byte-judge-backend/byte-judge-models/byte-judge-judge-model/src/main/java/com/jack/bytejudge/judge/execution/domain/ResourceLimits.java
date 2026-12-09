package com.jack.bytejudge.judge.execution.domain;

import java.util.concurrent.TimeUnit;

/**
 * Per-test-point resource limits (BR-05). Values arrive from the problem service, which resolves the
 * draft's configured limits or the BR-05 defaults, so there is exactly one place that decides what
 * "no limit configured" means.
 *
 * <p>Ranges are the BR-05 bounds and are rejected rather than clamped: silently shrinking a caller's
 * limit would change what the verdict means.
 */
public record ResourceLimits(int cpuTimeMs, int wallTimeMs, int memoryMiB) {

    public static final int CPU_MIN_MS = 100;
    public static final int CPU_MAX_MS = 10_000;
    public static final int WALL_MIN_MS = 100;
    public static final int WALL_MAX_MS = 30_000;
    public static final int MEMORY_MIN_MIB = 64;
    public static final int MEMORY_MAX_MIB = 2_048;

    public ResourceLimits {
        if (cpuTimeMs < CPU_MIN_MS || cpuTimeMs > CPU_MAX_MS) {
            throw new IllegalArgumentException("cpuTimeMs is outside the accepted range.");
        }
        if (wallTimeMs < WALL_MIN_MS || wallTimeMs > WALL_MAX_MS) {
            throw new IllegalArgumentException("wallTimeMs is outside the accepted range.");
        }
        if (wallTimeMs < cpuTimeMs) {
            throw new IllegalArgumentException("wallTimeMs must not be below cpuTimeMs.");
        }
        if (memoryMiB < MEMORY_MIN_MIB || memoryMiB > MEMORY_MAX_MIB) {
            throw new IllegalArgumentException("memoryMiB is outside the accepted range.");
        }
    }

    /** go-judge reports and expects nanoseconds. */
    public long cpuLimitNanos() {
        return TimeUnit.MILLISECONDS.toNanos(cpuTimeMs);
    }

    public long clockLimitNanos() {
        return TimeUnit.MILLISECONDS.toNanos(wallTimeMs);
    }

    public long memoryLimitBytes() {
        return (long) memoryMiB * 1024L * 1024L;
    }
}
