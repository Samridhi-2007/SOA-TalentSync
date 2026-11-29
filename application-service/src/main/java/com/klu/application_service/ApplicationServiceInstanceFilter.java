package com.klu.application_service;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class ApplicationServiceInstanceFilter extends OncePerRequestFilter {
    private static final Logger LOGGER = LoggerFactory.getLogger(ApplicationServiceInstanceFilter.class);

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        int localPort = request.getLocalPort();
        response.setHeader("X-Service-Instance", "application-service:" + localPort);
        try {
            filterChain.doFilter(request, response);
        } finally {
            LOGGER.info("Application Service instance on port {} handled a request", localPort);
        }
    }
}
