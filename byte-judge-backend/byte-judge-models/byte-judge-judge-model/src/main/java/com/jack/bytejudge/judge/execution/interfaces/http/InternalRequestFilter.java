package com.jack.bytejudge.judge.execution.interfaces.http;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Correlation and caching policy for the internal execution endpoint: accepts a bounded opaque
 * {@code X-Request-ID} from the caller (otherwise generates one), echoes it back and marks the
 * response {@code no-store}. The identifier is used in logs only; it never becomes a verdict input.
 */
public final class InternalRequestFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-ID";
    public static final String REQUEST_ID = "byteJudge.internalRequestId";
    private static final Pattern ACCEPTED_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    public static String requestId(HttpServletRequest request) {
        Object id = request.getAttribute(REQUEST_ID);
        return id == null ? "" : id.toString();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String supplied = request.getHeader(HEADER);
        String id = supplied != null && ACCEPTED_ID.matcher(supplied).matches()
                ? supplied : UUID.randomUUID().toString();
        request.setAttribute(REQUEST_ID, id);
        response.setHeader(HEADER, id);
        response.setHeader("Cache-Control", "no-store");
        chain.doFilter(request, response);
    }
}
