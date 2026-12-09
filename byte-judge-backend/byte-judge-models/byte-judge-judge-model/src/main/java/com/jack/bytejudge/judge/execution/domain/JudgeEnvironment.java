package com.jack.bytejudge.judge.execution.domain;

import java.util.List;

/**
 * One immutable language environment the judge can run, resolved from {@code environmentId} in the
 * request. There is deliberately no default environment and no "closest match": a request naming an
 * environment that is not registered here is rejected, because running a similar environment and
 * calling it equivalent is exactly the silent degradation the architecture forbids (10.1, 10.3).
 *
 * @param id the identifier the problem service froze into the validation content digest
 * @param javacPath compiler path inside the sandbox
 * @param javaPath interpreter path inside the sandbox
 * @param sourceFileName file name the program is written as inside the sandbox
 * @param mainClass class the interpreter is started with
 * @param extraJvmFlags fixed JVM flags appended after the heap flag
 * @param heapPercentOfLimit heap ceiling as a percentage of the request's memory limit
 */
public record JudgeEnvironment(String id, String javacPath, String javaPath, String sourceFileName,
                               String mainClass, List<String> extraJvmFlags, int heapPercentOfLimit) {

    public static final int MIN_HEAP_PERCENT = 50;
    public static final int MAX_HEAP_PERCENT = 90;
    /** Used when a configured environment leaves the heap ratio out (512 MiB becomes -Xmx384m). */
    public static final int DEFAULT_HEAP_PERCENT = 75;

    public JudgeEnvironment {
        id = requireText(id, "id", 64);
        javacPath = requireAbsolutePath(javacPath, "javacPath");
        javaPath = requireAbsolutePath(javaPath, "javaPath");
        sourceFileName = requireText(sourceFileName, "sourceFileName", 128);
        mainClass = requireText(mainClass, "mainClass", 128);
        extraJvmFlags = extraJvmFlags == null ? List.of() : List.copyOf(extraJvmFlags);
        heapPercentOfLimit = heapPercentOfLimit == 0 ? DEFAULT_HEAP_PERCENT : heapPercentOfLimit;
        if (heapPercentOfLimit < MIN_HEAP_PERCENT || heapPercentOfLimit > MAX_HEAP_PERCENT) {
            throw new IllegalArgumentException(
                    "The heap percentage must be between " + MIN_HEAP_PERCENT + " and "
                            + MAX_HEAP_PERCENT + ".");
        }
    }

    /** The class file the compiler is asked to cache out of the compile sandbox. */
    public String classFileName() {
        return mainClass + ".class";
    }

    /** The interpreter argument vector, with the heap fixed so peak RSS stays reproducible. */
    public List<String> runArgs(ResourceLimits limits) {
        long heapMiB = Math.max(limits.memoryMiB() * heapPercentOfLimit / 100L, 1L);
        var args = new java.util.ArrayList<String>();
        args.add(javaPath);
        args.add("-Xmx" + heapMiB + "m");
        args.addAll(extraJvmFlags);
        args.add(mainClass);
        return List.copyOf(args);
    }

    /** The compile argument vector; the platform owns every flag (BR-02). */
    public List<String> compileArgs() {
        return List.of(javacPath, "-encoding", "UTF-8", "-d", "/w", sourceFileName);
    }

    /** {@code PATH} for the sandbox command, derived from the configured interpreter. */
    public String sandboxPath() {
        int separator = javaPath.lastIndexOf('/');
        String binDirectory = separator > 0 ? javaPath.substring(0, separator) : "/usr/bin";
        return "PATH=" + binDirectory + ":/usr/bin:/bin";
    }

    private static String requireText(String value, String name, int maxLength) {
        if (value == null || value.isBlank() || value.length() > maxLength) {
            throw new IllegalArgumentException("The environment " + name + " is required.");
        }
        return value;
    }

    private static String requireAbsolutePath(String value, String name) {
        String path = requireText(value, name, 512);
        if (!path.startsWith("/") || path.contains("..")) {
            throw new IllegalArgumentException("The environment " + name + " must be an absolute path.");
        }
        return path;
    }
}
