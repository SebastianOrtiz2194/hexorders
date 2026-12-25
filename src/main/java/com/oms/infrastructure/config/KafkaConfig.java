package com.oms.infrastructure.config;

import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.Serializer;
import org.springframework.boot.kafka.autoconfigure.DefaultKafkaProducerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.util.backoff.FixedBackOff;

import java.util.LinkedHashMap;
import java.util.Map;

@Configuration
@Slf4j
public class KafkaConfig {

    public static final String ORDER_EVENTS_TOPIC = "order-events";

    public static final String ORDER_EVENTS_DLT = "order-events.DLT";

    private static final long MAX_RETRY_ATTEMPTS = 3;

    private static final long RETRY_INTERVAL_MS = 1_000L;

    private static final int KAFKA_CHOOSES_PARTITION = -1;

    @Bean
    public NewTopic orderEventsTopic() {
        return TopicBuilder.name(ORDER_EVENTS_TOPIC)
                .partitions(3)
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic orderEventsDltTopic() {
        return TopicBuilder.name(ORDER_EVENTS_DLT)
                .partitions(1)
                .replicas(1)
                .build();
    }

    /**
     * Sends an unreadable message to the DLT with its original bytes. The JSON serializer
     * would turn them into a Base64 string.
     */
    @Bean
    public DefaultKafkaProducerFactoryCustomizer rawBytesProducerCustomizer() {
        return KafkaConfig::sendBytesUnchanged;
    }

    private static <K, V> void sendBytesUnchanged(DefaultKafkaProducerFactory<K, V> producerFactory) {
        Map<Class<?>, Serializer<?>> serializers = new LinkedHashMap<>();
        serializers.put(byte[].class, new ByteArraySerializer());
        serializers.put(Object.class, new JacksonJsonSerializer<>());
        @SuppressWarnings("unchecked")
        Serializer<V> byType = (Serializer<V>) (Serializer<?>) new DelegatingByTypeSerializer(serializers, true);
        producerFactory.setValueSerializer(byType);
    }

    @Bean
    public DeadLetterPublishingRecoverer deadLetterPublishingRecoverer(
            KafkaOperations<Object, Object> kafkaOperations) {

        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaOperations,
                (ConsumerRecord<?, ?> record, Exception ex) -> new org.apache.kafka.common.TopicPartition(
                        ORDER_EVENTS_DLT, KAFKA_CHOOSES_PARTITION
                ));

        log.info("DeadLetterPublishingRecoverer configured — failed messages route to [{}]", ORDER_EVENTS_DLT);
        return recoverer;
    }

    @Bean
    public CommonErrorHandler kafkaErrorHandler(DeadLetterPublishingRecoverer recoverer) {
        FixedBackOff backOff = new FixedBackOff(RETRY_INTERVAL_MS, MAX_RETRY_ATTEMPTS);

        DefaultErrorHandler errorHandler = new DefaultErrorHandler(recoverer, backOff);

        errorHandler.setRetryListeners((record, ex, deliveryAttempt) ->
                log.warn("|| KAFKA RETRY || Attempt {}/{} for topic [{}], partition [{}], offset [{}]. Error: {}",
                        deliveryAttempt, MAX_RETRY_ATTEMPTS,
                        record.topic(), record.partition(), record.offset(),
                        ex.getMessage())
        );

        log.info("DefaultErrorHandler configured — maxRetries={}, intervalMs={}, DLT=[{}]",
                MAX_RETRY_ATTEMPTS, RETRY_INTERVAL_MS, ORDER_EVENTS_DLT);

        return errorHandler;
    }
}
