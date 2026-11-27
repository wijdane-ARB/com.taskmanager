package com.taskmanager.core.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProdSecurityValidatorTest {
    @Test
    void strongDistinctSecretsAreAccepted() {
        assertThatCode(() -> new ProdSecurityValidator(config())).doesNotThrowAnyException();
    }

    @Test
    void defaultsAndSharedSecretsAreRejectedOutsideDev() {
        var defaults = config().withProperty("app.security.code-hmac-secret", "dev-only-change-me-code-hmac-secret-0123456789");
        assertThatThrownBy(() -> new ProdSecurityValidator(defaults)).hasMessageContaining("CODE_HMAC_SECRET");
        defaults.setActiveProfiles("dev", "prod");
        assertThatThrownBy(() -> new ProdSecurityValidator(defaults)).hasMessageContaining("CODE_HMAC_SECRET");
        var reused = config();
        reused.setProperty("jwt.secret", reused.getRequiredProperty("app.security.code-hmac-secret"));
        assertThatThrownBy(() -> new ProdSecurityValidator(reused)).hasMessageContaining("distinct");
        assertThatThrownBy(() -> new ProdSecurityValidator(config().withProperty("spring.datasource.password", "taskmanager_pass")))
                .hasMessageContaining("DB_PASSWORD");
    }

    @Test
    void onlyTheExplicitDevProfileAllowsDevelopmentDefaults() {
        var dev = new MockEnvironment();
        dev.setActiveProfiles("dev");
        assertThatCode(() -> new ProdSecurityValidator(dev)).doesNotThrowAnyException();
    }

    private MockEnvironment config() {
        return new MockEnvironment()
                .withProperty("jwt.secret", "JWT-test-secret-only-vcrwEy5520kj3521")
                .withProperty("app.security.code-hmac-secret", "HMAC-test-secret-only-hn47fe0aLk1112")
                .withProperty("spring.datasource.password", "No-real-database-cred-66")
                .withProperty("spring.mail.password", "No-real-smtp-login-57");
    }
}
