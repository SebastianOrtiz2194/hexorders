package com.oms.infrastructure.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityPropertiesTest {

    private final ApplicationContextRunner application = new ApplicationContextRunner()
            .withUserConfiguration(Config.class)
            .withPropertyValues(
                    "oms.security.username=admin",
                    "oms.security.password=a-password",
                    "oms.security.jwt.issuer=oms",
                    "oms.security.jwt.secret=" + "s".repeat(32),
                    "oms.security.jwt.expiration-minutes=60");

    @Test
    @DisplayName("the application starts with every credential")
    void startsWithEveryCredential() {
        application.run(context -> assertThat(context.getBean(SecurityProperties.class).jwt().timeToLive())
                .isEqualTo(Duration.ofHours(1)));
    }

    @ParameterizedTest(name = "{0}={1}")
    @CsvSource({
            "username, '', OMS_SECURITY_USER",
            "password, '', OMS_SECURITY_PASS",
            "jwt.secret, '', OMS_JWT_SECRET",
            "jwt.secret, only-31-bytes-0123456789abcdefg, OMS_JWT_SECRET"
    })
    @DisplayName("the application does not start without a credential, and says which one is missing")
    void doesNotStartWithoutACredential(String property, String value, String variable) {
        application.withPropertyValues("oms.security." + property + "=" + value).run(context ->
                assertThat(context).getFailure().rootCause().hasMessageContaining("Set " + variable));
    }

    @Test
    @DisplayName("no credential is part of a log message")
    void hidesCredentials() {
        application.run(context -> {
            SecurityProperties properties = context.getBean(SecurityProperties.class);
            assertThat(properties.toString()).doesNotContain("a-password", "s".repeat(32));
            assertThat(properties.jwt().toString()).doesNotContain("s".repeat(32));
        });

        application.withPropertyValues("oms.security.jwt.secret=too-short-secret").run(context ->
                assertThat(context).getFailure().hasStackTraceContaining("OMS_JWT_SECRET")
                        .satisfies(failure -> assertThat(failure.toString()).doesNotContain("too-short-secret")));
    }

    @EnableConfigurationProperties(SecurityProperties.class)
    static class Config {
    }
}
