package com.oms.infrastructure.rest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.oms.application.port.output.OrderCachePort;
import com.oms.application.port.output.OrderEventPublisherPort;
import com.oms.infrastructure.adapter.input.rest.OrderDTOs;
import com.oms.infrastructure.adapter.output.persistence.PostgresOrderAdapter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integration Test — REST Layer (End-to-End API).
 *
 * <p>Validates the full application lifecycle from HTTP requests through to the relational database. 
 * Testcontainers manages a dedicated PostgreSQL instance. Redis and Kafka are isolated via {@code @MockBean} 
 * to maintain focus on the REST-to-Domain-to-PostgreSQL flow.</p>
 *
 * <p>{@code @AutoConfigureMockMvc} provides a mock HTTP client that simulates requests without 
 * binding to a real network port.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@WithMockUser(username = "admin", roles = {"ADMIN"})
class OrderControllerIT {

    @Container
    @SuppressWarnings("resource")
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("oms_db_it")
            .withUsername("it_user")
            .withPassword("it_password");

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
    }

    /** Mocked cache port to simulate cache misses during retrieval. */
    @MockBean
    private OrderCachePort orderCachePort;

    /** Mocked so that no event waits for a Kafka that these tests do not start. */
    @MockBean
    private OrderEventPublisherPort orderEventPublisherPort;

    /** Real adapter, spied so a test can run code between the read and the write of an update. */
    @SpyBean
    private PostgresOrderAdapter postgresOrderAdapter;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private static final String BASE_URL = "/api/v1/orders";

    /** ISO-8601 local date-time, always with milliseconds: {@code 2026-04-10T11:48:26.261}. */
    private static final String ISO_DATE_TIME_MILLIS = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}";

    // ─── Factory Helpers ─────────────────────────────────────────────────────────

    private OrderDTOs.CreateOrderRequest buildValidCreateRequest() {
        OrderDTOs.OrderItemRequest item = new OrderDTOs.OrderItemRequest(
                "PROD-TEST-001",
                "Mechanical Keyboard",
                1,
                new BigDecimal("199.99")
        );
        return new OrderDTOs.CreateOrderRequest("John Smith", List.of(item));
    }

    // ─── POST /api/v1/orders ─────────────────────────────────────────────────────

    @Test
    @DisplayName("POST /orders - 201 Created with valid payload")
    void createOrder_withValidPayload_returns201() throws Exception {
        String requestJson = objectMapper.writeValueAsString(buildValidCreateRequest());

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.customerName").value("John Smith"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalAmount").value(199.99))
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.items[0].productId").value("PROD-TEST-001"))
                .andExpect(jsonPath("$.createdAt").value(matchesPattern(ISO_DATE_TIME_MILLIS)))
                .andExpect(jsonPath("$.updatedAt").value(matchesPattern(ISO_DATE_TIME_MILLIS)));
    }

    @Test
    @DisplayName("POST /orders - 400 Bad Request when customerName is blank")
    void createOrder_withBlankCustomerName_returns400() throws Exception {
        OrderDTOs.OrderItemRequest item = new OrderDTOs.OrderItemRequest(
                "PROD-001", "Keyboard", 1, new BigDecimal("99.00"));
        OrderDTOs.CreateOrderRequest badRequest = new OrderDTOs.CreateOrderRequest("", List.of(item));

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(badRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").isNotEmpty());
    }

    @Test
    @DisplayName("POST /orders - 400 Bad Request when items list is empty")
    void createOrder_withEmptyItems_returns400() throws Exception {
        OrderDTOs.CreateOrderRequest badRequest = new OrderDTOs.CreateOrderRequest("John", List.of());

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(badRequest)))
                .andExpect(status().isBadRequest());
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("unacceptableOrders")
    @DisplayName("POST /orders - 400 Bad Request, with the reason, for values that cannot be stored")
    void createOrder_withUnacceptableValues_returns400(String field, String message, String requestJson) throws Exception {
        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value(field))
                .andExpect(jsonPath("$.errors[0].message").value(message));
    }

    private static Stream<Arguments> unacceptableOrders() {
        String item = """
                {"productId": "P-1", "productName": "Keyboard", "quantity": 1, "unitPrice": 10}""";
        return Stream.of(
                arguments("items[0]", "Item cannot be null", order("Ada", "null")),
                arguments("customerName", "Customer name cannot exceed 255 characters", order("a".repeat(256), item)),
                arguments("items[0].productName", "Product name cannot be blank",
                        order("Ada", item.replace("Keyboard", " "))),
                arguments("items[0].productId", "Product ID cannot exceed 255 characters",
                        order("Ada", item.replace("P-1", "p".repeat(256)))),
                arguments("items[0].quantity", "Quantity cannot exceed 1000000",
                        order("Ada", item.replace("1,", "1000001,"))),
                arguments("items[0].unitPrice", "Unit price can have up to 8 digits and 2 decimals",
                        order("Ada", item.replace("10}", "1e18}"))),
                arguments("items[0].unitPrice", "Unit price can have up to 8 digits and 2 decimals",
                        order("Ada", item.replace("10}", "0.335}"))),
                arguments("items", "The order cannot have more than 100 items",
                        order("Ada", String.join(",", Collections.nCopies(101, item)))));
    }

    @Test
    @DisplayName("POST /orders - 400 Bad Request for a field that does not exist")
    void createOrder_withUnknownField_returns400() throws Exception {
        String item = """
                {"productId": "P-1", "productName": "Keyboard", "quantity": 1, "unitPrice": 10, "discount": 5}""";

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(order("Ada", item)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(
                        "The request body is not valid JSON or does not match the expected fields"));
    }

    private static String order(String customerName, String items) {
        return "{\"customerName\": \"" + customerName + "\", \"items\": [" + items + "]}";
    }

    @Test
    @DisplayName("POST /orders - accepts the largest order that the limits allow")
    void createOrder_atEveryLimit_returns201() throws Exception {
        String item = """
                {"productId": "%s", "productName": "%s", "quantity": 1000000, "unitPrice": 99999999.99}"""
                .formatted("p".repeat(255), "n".repeat(255));

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(order("a".repeat(255), String.join(",", Collections.nCopies(100, item)))))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("POST /orders - saves nothing when the event cannot be stored")
    void createOrder_whenEventCannotBeStored_savesNothing() throws Exception {
        long ordersBefore = postgresOrderAdapter.findAll(0, 1).totalElements();
        doThrow(new IllegalStateException("outbox unavailable")).when(orderEventPublisherPort).publish(any());

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildValidCreateRequest())))
                .andExpect(status().isInternalServerError());

        assertThat(postgresOrderAdapter.findAll(0, 1).totalElements()).isEqualTo(ordersBefore);
    }

    // ─── GET /api/v1/orders/{id} ─────────────────────────────────────────────────

    @Test
    @DisplayName("GET /orders/{id} - 200 OK returns existing order")
    void getOrderById_whenOrderExists_returns200() throws Exception {
        // Given: Create an initial order to populate the database.
        String createJson = objectMapper.writeValueAsString(buildValidCreateRequest());
        MvcResult createResult = mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson))
                .andExpect(status().isCreated())
                .andReturn();

        String responseBody = createResult.getResponse().getContentAsString();
        OrderDTOs.OrderResponse created = objectMapper.readValue(responseBody, OrderDTOs.OrderResponse.class);

        // When / Then: Verify retrieval by ID.
        mockMvc.perform(get(BASE_URL + "/" + created.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(created.id()))
                .andExpect(jsonPath("$.customerName").value("John Smith"))
                .andExpect(jsonPath("$.createdAt").value(matchesPattern(ISO_DATE_TIME_MILLIS)))
                .andExpect(jsonPath("$.updatedAt").value(matchesPattern(ISO_DATE_TIME_MILLIS)));
    }

    @Test
    @DisplayName("GET /orders/{id} - 404 Not Found when order does not exist")
    void getOrderById_whenNotFound_returns404() throws Exception {
        mockMvc.perform(get(BASE_URL + "/00000000-0000-0000-0000-000000000000"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    // ─── GET /api/v1/orders ───────────────────────────────────────────────────────

    @Test
    @DisplayName("GET /orders - 200 OK returns paginated list of orders")
    void getAllOrders_returns200WithList() throws Exception {
        // Given: Seed the database with a test order.
        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildValidCreateRequest())))
                .andExpect(status().isCreated());

        // When / Then: Verify paginated retrieval.
        mockMvc.perform(get(BASE_URL).param("page", "0").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.totalElements").isNumber())
                .andExpect(jsonPath("$.totalPages").isNumber())
                .andExpect(jsonPath("$.currentPage").isNumber());
    }

    @Test
    @DisplayName("GET /orders - 400 Bad Request when size is below 1")
    void getAllOrders_withZeroSize_returns400() throws Exception {
        mockMvc.perform(get(BASE_URL).param("page", "0").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").isNotEmpty());
    }

    @Test
    @DisplayName("GET /orders - 400 Bad Request when size exceeds 100")
    void getAllOrders_withSizeAbove100_returns400() throws Exception {
        mockMvc.perform(get(BASE_URL).param("page", "0").param("size", "101"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /orders - 400 Bad Request when page is negative")
    void getAllOrders_withNegativePage_returns400() throws Exception {
        mockMvc.perform(get(BASE_URL).param("page", "-1").param("size", "20"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /orders - results are sorted by createdAt descending")
    void getAllOrders_returnsNewestFirst() throws Exception {
        // Given: Two orders created in sequence (the second one is newer).
        String firstJson = objectMapper.writeValueAsString(buildValidCreateRequest());
        MvcResult firstCreate = mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(firstJson))
                .andExpect(status().isCreated())
                .andReturn();
        OrderDTOs.OrderResponse first = objectMapper.readValue(
                firstCreate.getResponse().getContentAsString(), OrderDTOs.OrderResponse.class);

        // Small pause guarantees a strictly newer timestamp for the second order.
        Thread.sleep(10);

        String secondJson = objectMapper.writeValueAsString(buildValidCreateRequest());
        MvcResult secondCreate = mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(secondJson))
                .andExpect(status().isCreated())
                .andReturn();
        OrderDTOs.OrderResponse second = objectMapper.readValue(
                secondCreate.getResponse().getContentAsString(), OrderDTOs.OrderResponse.class);

        // When / Then: The two newest orders appear first, newest at the top.
        mockMvc.perform(get(BASE_URL).param("page", "0").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(second.id()))
                .andExpect(jsonPath("$.content[1].id").value(first.id()));
    }

    @Test
    @DisplayName("GET /orders?status - 200 OK returns only orders in that status")
    void getAllOrders_withStatus_returnsOnlyMatchingOrders() throws Exception {
        OrderDTOs.OrderResponse pending = createOrder();
        OrderDTOs.OrderResponse confirmed = createOrder();
        mockMvc.perform(patch(BASE_URL + "/" + confirmed.id() + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new OrderDTOs.UpdateStatusRequest("CONFIRMED"))))
                .andExpect(status().isOk());

        mockMvc.perform(get(BASE_URL).param("status", "confirmed").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].status", everyItem(equalTo("CONFIRMED"))))
                .andExpect(jsonPath("$.content[*].id", hasItem(confirmed.id())))
                .andExpect(jsonPath("$.content[*].id", not(hasItem(pending.id()))));
    }

    @Test
    @DisplayName("GET /orders?status - 400 Bad Request for an unknown status")
    void getAllOrders_withUnknownStatus_returns400() throws Exception {
        mockMvc.perform(get(BASE_URL).param("status", "bogus"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Invalid status value: bogus"));
    }

    private OrderDTOs.OrderResponse createOrder() throws Exception {
        MvcResult result = mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildValidCreateRequest())))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), OrderDTOs.OrderResponse.class);
    }

    // ─── PATCH /api/v1/orders/{id}/status ────────────────────────────────────────

    @Test
    @DisplayName("PATCH /orders/{id}/status - 200 OK updates order status")
    void updateStatus_withValidTransition_returns200() throws Exception {
        // Given: Seed the database with a test order.
        String createJson = objectMapper.writeValueAsString(buildValidCreateRequest());
        MvcResult createResult = mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson))
                .andReturn();

        OrderDTOs.OrderResponse created = objectMapper.readValue(
                createResult.getResponse().getContentAsString(), OrderDTOs.OrderResponse.class);

        OrderDTOs.UpdateStatusRequest updateRequest = new OrderDTOs.UpdateStatusRequest("CONFIRMED");

        // When / Then: Verify status update.
        mockMvc.perform(patch(BASE_URL + "/" + created.id() + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    @DisplayName("PATCH /orders/{id}/status - 200 OK for a lowercase status under a Turkish default locale")
    void updateStatus_withLowercaseStatusUnderTurkishLocale_returns200() throws Exception {
        // Given: Seed the database with a test order.
        MvcResult createResult = mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildValidCreateRequest())))
                .andReturn();
        OrderDTOs.OrderResponse created = objectMapper.readValue(
                createResult.getResponse().getContentAsString(), OrderDTOs.OrderResponse.class);

        OrderDTOs.UpdateStatusRequest updateRequest = new OrderDTOs.UpdateStatusRequest("confirmed");

        // When / Then: In tr-TR, a locale-sensitive toUpperCase() turns "i" into a dotted "İ",
        // which no enum constant matches. Parsing must not depend on the JVM default locale.
        Locale originalLocale = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        try {
            mockMvc.perform(patch(BASE_URL + "/" + created.id() + "/status")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(updateRequest)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CONFIRMED"));
        } finally {
            Locale.setDefault(originalLocale);
        }
    }

    @Test
    @DisplayName("PATCH /orders/{id}/status - 404 Not Found for non-existent order")
    void updateStatus_whenOrderNotFound_returns404() throws Exception {
        OrderDTOs.UpdateStatusRequest updateRequest = new OrderDTOs.UpdateStatusRequest("CONFIRMED");

        mockMvc.perform(patch(BASE_URL + "/00000000-0000-0000-0000-000000000000/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("PATCH /orders/{id}/status - 400 Bad Request for invalid status value")
    void updateStatus_withInvalidStatus_returns400() throws Exception {
        // Given: Seed the database.
        MvcResult createResult = mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildValidCreateRequest())))
                .andReturn();
        OrderDTOs.OrderResponse created = objectMapper.readValue(
                createResult.getResponse().getContentAsString(), OrderDTOs.OrderResponse.class);

        OrderDTOs.UpdateStatusRequest badRequest = new OrderDTOs.UpdateStatusRequest("INVALID_STATUS");

        // When / Then: Verify that invalid enum values trigger a 400 Bad Request.
        mockMvc.perform(patch(BASE_URL + "/" + created.id() + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(badRequest)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("PATCH /orders/{id}/status - 409 Conflict when another request updates the order first")
    void updateStatus_whenOrderChangesDuringUpdate_returns409() throws Exception {
        // Given: Seed the database with a test order.
        MvcResult createResult = mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildValidCreateRequest())))
                .andReturn();
        OrderDTOs.OrderResponse created = objectMapper.readValue(
                createResult.getResponse().getContentAsString(), OrderDTOs.OrderResponse.class);
        String statusUrl = BASE_URL + "/" + created.id() + "/status";

        // And: Right after the first request reads the order, a second request cancels it. It runs on its
        // own thread because both would share one Hibernate session (open-in-view) on the same thread.
        doAnswer(invocation -> {
            Object loaded = invocation.callRealMethod();
            FutureTask<Integer> cancel = new FutureTask<>(() -> mockMvc.perform(patch(statusUrl)
                            .with(user("admin").roles("ADMIN"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new OrderDTOs.UpdateStatusRequest("CANCELLED"))))
                    .andReturn().getResponse().getStatus());
            new Thread(cancel).start();
            assertThat(cancel.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            return loaded;
        }).doCallRealMethod().when(postgresOrderAdapter).findById(UUID.fromString(created.id()));

        // When / Then: The first request is told about the conflict, without Hibernate details.
        mockMvc.perform(patch(statusUrl)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new OrderDTOs.UpdateStatusRequest("CONFIRMED"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value(
                        "The order was changed by another request. Fetch it again and retry."));

        // And: The update that finished first is the one stored.
        mockMvc.perform(get(BASE_URL + "/" + created.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    // ─── Requests that no endpoint accepts ───────────────────────────────────────

    @Test
    @DisplayName("an unknown address, method or content type answers 404, 405 or 415")
    void unsupportedRequests_areNotServerErrors() throws Exception {
        mockMvc.perform(get("/api/v1/nope")).andExpect(status().isNotFound());
        mockMvc.perform(delete(BASE_URL)).andExpect(status().isMethodNotAllowed());
        mockMvc.perform(post(BASE_URL).contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType());
    }

    // ─── SECURITY VERIFICATION ───────────────────────────────────────────────────

    @Test
    @WithAnonymousUser
    @DisplayName("ANY /orders - 401 Unauthorized when no user is provided")
    void anyEndpoint_withoutAuthentication_returns401() throws Exception {
        mockMvc.perform(get(BASE_URL))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post(BASE_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithAnonymousUser
    @DisplayName("Swagger - 200 OK without authentication")
    void swaggerEndpoints_withoutAuthentication_arePublic() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk());
        
        mockMvc.perform(get("/swagger-ui.html"))
                .andExpect(status().isFound()); // Expect redirect to swagger-ui/index.html
    }

    @Test
    @WithAnonymousUser
    @DisplayName("OpenAPI - order timestamps are documented as local date-times")
    void openApi_documentsOrderTimestampsAsLocalDateTimes() throws Exception {
        // "date-time" would promise a UTC offset (RFC 3339), and the API does not send one.
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.schemas.OrderResponse.properties.createdAt.type").value("string"))
                .andExpect(jsonPath("$.components.schemas.OrderResponse.properties.createdAt.format").value("date-time-local"))
                .andExpect(jsonPath("$.components.schemas.OrderResponse.properties.updatedAt.type").value("string"))
                .andExpect(jsonPath("$.components.schemas.OrderResponse.properties.updatedAt.format").value("date-time-local"));
    }
}
