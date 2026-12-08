package com.jack.bytejudge.judge.sandbox;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

/**
 * Where the go-judge sandbox lives and how long a call may take.
 *
 * <p>The defaults point at the local sandbox and are enough for the judge service to start and
 * register with no sandbox running: building the client opens no connection, so a missing sandbox
 * only surfaces when a call is actually made.
 *
 * <p>The read timeout covers a whole {@code /run} call, which answers only after the command has
 * finished, so it must exceed the largest {@code clockLimit} any request uses.
 */
@ConfigurationProperties("byte-judge.sandbox")
public record SandboxProperties(URI baseUrl, Duration connectTimeout, Duration readTimeout) {

    public static final URI DEFAULT_BASE_URL = URI.create("http://127.0.0.1:5050");
    public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(2);
    public static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(60);

    public SandboxProperties {
        baseUrl = baseUrl == null ? DEFAULT_BASE_URL : baseUrl;
        connectTimeout = connectTimeout == null ? DEFAULT_CONNECT_TIMEOUT : connectTimeout;
        readTimeout = readTimeout == null ? DEFAULT_READ_TIMEOUT : readTimeout;
        String scheme = baseUrl.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                || baseUrl.getHost() == null || baseUrl.getHost().isBlank()) {
            throw new IllegalArgumentException(
                    "byte-judge.sandbox.base-url must be an absolute http(s) URL: " + baseUrl);
        }
        if (connectTimeout.isZero() || connectTimeout.isNegative()) {
            throw new IllegalArgumentException("byte-judge.sandbox.connect-timeout must be positive");
        }
        if (readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalArgumentException("byte-judge.sandbox.read-timeout must be positive");
        }
    }
}
