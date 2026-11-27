package com.taskmanager.core.config;

import org.springframework.core.env.Environment;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

@Component
@Lazy(false)
class ProdSecurityValidator {
    private static final Set<String> DEFAULT_VALUES = Set.of(
            "dev-only-change-me-code-hmac-secret-0123456789",
            "your-very-long-dev-secret-key-at-least-32-chars",
            "very-long-test-secret-key-at-least-32-chars-for-test",
            "test-hmac-secret", "taskmanager_pass", "placeholder", "admin", "password", "changeme"
    );

    ProdSecurityValidator(Environment environment) {
        if (developmentOnly(environment)) return;

        String jwt = require(environment, "jwt.secret", "JWT_SECRET", 32, 12);
        String hmac = require(environment, "app.security.code-hmac-secret", "CODE_HMAC_SECRET", 32, 12);
        if (jwt.equals(hmac)) {
            throw new IllegalStateException("JWT_SECRET and CODE_HMAC_SECRET must use distinct keys.");
        }
        require(environment, "spring.datasource.password", "DB_PASSWORD", 16, 8);
        if (environment.getProperty("spring.mail.properties.mail.smtp.auth", Boolean.class, true)) {
            require(environment, "spring.mail.password", "MAIL_PASSWORD", 16, 8);
        }
        String redis = environment.getProperty("spring.data.redis.password", "");
        if (!redis.isEmpty()) require(environment, "spring.data.redis.password", "Redis password", 16, 8);
    }

    static boolean developmentOnly(Environment environment) {
        String[] profiles = environment.getActiveProfiles();
        if (profiles.length == 0) profiles = environment.getDefaultProfiles();
        return profiles.length == 1 && "dev".equals(profiles[0]);
    }

    private static String require(Environment env, String key, String label, int bytes, int distinct) {
        String value = env.getProperty(key, "");
        String normalized = value.strip().toLowerCase(Locale.ROOT);
        if (value.getBytes(StandardCharsets.UTF_8).length < bytes || !value.equals(value.strip())
                || value.chars().distinct().count() < distinct || DEFAULT_VALUES.contains(normalized)
                || normalized.contains("change-me") || normalized.contains("replace-me")) {
            throw new IllegalStateException(label + " requires a strong, non-default value outside the dev profile.");
        }
        return value;
    }
}
