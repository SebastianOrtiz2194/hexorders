package com.oms.infrastructure.adapter.input.rest;

import com.oms.domain.exception.InvalidOrderException;
import com.oms.domain.exception.OrderNotFoundException;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.constraints.Max;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GlobalExceptionHandlerTest {

    private static final String DATABASE_URL = "jdbc:postgresql://10.0.0.5/oms_db";

    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new FailingController())
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    @Test
    @DisplayName("an order that does not exist answers 404 with its message")
    void orderNotFound() throws Exception {
        expectProblem(get("/not-found"), 404, "Not Found", "Order with ID abc not found.");
    }

    @Test
    @DisplayName("a broken business rule answers 400 with its message")
    void invalidOrder() throws Exception {
        expectProblem(get("/invalid-order"), 400, "Bad Request", "Invalid status transition from PENDING to SHIPPED");
    }

    @Test
    @DisplayName("a concurrent change answers 409 without entity details")
    void optimisticLock() throws Exception {
        expectProblem(get("/stale"), 409, "Conflict",
                "The order was changed by another request. Fetch it again and retry.");
    }

    @Test
    @DisplayName("an invalid body answers 400 with every invalid field")
    void invalidBody() throws Exception {
        expectProblem(post("/orders").contentType(MediaType.APPLICATION_JSON)
                .content("{\"customerName\": \"\", \"items\": []}"), 400, "Bad Request", "The request has invalid values")
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[?(@.field == 'customerName')].message").value("Customer name is mandatory"))
                .andExpect(jsonPath("$.errors[?(@.field == 'items')].message").value("The order cannot be empty"));
    }

    @Test
    @DisplayName("an invalid parameter answers 400 with the name of the parameter, not of the method")
    void invalidParameter() throws Exception {
        expectProblem(get("/invalid-parameter"), 400, "Bad Request", "The request has invalid values")
                .andExpect(jsonPath("$.errors[0].field").value("size"))
                .andExpect(jsonPath("$.errors[0].message").value("Size cannot exceed 100"));
    }

    @Test
    @DisplayName("malformed JSON answers 400 without parser details")
    void malformedJson() throws Exception {
        expectProblem(post("/orders").contentType(MediaType.APPLICATION_JSON).content("{oops"), 400, "Bad Request",
                "The request body is not valid JSON or does not match the expected fields");
    }

    @Test
    @DisplayName("a path variable of the wrong type answers 400")
    void wrongType() throws Exception {
        expectProblem(get("/by-id/not-a-uuid"), 400, "Bad Request", "Failed to convert 'id' with value: 'not-a-uuid'");
    }

    @Test
    @DisplayName("wrong credentials answer 401 without saying which part is wrong")
    void badCredentials() throws Exception {
        expectProblem(get("/bad-credentials"), 401, "Unauthorized", "Invalid username or password");
    }

    @Test
    @DisplayName("an unknown address answers 404")
    void unknownAddress() throws Exception {
        expectProblem(get("/no-resource"), 404, "Not Found", "There is nothing at this address");
    }

    @Test
    @DisplayName("a method that the address does not support answers 405 and lists the supported ones")
    void unsupportedMethod() throws Exception {
        expectProblem(delete("/orders"), 405, "Method Not Allowed", "Method 'DELETE' is not supported.")
                .andExpect(header().string(HttpHeaders.ALLOW, "POST"));
    }

    @Test
    @DisplayName("a content type other than JSON answers 415")
    void unsupportedContentType() throws Exception {
        expectProblem(post("/orders").contentType(MediaType.TEXT_PLAIN).content("x"), 415, "Unsupported Media Type",
                "Content-Type 'text/plain' is not supported.");
    }

    @Test
    @DisplayName("an unexpected failure answers 500 and never shows its message")
    void unexpectedFailure() throws Exception {
        expectProblem(get("/unexpected"), 500, "Internal Server Error",
                "An unexpected error occurred. Please try again later.")
                .andExpect(content().string(not(containsString(DATABASE_URL))));
    }

    private ResultActions expectProblem(MockHttpServletRequestBuilder request, int status, String title, String detail)
            throws Exception {
        return mockMvc.perform(request)
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.title").value(title))
                .andExpect(jsonPath("$.detail").value(detail))
                .andExpect(jsonPath("$.instance").doesNotExist());
    }

    @RestController
    static class FailingController {

        private record Page(@Max(value = 100, message = "Size cannot exceed 100") int size) {
        }

        @GetMapping("/not-found")
        void notFound() {
            throw new OrderNotFoundException("Order with ID abc not found.");
        }

        @GetMapping("/invalid-order")
        void invalidOrder() {
            throw new InvalidOrderException("Invalid status transition from PENDING to SHIPPED");
        }

        @GetMapping("/stale")
        void stale() {
            throw new ObjectOptimisticLockingFailureException("com.oms.OrderJpaEntity", UUID.randomUUID());
        }

        @PostMapping("/orders")
        void create(@Valid @RequestBody OrderDTOs.CreateOrderRequest request) {
        }

        @GetMapping("/invalid-parameter")
        void invalidParameter() {
            try (var factory = Validation.buildDefaultValidatorFactory()) {
                throw new ConstraintViolationException(factory.getValidator().validate(new Page(101)));
            }
        }

        @GetMapping("/by-id/{id}")
        void byId(@PathVariable("id") UUID id) {
        }

        @GetMapping("/bad-credentials")
        void badCredentials() {
            throw new BadCredentialsException("Wrong password");
        }

        @GetMapping("/no-resource")
        void noResource() throws NoResourceFoundException {
            throw new NoResourceFoundException(HttpMethod.GET, "/no-resource", "no-resource");
        }

        @GetMapping("/unexpected")
        void unexpected() {
            throw new IllegalStateException("Cannot reach " + DATABASE_URL);
        }
    }
}
