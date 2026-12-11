package com.cpq;

import com.cpq.ratelimit.RateLimitFilter;
import com.cpq.ratelimit.SlidingWindowRateLimiter;
import com.cpq.tenant.TenantContext;
import com.cpq.tenant.TenantHeaderFilter;
import com.cpq.web.CorrelationIdFilter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class Slice1CoreTests {

    @Test
    void rateLimiterEnforcesPerIpWindowAndIsolatesClients() {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-11T10:00:00Z"), ZoneOffset.UTC);
        SlidingWindowRateLimiter limiter = new SlidingWindowRateLimiter(2, fixedClock);

        assertThat(limiter.check("10.0.0.1").allowed()).isTrue();
        assertThat(limiter.check("10.0.0.1").allowed()).isTrue();

        SlidingWindowRateLimiter.RateLimitDecision blocked = limiter.check("10.0.0.1");
        assertThat(blocked.allowed()).isFalse();
        assertThat(blocked.retryAfterSeconds()).isGreaterThanOrEqualTo(1L);

        assertThat(limiter.check("10.0.0.2").allowed()).isTrue();
    }

    @Test
    void tenantContextValidatesSlugsAndClearsSafely() {
        assertThat(TenantContext.isValidSlug("acme-cloud")).isTrue();
        assertThat(TenantContext.isValidSlug("nordic-medtech")).isTrue();
        assertThat(TenantContext.isValidSlug("../etc/passwd")).isFalse();
        assertThat(TenantContext.isValidSlug("ACME_UPPER")).isFalse();
        assertThat(TenantContext.isValidSlug("")).isFalse();

        TenantContext.setTenantId("acme-cloud");
        assertThat(TenantContext.requireTenantId()).isEqualTo("acme-cloud");
        TenantContext.clear();
        assertThat(TenantContext.getTenantId()).isEmpty();
    }

    @Test
    void correlationFilterGeneratesAndEchoesHeader() throws Exception {
        CorrelationIdFilter filter = new CorrelationIdFilter();

        MockHttpServletRequest req1 = new MockHttpServletRequest("GET", "/api/v1/status");
        MockHttpServletResponse res1 = new MockHttpServletResponse();
        filter.doFilter(req1, res1, new MockFilterChain());
        assertThat(res1.getHeader(CorrelationIdFilter.CORRELATION_HEADER)).isNotBlank();

        MockHttpServletRequest req2 = new MockHttpServletRequest("GET", "/api/v1/status");
        req2.addHeader(CorrelationIdFilter.CORRELATION_HEADER, "req-trace-123");
        MockHttpServletResponse res2 = new MockHttpServletResponse();
        filter.doFilter(req2, res2, new MockFilterChain());
        assertThat(res2.getHeader(CorrelationIdFilter.CORRELATION_HEADER)).isEqualTo("req-trace-123");
    }

    @Test
    void tenantHeaderFilterRejectsMalformedSlugWithProblemJson() throws Exception {
        TenantHeaderFilter filter = new TenantHeaderFilter();
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/status");
        req.addHeader(TenantContext.TENANT_HEADER, "INVALID TENANT!");
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, new MockFilterChain());

        assertThat(res.getStatus()).isEqualTo(400);
        assertThat(res.getContentType()).contains("application/problem+json");
        assertThat(TenantContext.getTenantId()).isEmpty();
    }

    @Test
    void rateLimitFilterReturns429WithRetryAfterAndSkipsActuator() throws Exception {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        RateLimitFilter filter = new RateLimitFilter(1, registry);

        MockHttpServletRequest req1 = new MockHttpServletRequest("GET", "/api/v1/status");
        req1.setRemoteAddr("192.0.2.55");
        MockHttpServletResponse res1 = new MockHttpServletResponse();
        filter.doFilter(req1, res1, new MockFilterChain());
        assertThat(res1.getStatus()).isEqualTo(200);

        MockHttpServletRequest req2 = new MockHttpServletRequest("GET", "/api/v1/status");
        req2.setRemoteAddr("192.0.2.55");
        MockHttpServletResponse res2 = new MockHttpServletResponse();
        filter.doFilter(req2, res2, new MockFilterChain());
        assertThat(res2.getStatus()).isEqualTo(429);
        assertThat(res2.getHeader("Retry-After")).isNotBlank();
        assertThat(res2.getContentType()).contains("application/problem+json");

        MockHttpServletRequest actuatorReq = new MockHttpServletRequest("GET", "/actuator/health");
        actuatorReq.setRemoteAddr("192.0.2.55");
        MockHttpServletResponse actuatorRes = new MockHttpServletResponse();
        filter.doFilter(actuatorReq, actuatorRes, new MockFilterChain());
        assertThat(actuatorRes.getStatus()).isEqualTo(200);
    }
}
