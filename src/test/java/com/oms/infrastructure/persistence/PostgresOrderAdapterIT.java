package com.oms.infrastructure.persistence;

import com.oms.application.port.output.OrderCachePort;
import com.oms.application.port.output.OrderEventPublisherPort;
import com.oms.domain.model.Order;
import com.oms.domain.model.OrderItem;
import com.oms.domain.model.OrderStatus;
import com.oms.infrastructure.adapter.output.persistence.PostgresOrderAdapter;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * Integration Test — Persistence Layer.
 *
 * <p>Utilizes Testcontainers to spin up a live PostgreSQL instance in Docker. 
 * Redis and Kafka are mocked via {@code @MockBean} to isolate persistence-specific validation.</p>
 *
 * <p>{@code @SpringBootTest} initializes the full application context, ensuring 
 * that database migrations (Flyway) are correctly applied to the container 
 * before test execution.</p>
 */
@SpringBootTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class PostgresOrderAdapterIT {

    /**
     * Shared static container instance to optimize execution time across multiple test methods.
     */
    @Container
    @SuppressWarnings("resource")
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("oms_db_test")
            .withUsername("test_user")
            .withPassword("test_password");

    /**
     * Dynamically maps container connection properties into the Spring Environment.
     */
    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        // No Kafka runs here. Without this, the context waits for it at the start and at the end.
        registry.add("spring.kafka.listener.auto-startup", () -> "false");
        registry.add("spring.kafka.admin.auto-create", () -> "false");
        // The relay runs once and not again, so it does not wait for the stopped database at the end.
        registry.add("oms.outbox.poll-interval-ms", () -> "3600000");
        registry.add("spring.jpa.properties.hibernate.generate_statistics", () -> "true");
    }

    /** Mocks the Redis cache adapter to simulate cache misses. */
    @MockBean
    private OrderCachePort orderCachePort;

    /** Mocks the Kafka publisher to prevent connection overhead during persistence tests. */
    @MockBean
    private OrderEventPublisherPort orderEventPublisherPort;

    @Autowired
    private PostgresOrderAdapter postgresOrderAdapter;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    // ─── Factory Methods ────────────────────────────────────────────────────────

    /**
     * Generates a sample domain Order, leveraging the actual aggregate root factory method.
     */
    private Order buildSampleOrder() {
        OrderItem item = OrderItem.builder()
                .productId("PROD-001")
                .productName("Laptop Pro")
                .quantity(2)
                .unitPrice(new BigDecimal("1299.99"))
                .build();

        return Order.create("Jane Doe", List.of(item));
    }

    // ─── Tests ──────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("save() persists an Order and its items correctly in PostgreSQL")
    void save_shouldPersistOrderWithItems() {
        // Given
        Order order = buildSampleOrder();

        // When
        Order saved = postgresOrderAdapter.save(order);

        // Then
        assertThat(saved).isNotNull();
        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getCustomerName()).isEqualTo("Jane Doe");
        assertThat(saved.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(saved.getTotalAmount()).isEqualByComparingTo(new BigDecimal("2599.98"));
        assertThat(saved.getItems()).hasSize(1);
        assertThat(saved.getItems().get(0).getProductId()).isEqualTo("PROD-001");
        assertThat(saved.getVersion()).isZero();
    }

    @Test
    @DisplayName("findById() returns the order when it exists in the database")
    void findById_whenOrderExists_shouldReturnOrder() {
        // Given
        Order saved = postgresOrderAdapter.save(buildSampleOrder());

        // When
        Optional<Order> found = postgresOrderAdapter.findById(saved.getId());

        // Then
        assertThat(found).isPresent();
        assertThat(found.get().getId()).isEqualTo(saved.getId());
        assertThat(found.get().getCustomerName()).isEqualTo("Jane Doe");
    }

    @Test
    @DisplayName("findById() returns empty Optional when order does not exist")
    void findById_whenOrderNotExists_shouldReturnEmpty() {
        // Given
        UUID nonExistentId = UUID.randomUUID();

        // When
        Optional<Order> result = postgresOrderAdapter.findById(nonExistentId);

        // Then
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("findAll() returns all persisted orders paginated")
    void findAll_shouldReturnAllPersistedOrders() {
        // Given
        postgresOrderAdapter.save(buildSampleOrder());
        postgresOrderAdapter.save(buildSampleOrder());

        // When
        var result = postgresOrderAdapter.findAll(0, 20);

        // Then
        assertThat(result.content()).hasSizeGreaterThanOrEqualTo(2);
        assertThat(result.totalElements()).isGreaterThanOrEqualTo(2);
    }

    @Test
    @DisplayName("findByStatus() returns only orders in that status, newest first")
    void findByStatus_shouldReturnOnlyMatchingOrdersNewestFirst() throws Exception {
        Order pending = postgresOrderAdapter.save(buildSampleOrder());
        Order olderConfirmed = confirm(postgresOrderAdapter.save(buildSampleOrder()));
        Thread.sleep(10);
        Order newerConfirmed = confirm(postgresOrderAdapter.save(buildSampleOrder()));

        var result = postgresOrderAdapter.findByStatus(0, 100, OrderStatus.CONFIRMED);

        assertThat(result.content()).extracting(Order::getStatus).containsOnly(OrderStatus.CONFIRMED);
        assertThat(result.content()).extracting(Order::getId)
                .doesNotContain(pending.getId())
                .containsSubsequence(newerConfirmed.getId(), olderConfirmed.getId());
    }

    private Order confirm(Order order) {
        order.updateStatus(OrderStatus.CONFIRMED);
        return postgresOrderAdapter.updateStatus(order);
    }

    @Test
    @DisplayName("findAll() loads the items of the whole page with one query")
    void findAll_shouldNotQueryTheItemsOfEachOrder() {
        for (int i = 0; i < 20; i++) {
            postgresOrderAdapter.save(buildSampleOrder());
        }
        Statistics statistics = freshStatistics();

        var result = postgresOrderAdapter.findAll(0, 20);

        assertThat(result.content()).hasSize(20).allSatisfy(order -> assertThat(order.getItems()).hasSize(1));
        assertThat(statistics.getPrepareStatementCount())
                .as("orders, total count and items").isLessThanOrEqualTo(3);
    }

    @Test
    @DisplayName("updateStatus() changes the order with one statement and leaves its items alone")
    void updateStatus_shouldNotTouchTheItems() {
        Order order = postgresOrderAdapter.save(buildSampleOrder());
        order.updateStatus(OrderStatus.CONFIRMED);
        Statistics statistics = freshStatistics();

        postgresOrderAdapter.updateStatus(order);

        assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
        assertThat(postgresOrderAdapter.findById(order.getId()).orElseThrow().getItems()).hasSize(1);
    }

    private Statistics freshStatistics() {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        return statistics;
    }

    @Test
    @DisplayName("updateStatus() stores the new status and when it changed")
    void updateStatus_shouldStoreTheNewStatus() {
        // Given
        Order saved = postgresOrderAdapter.save(buildSampleOrder());
        saved.updateStatus(OrderStatus.CONFIRMED);

        // When
        postgresOrderAdapter.updateStatus(saved);

        // Then
        Order stored = postgresOrderAdapter.findById(saved.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(stored.getUpdatedAt()).isCloseTo(saved.getUpdatedAt(), within(1, ChronoUnit.MILLIS));
    }

    @Test
    @DisplayName("updateStatus() returns the new version, so the returned order can be updated again")
    void updateStatus_shouldReturnNewVersion() {
        // Given
        Order order = postgresOrderAdapter.save(buildSampleOrder());

        // When
        order.updateStatus(OrderStatus.CONFIRMED);
        Order confirmed = postgresOrderAdapter.updateStatus(order);
        confirmed.updateStatus(OrderStatus.SHIPPED);
        Order shipped = postgresOrderAdapter.updateStatus(confirmed);

        // Then
        assertThat(confirmed.getVersion()).isEqualTo(1);
        assertThat(shipped.getVersion()).isEqualTo(2);
        assertThat(postgresOrderAdapter.findById(order.getId()).orElseThrow().getVersion()).isEqualTo(2);
    }

    @Test
    @DisplayName("updateStatus() rejects an order that was updated after it was loaded")
    void updateStatus_whenOrderIsStale_shouldRejectAndKeepFirstUpdate() {
        // Given: two copies of the same order, loaded before either one is saved
        UUID id = postgresOrderAdapter.save(buildSampleOrder()).getId();
        Order firstCopy = postgresOrderAdapter.findById(id).orElseThrow();
        Order staleCopy = postgresOrderAdapter.findById(id).orElseThrow();
        firstCopy.updateStatus(OrderStatus.CANCELLED);
        staleCopy.updateStatus(OrderStatus.CONFIRMED);

        // When
        postgresOrderAdapter.updateStatus(firstCopy);

        // Then: the second update is rejected instead of bringing a cancelled order back
        assertThatThrownBy(() -> postgresOrderAdapter.updateStatus(staleCopy))
                .isInstanceOf(OptimisticLockingFailureException.class);

        Order stored = postgresOrderAdapter.findById(id).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(stored.getItems()).hasSize(1);
    }

    @Test
    @DisplayName("updateStatus() lets exactly one of two simultaneous updates through")
    void updateStatus_whenTwoUpdatesRunAtTheSameTime_shouldAcceptOnlyOne() throws Exception {
        // Given: both threads hold a loaded copy before either one writes
        UUID id = postgresOrderAdapter.save(buildSampleOrder()).getId();
        CyclicBarrier bothLoaded = new CyclicBarrier(2);

        // When
        Future<OrderStatus> confirm;
        Future<OrderStatus> cancel;
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            confirm = executor.submit(updateAfterBarrier(id, OrderStatus.CONFIRMED, bothLoaded));
            cancel = executor.submit(updateAfterBarrier(id, OrderStatus.CANCELLED, bothLoaded));
        }

        // Then: one update won, the other reports the conflict, and the stored order is the winner's
        List<Future<OrderStatus>> updates = List.of(confirm, cancel);
        List<Future<OrderStatus>> won = updates.stream()
                .filter(update -> update.state() == Future.State.SUCCESS).toList();
        List<Future<OrderStatus>> lost = updates.stream()
                .filter(update -> update.state() == Future.State.FAILED).toList();
        assertThat(won).hasSize(1);
        assertThat(lost).hasSize(1);
        assertThat(lost.get(0).exceptionNow()).isInstanceOf(OptimisticLockingFailureException.class);

        Order stored = postgresOrderAdapter.findById(id).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(won.get(0).resultNow());
        assertThat(stored.getItems()).hasSize(1);
    }

    private Callable<OrderStatus> updateAfterBarrier(UUID id, OrderStatus newStatus, CyclicBarrier barrier) {
        return () -> {
            Order order = postgresOrderAdapter.findById(id).orElseThrow();
            order.updateStatus(newStatus);
            barrier.await(10, TimeUnit.SECONDS);
            return postgresOrderAdapter.updateStatus(order).getStatus();
        };
    }
}
