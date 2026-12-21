package com.gmart.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RedisRateLimitFilterTest {

    private static GatewayFilterChain chainMarking(AtomicBoolean called) {
        return exchange -> {
            called.set(true);
            return Mono.empty();
        };
    }

    @Test
    void skipsWebhookAndActuatorEndpoints() {
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        RedisRateLimitFilter filter = new RedisRateLimitFilter(redis, true, 1);

        AtomicBoolean webhookCalled = new AtomicBoolean(false);
        MockServerWebExchange webhook = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/payments/razorpay/webhook").build());
        filter.filter(webhook, chainMarking(webhookCalled)).block();
        assertTrue(webhookCalled.get());

        AtomicBoolean actuatorCalled = new AtomicBoolean(false);
        MockServerWebExchange actuator = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/actuator/health").build());
        filter.filter(actuator, chainMarking(actuatorCalled)).block();
        assertTrue(actuatorCalled.get());

        verifyNoInteractions(redis);
    }

    @Test
    void blocksRequestsAboveLimitWith429AndRetryAfter() {
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ReactiveValueOperations<String, String> ops = mock(ReactiveValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.increment(anyString())).thenReturn(Mono.just(3L));

        RedisRateLimitFilter filter = new RedisRateLimitFilter(redis, true, 2);
        AtomicBoolean called = new AtomicBoolean(false);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/products/paged")
                        .header("X-Forwarded-For", "203.0.113.10")
                        .build());

        filter.filter(exchange, chainMarking(called)).block();
        assertFalse(called.get());
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, exchange.getResponse().getStatusCode());
        assertEquals("1", exchange.getResponse().getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
    }

    @Test
    void allowsFirstRequestAndSetsExpiry() {
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ReactiveValueOperations<String, String> ops = mock(ReactiveValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.increment(anyString())).thenReturn(Mono.just(1L));
        when(redis.expire(anyString(), any(Duration.class))).thenReturn(Mono.just(true));

        RedisRateLimitFilter filter = new RedisRateLimitFilter(redis, true, 5);
        AtomicBoolean called = new AtomicBoolean(false);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/products/paged").build());

        filter.filter(exchange, chainMarking(called)).block();
        assertTrue(called.get());
        verify(redis).expire(anyString(), eq(Duration.ofSeconds(2)));
    }

    @Test
    void failsOpenWhenRedisErrors() {
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ReactiveValueOperations<String, String> ops = mock(ReactiveValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.increment(anyString())).thenReturn(Mono.error(new RuntimeException("redis down")));

        RedisRateLimitFilter filter = new RedisRateLimitFilter(redis, true, 1);
        AtomicBoolean called = new AtomicBoolean(false);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/products/paged").build());

        filter.filter(exchange, chainMarking(called)).block();
        assertTrue(called.get());
        assertNull(exchange.getResponse().getStatusCode());
    }
}
