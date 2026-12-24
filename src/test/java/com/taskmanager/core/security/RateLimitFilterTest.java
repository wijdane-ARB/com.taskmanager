package com.taskmanager.core.security;

import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.distributed.BucketProxy;
import io.github.bucket4j.redis.lettuce.cas.LettuceBasedProxyManager;
import io.lettuce.core.RedisConnectionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RateLimitFilterTest {
    @ParameterizedTest
    @ValueSource(strings = {"login", "register", "refresh", "verify-email",
            "resend-verification", "forgot-password", "reset-password", "google"})
    void blocksSensitiveRoutesWhenRedisIsUnavailable(String endpoint) throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/v1/auth/" + endpoint);
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        new RateLimitFilter(unavailable(), "").doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getHeader("Retry-After")).isEqualTo("5");
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void accountBucketUnavailabilityAlsoBlocksLogin() throws Exception {
        var redis = (LettuceBasedProxyManager<byte[]>) mock(LettuceBasedProxyManager.class, RETURNS_DEEP_STUBS);
        BucketProxy ipBucket = mock(BucketProxy.class);
        when(ipBucket.tryConsume(1)).thenReturn(true);
        when(redis.builder().build(any(byte[].class), any(BucketConfiguration.class)))
                .thenReturn(ipBucket).thenThrow(new RedisConnectionException("Test Redis disconnected"));

        var request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        request.setContentType("application/json");
        request.setContent("{\"email\":\"audit@example.test\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        new RateLimitFilter(redis, "").doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void logoutCanReachTheApplicationDuringARedisOutage() throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/v1/auth/logout");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        new RateLimitFilter(unavailable(), "").doFilter(request, response, chain);
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void trustsOnlyConfiguredProxyAddresses() {
        var filter = new RateLimitFilter(unavailable(), "192.0.2.0/28, 198.51.100.10");
        var direct = new MockHttpServletRequest();
        direct.setRemoteAddr("203.0.113.2");
        direct.addHeader("X-Forwarded-For", "203.0.113.3");
        assertThat(filter.extractClientIp(direct)).isEqualTo("203.0.113.2");

        var proxied = new MockHttpServletRequest();
        proxied.setRemoteAddr("192.0.2.3");
        proxied.addHeader("X-Forwarded-For", "203.0.113.7, 203.0.113.2, 198.51.100.10");
        assertThat(filter.extractClientIp(proxied)).isEqualTo("203.0.113.2");

        var invalid = new MockHttpServletRequest();
        invalid.setRemoteAddr("192.0.2.3");
        invalid.addHeader("X-Forwarded-For", "203.0.113.8, example.test");
        assertThat(filter.extractClientIp(invalid)).isEqualTo("192.0.2.3");
    }

    @SuppressWarnings("unchecked")
    private LettuceBasedProxyManager<byte[]> unavailable() {
        var redis = (LettuceBasedProxyManager<byte[]>) mock(LettuceBasedProxyManager.class);
        when(redis.builder()).thenThrow(new RedisConnectionException("Test Redis is offline"));
        return redis;
    }
}
