package com.smartticket.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.regex.Pattern;

/**
 * Captures a stable experiment id at the HTTP boundary so asynchronous/streaming metrics can
 * retain it after the servlet thread has returned to the pool.
 */
@Component
@Profile("benchmark")
public class BenchmarkExperimentContextFilter extends OncePerRequestFilter {

    public static final String HEADER_NAME = "X-Benchmark-Experiment-Id";
    public static final String MDC_KEY = "benchmarkExperimentId";
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String experimentId = request.getHeader(HEADER_NAME);
        if (experimentId != null && !SAFE_ID.matcher(experimentId).matches()) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Invalid benchmark experiment id");
            return;
        }
        if (experimentId != null) {
            MDC.put(MDC_KEY, experimentId);
        }
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }
}
