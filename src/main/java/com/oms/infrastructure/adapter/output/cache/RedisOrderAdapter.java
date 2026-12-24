package com.oms.infrastructure.adapter.output.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.oms.application.port.output.OrderCachePort;
import com.oms.domain.model.Order;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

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
        } catch (RedisConnectionFailureException e) {
            log.warn("Redis is down. Skipping cache write for order {}: {}", order.getId(), e.getMessage());
        } catch (Exception e) {
            log.error("Unexpected error writing to Redis cache: {}", e.getMessage());
        }
    }

    @Override
    public Optional<Order> findById(UUID id) {
        String key = KEY_PREFIX + id;
        try {
            String cached = redisTemplate.opsForValue().get(key);
            log.debug("Cache {} for {}", cached == null ? "miss" : "hit", key);
            return cached == null ? Optional.empty() : Optional.of(objectMapper.readValue(cached, Order.class));
        } catch (RedisConnectionFailureException e) {
            log.warn("Redis is down. Falling back to DB for order {}: {}", id, e.getMessage());
            return Optional.empty();
        } catch (Exception e) {
            log.error("Unexpected error reading from Redis cache: {}", e.getMessage());
            return Optional.empty();
        }
    }
}
