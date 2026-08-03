package com.smartticket.interceptor;

import com.smartticket.context.BaseContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class JwtTokenInterceptorTest {

    private final JwtTokenInterceptor interceptor = new JwtTokenInterceptor();

    @AfterEach
    void cleanup() {
        BaseContext.removeCurrentId();
    }

    @Test
    void clearsUserContextWhenRequestCompletes() {
        BaseContext.setCurrentId(42L);

        interceptor.afterCompletion(
                new MockHttpServletRequest(),
                new MockHttpServletResponse(),
                new Object(),
                null);

        assertThat(BaseContext.getCurrentId()).isNull();
    }
}
