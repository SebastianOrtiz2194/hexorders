package com.oms.infrastructure.security;

import com.oms.application.port.input.CreateOrderUseCase;
import com.oms.application.port.input.GetOrderUseCase;
import com.oms.application.port.input.UpdateOrderStatusUseCase;
import com.oms.domain.model.Order;
import com.oms.domain.model.PagedResult;
import com.oms.infrastructure.adapter.input.rest.AuthController;
import com.oms.infrastructure.adapter.input.rest.OrderController;
import com.oms.infrastructure.adapter.input.rest.OrderRestMapper;
import com.oms.infrastructure.config.SecurityConfig;
import com.oms.infrastructure.config.SecurityProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        controllers = {AuthController.class, OrderController.class},
        properties = {
                "oms.security.username=admin",
                "oms.security.password=admin123",
                "oms.security.jwt.issuer=oms-test",
                "oms.security.jwt.secret=test-secret-key-with-at-least-32-bytes!!",
                "oms.security.jwt.expiration-minutes=30"
        }
)
@Import({SecurityConfig.class, JwtTokenService.class})
class JwtAuthenticationFlowTest {

    private static final String TOKEN_URL = "/api/v1/auth/token";
    private static final String ORDERS_URL = "/api/v1/orders";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtEncoder jwtEncoder;

    @MockitoBean
    private CreateOrderUseCase createOrderUseCase;

    @MockitoBean
    private GetOrderUseCase getOrderUseCase;

    @MockitoBean
    private UpdateOrderStatusUseCase updateOrderStatusUseCase;

    @MockitoBean
    private OrderRestMapper orderRestMapper;

    @Test
    @DisplayName("POST /auth/token - 200 OK issues a signed JWT for valid credentials")
    void issueToken_withValidCredentials_returnsJwt() throws Exception {
        mockMvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access_token").isNotEmpty())
                .andExpect(jsonPath("$.token_type").value("Bearer"))
                .andExpect(jsonPath("$.expires_in").value(1800));
    }

    @Test
    @DisplayName("POST /auth/token - 401 Unauthorized for wrong password")
    void issueToken_withInvalidPassword_returns401() throws Exception {
        mockMvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"wrong-password\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("Invalid username or password"));
    }

    @Test
    @DisplayName("POST /auth/token - 401 Unauthorized for unknown user")
    void issueToken_withUnknownUser_returns401() throws Exception {
        mockMvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"ghost\",\"password\":\"admin123\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid username or password"));
    }

    @Test
    @DisplayName("POST /auth/token - 400 Bad Request when credentials are blank")
    void issueToken_withBlankCredentials_returns400() throws Exception {
        mockMvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /orders - 200 OK when presenting a freshly issued JWT (full E2E flow)")
    void protectedEndpoint_withIssuedToken_returns200() throws Exception {
        String token = obtainAccessToken("admin", "admin123");
        when(getOrderUseCase.getAllOrders(anyInt(), anyInt()))
                .thenReturn(new PagedResult<Order>(List.of(), 0, 20, 0L, 0));

        mockMvc.perform(get(ORDERS_URL)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("GET /orders - 401 Unauthorized when no token is presented")
    void protectedEndpoint_withoutToken_returns401() throws Exception {
        mockMvc.perform(get(ORDERS_URL))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /orders - 401 Unauthorized for a tampered/garbage token")
    void protectedEndpoint_withGarbageToken_returns401() throws Exception {
        mockMvc.perform(get(ORDERS_URL)
                        .header("Authorization", "Bearer not.a.valid.token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /orders - 401 Unauthorized for a token signed with a different secret")
    void protectedEndpoint_withForeignSignature_returns401() throws Exception {
        var foreignKey = new SecretKeySpec("f".repeat(32).getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        String token = signToken(new SecurityConfig().jwtEncoder(foreignKey), "oms-test");

        mockMvc.perform(get(ORDERS_URL)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /orders - 401 Unauthorized for a token of another issuer, even with the right signature")
    void protectedEndpoint_withForeignIssuer_returns401() throws Exception {
        String token = signToken(jwtEncoder, "someone-else");

        mockMvc.perform(get(ORDERS_URL)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /orders - 200 OK for a token with the right issuer and signature")
    void protectedEndpoint_withOwnIssuerAndSignature_returns200() throws Exception {
        when(getOrderUseCase.getAllOrders(anyInt(), anyInt()))
                .thenReturn(new PagedResult<Order>(List.of(), 0, 20, 0L, 0));

        mockMvc.perform(get(ORDERS_URL)
                        .header("Authorization", "Bearer " + signToken(jwtEncoder, "oms-test")))
                .andExpect(status().isOk());
    }

    private static String signToken(JwtEncoder encoder, String issuer) {
        var properties = new SecurityProperties("admin", "admin123",
                new SecurityProperties.Jwt(issuer, "x".repeat(32), 30));
        return new JwtTokenService(encoder, properties)
                .generateToken(new TestingAuthenticationToken("admin", null, "ROLE_ADMIN"));
    }

    private String obtainAccessToken(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post(TOKEN_URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.get("access_token").asString();
    }
}
