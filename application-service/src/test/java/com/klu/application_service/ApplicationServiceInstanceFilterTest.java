package com.klu.application_service;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class ApplicationServiceInstanceFilterTest {
    @Test
    void identifiesThePortOfTheInstanceHandlingTheRequest() throws Exception {
        ApplicationServiceInstanceFilter filter = new ApplicationServiceInstanceFilter();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setLocalPort(8093);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getHeader("X-Service-Instance")).isEqualTo("application-service:8093");
    }
}
