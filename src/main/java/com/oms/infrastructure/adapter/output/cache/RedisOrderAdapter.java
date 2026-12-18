package com.oms.infrastructure.adapter.output.cache;

import com.oms.application.port.output.OrderCachePort;
import com.oms.domain.model.Order;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
@RequiredArgsConstructor
@Slf4j
public class RedisOrderAdapter implements OrderCachePort {

    private final RedisTemplate<String, Order> redisTemplate;
    
    private static final String KEY_PREFIX = "order:";
    private static final long TTL_HOURS = 24;

    @Override
    public void save(Order order) {
        try {
            String key = KEY_PREFIX + order.getId().toString();
            redisTemplate.opsForValue().set(key, order, TTL_HOURS, TimeUnit.HOURS);
            log.info("Cached Object into Redis successfully! - TTL: 24Hr - Key: {}", key);
        } catch (RedisConnectionFailureException e) {
            log.warn("Redis is down. Skipping cache write for order {}: {}", order.getId(), e.getMessage());
        } catch (Exception e) {
            log.error("Unexpected error writing to Redis cache: {}", e.getMessage());
        }
    }

    @Override
    public Optional<Order> findById(UUID id) {
        try {
            String key = KEY_PREFIX + id.toString();
            Order order = redisTemplate.opsForValue().get(key);
            
            if (order != null) log.debug("Cache hit for {}", key);
            else log.debug("Cache miss for {}", key);
            
            return Optional.ofNullable(order);
        } catch (RedisConnectionFailureException e) {
            log.warn("Redis is down. Falling back to DB for order {}: {}", id, e.getMessage());
            return Optional.empty();
        } catch (Exception e) {
            log.error("Unexpected error reading from Redis cache: {}", e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void evict(UUID id) {
        try {
            String key = KEY_PREFIX + id.toString();
            redisTemplate.delete(key);
            log.info("Evicted Cache Key due to State Mutation: {}", key);
        } catch (RedisConnectionFailureException e) {
            log.warn("Redis is down. Skipping cache eviction for order {}: {}", id, e.getMessage());
        } catch (Exception e) {
            log.error("Unexpected error evicting from Redis cache: {}", e.getMessage());
        }
    }

    @Override
    public boolean existsById(UUID id) {
        try {
            String key = KEY_PREFIX + id.toString();
            Boolean hasKey = redisTemplate.hasKey(key);
            return hasKey != null && hasKey;
        } catch (Exception e) {
            log.warn("Redis error on existsById check. Assuming false: {}", e.getMessage());
            return false;
        }
    }
}
