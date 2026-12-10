package com.jack.bytejudge.judge.sandbox;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

/**
 * Where the go-judge sandboxes live and how long a call may take.
 *
 * <p>Two pools are configured because BR-05 gives compilation and a single test point different
 * writable quotas (256 MiB / 4096 files versus 64 MiB / 1024 files) and one go-judge instance serves
 * exactly one mount configuration. {@code compileBaseUrl} and {@code runBaseUrl} both default to
 * {@code baseUrl}, which is only enough for a local single-instance verification: with one instance
 * the two writable quotas are not separated, and production must point them at two pools.
 *
 * <p>The defaults point at the local sandbox and are enough for the judge service to start and
 * register with no sandbox running: building a client opens no connection, so a missing sandbox
 * only surfaces when a call is actually made.
 *
 * <p>The read timeout covers a whole {@code /run} call, which answers only after the command has
 * finished, so it must exceed the largest {@code clockLimit} any request uses (30 s compile, at most
 * 30 s per test point).
 */
@ConfigurationProperties("byte-judge.sandbox")
public record SandboxProperties(URI baseUrl, URI compileBaseUrl, URI runBaseUrl,
                                Duration connectTimeout, Duration readTimeout) {

    public static final URI DEFAULT_BASE_URL = URI.create("http://127.0.0.1:5050");
    public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(2);
    public static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(60);

    public SandboxProperties {
        baseUrl = requireHttpUrl(baseUrl == null ? DEFAULT_BASE_URL : baseUrl, "base-url");
        compileBaseUrl = requireHttpUrl(compileBaseUrl == null ? baseUrl : compileBaseUrl,
                "compile-base-url");
        runBaseUrl = requireHttpUrl(runBaseUrl == null ? baseUrl : runBaseUrl, "run-base-url");
        connectTimeout = connectTimeout == null ? DEFAULT_CONNECT_TIMEOUT : connectTimeout;
        readTimeout = readTimeout == null ? DEFAULT_READ_TIMEOUT : readTimeout;
        if (connectTimeout.isZero() || connectTimeout.isNegative()) {
            throw new IllegalArgumentException("byte-judge.sandbox.connect-timeout must be positive");
        }
        if (readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalArgumentException("byte-judge.sandbox.read-timeout must be positive");
        }
    }

    /** True when both pools are the same instance, so the writable quotas are not separated. */
    public boolean poolsShareOneInstance() {
        return compileBaseUrl.equals(runBaseUrl);
    }

    private static URI requireHttpUrl(URI url, String key) {
        String scheme = url.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                || url.getHost() == null || url.getHost().isBlank()) {
            throw new IllegalArgumentException(
                    "byte-judge.sandbox." + key + " must be an absolute http(s) URL: " + url);
        }
        return url;
    }
}
