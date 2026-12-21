package com.gmart.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

/**
 * Distributed per-IP sliding-window rate limiter backed by Redis (shared across all gateway replicas).
 * Fails open if Redis is briefly unavailable so a cache outage never takes down checkout.
 */
@Component
public class RedisRateLimitFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimitFilter.class);
    private static final byte[] BODY = "{\"success\":false,\"message\":\"Too many requests. Please slow down.\"}".getBytes(StandardCharsets.UTF_8);

    private final ReactiveStringRedisTemplate redis;
    private final boolean enabled;
    private final long maxRequestsPerSecond;

    public RedisRateLimitFilter(ReactiveStringRedisTemplate redis,
                                @Value("${gmart.rate-limit.enabled:${RATE_LIMIT_ENABLED:true}}") boolean enabled,
                                @Value("${gmart.rate-limit.rps:${RATE_LIMIT_RPS:60}}") long maxRequestsPerSecond) {
        this.redis = redis;
        this.enabled = enabled;
        this.maxRequestsPerSecond = Math.max(1L, maxRequestsPerSecond);
    }

    @Override
    public int getOrder() {
        return -50;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!enabled) return chain.filter(exchange);
        if (exchange.getRequest().getMethod() == HttpMethod.OPTIONS) return chain.filter(exchange);

        String path = exchange.getRequest().getPath().value();
        if (path.startsWith("/api/actuator")
                || path.startsWith("/actuator")
                || path.startsWith("/api/payments/razorpay/webhook")) {
            return chain.filter(exchange);
        }

        String ip = clientIp(exchange);
        long bucket = Instant.now().getEpochSecond();
        String key = "gmart:rl:" + ip + ":" + bucket;

        return redis.opsForValue().increment(key)
                .flatMap(count -> {
                    Mono<Boolean> ttl = (count != null && count == 1L)
                            ? redis.expire(key, Duration.ofSeconds(2))
                            : Mono.just(true);
                    return ttl.then(Mono.defer(() -> {
                        if (count != null && count > maxRequestsPerSecond) {
                            log.debug("Rate limit exceeded for IP {} ({} req/s)", ip, count);
                            exchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
                            exchange.getResponse().getHeaders().set(HttpHeaders.RETRY_AFTER, "1");
                            exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
                            return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(BODY)));
                        }
                        return chain.filter(exchange);
                    }));
                })
                .onErrorResume(err -> {
                    log.debug("Redis rate limiter skipped (fail-open): {}", err.getMessage());
                    return chain.filter(exchange);
                });
    }

    private static String clientIp(ServerWebExchange exchange) {
        String forwarded = exchange.getRequest().getHeaders().getFirst("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        var remote = exchange.getRequest().getRemoteAddress();
        return remote != null && remote.getAddress() != null ? remote.getAddress().getHostAddress() : "unknown";
    }
}
