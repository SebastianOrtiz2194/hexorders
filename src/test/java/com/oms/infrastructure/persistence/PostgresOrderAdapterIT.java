package com.oms.infrastructure.persistence;

import com.oms.application.port.output.OrderCachePort;
import com.oms.application.port.output.OrderEventPublisherPort;
import com.oms.domain.exception.StaleOrderException;
import com.oms.domain.model.Order;
import com.oms.domain.model.OrderItem;
import com.oms.domain.model.OrderStatus;
import com.oms.infrastructure.adapter.output.persistence.PostgresOrderAdapter;
import com.oms.support.TestSwitches;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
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

@SpringBootTest
@Testcontainers
class PostgresOrderAdapterIT {

    @Container
    @SuppressWarnings("resource")
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("oms_db_test")
            .withUsername("test_user")
            .withPassword("test_password");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        TestSwitches.disableKafka(registry);
        TestSwitches.runOutboxRelayOnlyAtStartup(registry);
        registry.add("spring.jpa.properties.hibernate.generate_statistics", () -> "true");
    }

    @MockitoBean
    private OrderCachePort orderCachePort;

    @MockitoBean
    private OrderEventPublisherPort orderEventPublisherPort;

    @Autowired
    private PostgresOrderAdapter postgresOrderAdapter;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private Order buildSampleOrder() {
        OrderItem item = OrderItem.builder()
                .productId("PROD-001")
                .productName("Laptop Pro")
                .quantity(2)
                .unitPrice(new BigDecimal("1299.99"))
                .build();

        return Order.create("Jane Doe", List.of(item));
    }

    private Order buildSampleOrderCreatedAt(LocalDateTime createdAt) {
        return buildSampleOrder().toBuilder().createdAt(createdAt).build();
    }

    @Test
    @DisplayName("add() persists an Order and its items correctly in PostgreSQL")
    void add_shouldPersistOrderWithItems() {
        Order order = buildSampleOrder();

        Order saved = postgresOrderAdapter.add(order);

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
        Order saved = postgresOrderAdapter.add(buildSampleOrder());

        Optional<Order> found = postgresOrderAdapter.findById(saved.getId());

        assertThat(found).isPresent();
        assertThat(found.get().getId()).isEqualTo(saved.getId());
        assertThat(found.get().getCustomerName()).isEqualTo("Jane Doe");
    }

    @Test
    @DisplayName("findById() returns empty Optional when order does not exist")
    void findById_whenOrderNotExists_shouldReturnEmpty() {
        UUID nonExistentId = UUID.randomUUID();

        Optional<Order> result = postgresOrderAdapter.findById(nonExistentId);

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("findAll() returns all persisted orders paginated")
    void findAll_shouldReturnAllPersistedOrders() {
        postgresOrderAdapter.add(buildSampleOrder());
        postgresOrderAdapter.add(buildSampleOrder());

        var result = postgresOrderAdapter.findAll(0, 20);

        assertThat(result.content()).hasSizeGreaterThanOrEqualTo(2);
        assertThat(result.totalElements()).isGreaterThanOrEqualTo(2);
    }

    @Test
    @DisplayName("findByStatus() returns only orders in that status, newest first")
    void findByStatus_shouldReturnOnlyMatchingOrdersNewestFirst() {
        LocalDateTime now = LocalDateTime.now();
        Order pending = postgresOrderAdapter.add(buildSampleOrder());
        Order newerConfirmed = confirm(postgresOrderAdapter.add(buildSampleOrderCreatedAt(now)));
        Order olderConfirmed = confirm(postgresOrderAdapter.add(buildSampleOrderCreatedAt(now.minusMinutes(1))));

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
            postgresOrderAdapter.add(buildSampleOrder());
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
        Order order = postgresOrderAdapter.add(buildSampleOrder());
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
        Order saved = postgresOrderAdapter.add(buildSampleOrder());
        saved.updateStatus(OrderStatus.CONFIRMED);

        postgresOrderAdapter.updateStatus(saved);

        Order stored = postgresOrderAdapter.findById(saved.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(stored.getUpdatedAt()).isCloseTo(saved.getUpdatedAt(), within(1, ChronoUnit.MILLIS));
    }

    @Test
    @DisplayName("updateStatus() returns the new version, so the returned order can be updated again")
    void updateStatus_shouldReturnNewVersion() {
        Order order = postgresOrderAdapter.add(buildSampleOrder());

        order.updateStatus(OrderStatus.CONFIRMED);
        Order confirmed = postgresOrderAdapter.updateStatus(order);
        confirmed.updateStatus(OrderStatus.SHIPPED);
        Order shipped = postgresOrderAdapter.updateStatus(confirmed);

        assertThat(confirmed.getVersion()).isEqualTo(1);
        assertThat(shipped.getVersion()).isEqualTo(2);
        assertThat(postgresOrderAdapter.findById(order.getId()).orElseThrow().getVersion()).isEqualTo(2);
    }

    @Test
    @DisplayName("updateStatus() rejects an order that was updated after it was loaded")
    void updateStatus_whenOrderIsStale_shouldRejectAndKeepFirstUpdate() {
        UUID id = postgresOrderAdapter.add(buildSampleOrder()).getId();
        Order firstCopy = postgresOrderAdapter.findById(id).orElseThrow();
        Order staleCopy = postgresOrderAdapter.findById(id).orElseThrow();
        firstCopy.updateStatus(OrderStatus.CANCELLED);
        staleCopy.updateStatus(OrderStatus.CONFIRMED);

        postgresOrderAdapter.updateStatus(firstCopy);

        assertThatThrownBy(() -> postgresOrderAdapter.updateStatus(staleCopy))
                .isInstanceOf(StaleOrderException.class);

        Order stored = postgresOrderAdapter.findById(id).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(stored.getItems()).hasSize(1);
    }

    @Test
    @DisplayName("updateStatus() lets exactly one of two simultaneous updates through")
    void updateStatus_whenTwoUpdatesRunAtTheSameTime_shouldAcceptOnlyOne() throws Exception {
        UUID id = postgresOrderAdapter.add(buildSampleOrder()).getId();
        CyclicBarrier bothLoaded = new CyclicBarrier(2);

        Future<OrderStatus> confirm;
        Future<OrderStatus> cancel;
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            confirm = executor.submit(updateAfterBarrier(id, OrderStatus.CONFIRMED, bothLoaded));
            cancel = executor.submit(updateAfterBarrier(id, OrderStatus.CANCELLED, bothLoaded));
        }

        List<Future<OrderStatus>> updates = List.of(confirm, cancel);
        List<Future<OrderStatus>> won = updates.stream()
                .filter(update -> update.state() == Future.State.SUCCESS).toList();
        List<Future<OrderStatus>> lost = updates.stream()
                .filter(update -> update.state() == Future.State.FAILED).toList();
        assertThat(won).hasSize(1);
        assertThat(lost).hasSize(1);
        assertThat(lost.get(0).exceptionNow()).isInstanceOf(StaleOrderException.class);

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
