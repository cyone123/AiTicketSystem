package com.smartticket.config;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class BenchmarkExperimentContextFilterTest {

    private final BenchmarkExperimentContextFilter filter = new BenchmarkExperimentContextFilter();

    @AfterEach
    void cleanMdc() {
        MDC.clear();
    }

    @Test
    void exposesValidExperimentIdDuringRequestAndCleansItAfterwards()
            throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(BenchmarkExperimentContextFilter.HEADER_NAME, "exp:rag-ab.01");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) ->
                assertThat(MDC.get(BenchmarkExperimentContextFilter.MDC_KEY))
                        .isEqualTo("exp:rag-ab.01"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(MDC.get(BenchmarkExperimentContextFilter.MDC_KEY)).isNull();
    }

    @Test
    void rejectsUnsafeExperimentIdBeforeCallingApplication()
            throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(BenchmarkExperimentContextFilter.HEADER_NAME, "exp with spaces");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean invoked = new AtomicBoolean();

        filter.doFilter(request, response, (req, res) -> invoked.set(true));

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(invoked).isFalse();
        assertThat(MDC.get(BenchmarkExperimentContextFilter.MDC_KEY)).isNull();
    }
}
