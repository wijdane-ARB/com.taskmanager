package com.taskmanager.core.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CorsOriginsTest {
    @Test
    void nonDevHasNoImplicitOrigins() {
        assertThat(new CorsOrigins("", new MockEnvironment()).allowed()).isEmpty();
        assertThat(new CorsOrigins("https://app.example.test, https://ops.example.test:8443",
                new MockEnvironment()).allowed()).containsExactly("https://app.example.test", "https://ops.example.test:8443");
    }

    @ParameterizedTest
    @ValueSource(strings = {"*", "https://*.example.test", "https://app.example.test/path",
            "https://name@app.example.test", "http://localhost:3000", "https://app.example.test:999999"})
    void rejectsInvalidOrigins(String origin) {
        assertThatThrownBy(() -> new CorsOrigins(origin, new MockEnvironment()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void devAcceptsExactHttpOrigin() {
        var dev = new MockEnvironment();
        dev.setActiveProfiles("dev");
        assertThat(new CorsOrigins("http://localhost:3000", dev).allowed()).containsExactly("http://localhost:3000");
    }
}
