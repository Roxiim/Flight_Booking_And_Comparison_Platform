package com.flightplatform.backend.monitoring;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Monitoring: gives every request a correlation id. A safe client {@code X-Request-Id} is kept, otherwise a UUID is
 * generated; the id is put in the MDC ({@code requestId}, so it appears on every log line of the request, plain or
 * JSON) and in the response header. One access line per request: method, path (never the query string), status and
 * duration; no headers or bodies, so no passwords, tokens, document numbers or QR codes reach the logs.
 */
public class RequestIdFilter extends OncePerRequestFilter {
    public static final String HEADER = "X-Request-Id";
    public static final String MDC_KEY = "requestId";
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final Logger log = LoggerFactory.getLogger(RequestIdFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String incoming = request.getHeader(HEADER);
        String requestId = incoming != null && SAFE_ID.matcher(incoming).matches() ? incoming : UUID.randomUUID().toString();
        MDC.put(MDC_KEY, requestId);
        response.setHeader(HEADER, requestId);
        long started = System.nanoTime();
        boolean failed = true;
        try {
            chain.doFilter(request, response);
            failed = false;
        } finally {
            long millis = (System.nanoTime() - started) / 1_000_000;
            String path = request.getRequestURI().replaceAll("\\p{Cntrl}", "_");
            int status = failed ? 500 : response.getStatus();
            if (path.startsWith("/actuator")) {
                log.debug("{} {} -> {} in {} ms", request.getMethod(), path, status, millis);
            } else {
                log.info("{} {} -> {} in {} ms", request.getMethod(), path, status, millis);
            }
            MDC.remove(MDC_KEY);
        }
    }
}
