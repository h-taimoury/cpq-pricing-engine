package com.cpq.tenant;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class TenantHeaderFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String rawTenant = request.getHeader(TenantContext.TENANT_HEADER);
        try {
            if (rawTenant != null && !rawTenant.isBlank()) {
                String trimmed = rawTenant.trim();
                if (!TenantContext.isValidSlug(trimmed)) {
                    response.setStatus(HttpStatus.BAD_REQUEST.value());
                    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                    response.getWriter().write(
                            "{\"type\":\"about:blank\",\"title\":\"Invalid Tenant Header\",\"status\":400,"
                                    + "\"detail\":\"Header X-Tenant-Id must match ^[a-z0-9][a-z0-9-]{0,62}$.\"}"
                    );
                    return;
                }
                TenantContext.setTenantId(trimmed);
                MDC.put("tenant_id", trimmed);
            }
            filterChain.doFilter(request, response);
        } finally {
            TenantContext.clear();
            MDC.remove("tenant_id");
        }
    }
}
