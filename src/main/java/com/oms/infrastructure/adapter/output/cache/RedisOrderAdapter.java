package com.oms.infrastructure.adapter.output.cache;

import com.oms.application.port.output.OrderCachePort;
import com.oms.domain.model.Order;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
@Slf4j
public class RedisOrderAdapter implements OrderCachePort {

    private static final String KEY_PREFIX = "order:";
    private static final Duration TIME_TO_LIVE = Duration.ofHours(24);

    // Redis runs a script as one step, so nothing can change the entry between the check and the write.
    private static final RedisScript<Boolean> SAVE_UNLESS_OLDER = RedisScript.of("""
            local cached = redis.call('GET', KEYS[1])
            if cached then
                local cachedVersion = cjson.decode(cached).version
                if type(cachedVersion) == 'number' and cachedVersion > tonumber(ARGV[2]) then
                    return 0
                end
            end
            redis.call('SET', KEYS[1], ARGV[1], 'EX', ARGV[3])
            return 1
            """, Boolean.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;

    @Override
    public void save(Order order) {
        String key = KEY_PREFIX + order.getId();
        long version = order.getVersion() == null ? 0 : order.getVersion();
        try {
            Boolean saved = redisTemplate.execute(SAVE_UNLESS_OLDER, List.of(key),
                    objectMapper.writeValueAsString(order),
                    Long.toString(version),
                    Long.toString(TIME_TO_LIVE.toSeconds()));
            log.debug("{} version {}: {}", key, version,
                    Boolean.TRUE.equals(saved) ? "cached" : "not cached, a newer version is there");
        } catch (DataAccessException e) {
            log.warn("Redis is not available. Skipping the cache write of order {}: {}",
                    order.getId(), NestedExceptionUtils.getMostSpecificCause(e).getMessage());
        } catch (Exception e) {
            log.error("Unexpected error writing to Redis cache: {}", e.getMessage());
        }
    }

    @Override
    public Optional<Order> findById(UUID id) {
        String key = KEY_PREFIX + id;
        try {
            String cached = redisTemplate.opsForValue().get(key);
            if (cached == null) {
                countRead("miss");
                return Optional.empty();
            }
            Order order = objectMapper.readValue(cached, Order.class);
            countRead("hit");
            return Optional.of(order);
        } catch (DataAccessException e) {
            log.warn("Redis is not available. Reading order {} from the database: {}",
                    id, NestedExceptionUtils.getMostSpecificCause(e).getMessage());
            countRead("error");
            return Optional.empty();
        } catch (Exception e) {
            log.error("Unexpected error reading from Redis cache: {}", e.getMessage());
            countRead("error");
            return Optional.empty();
        }
    }

    private void countRead(String result) {
        meterRegistry.counter("orders.cache.reads", "result", result).increment();
    }
}
