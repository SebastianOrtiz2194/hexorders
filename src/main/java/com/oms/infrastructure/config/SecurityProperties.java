package com.oms.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.Assert;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

@ConfigurationProperties("oms.security")
public record SecurityProperties(String username, String password, Jwt jwt) {

    public SecurityProperties {
        Assert.hasText(username, "Set OMS_SECURITY_USER, or use the local profile for development");
        Assert.hasText(password, "Set OMS_SECURITY_PASS, or use the local profile for development");
    }

    public record Jwt(String issuer, String secret, long expirationMinutes) {

        private static final int MIN_SECRET_BYTES = 32;

        public Jwt {
            Assert.hasText(issuer, "Set OMS_JWT_ISSUER");
            Assert.isTrue(secret != null && secret.getBytes(StandardCharsets.UTF_8).length >= MIN_SECRET_BYTES,
                    "Set OMS_JWT_SECRET to at least 32 bytes, or use the local profile for development");
            Assert.isTrue(expirationMinutes > 0, "OMS_JWT_EXPIRATION_MINUTES must be above 0");
        }

        public Duration timeToLive() {
            return Duration.ofMinutes(expirationMinutes);
        }

        @Override
        public String toString() {
            return "Jwt[issuer=" + issuer + ", expirationMinutes=" + expirationMinutes + "]";
        }
    }

    @Override
    public String toString() {
        return "SecurityProperties[username=" + username + "]";
    }
}
