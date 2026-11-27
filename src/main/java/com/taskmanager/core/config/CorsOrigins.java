package com.taskmanager.core.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Arrays;
import java.util.List;

@Component
class CorsOrigins {
    private final List<String> allowed;

    CorsOrigins(@Value("${cors.allowed-origins:}") String origins, Environment environment) {
        boolean development = ProdSecurityValidator.developmentOnly(environment);
        allowed = Arrays.stream(origins.split(",", -1))
                .map(String::strip)
                .filter(origin -> !origin.isEmpty())
                .map(origin -> validate(origin, development))
                .distinct()
                .toList();
    }

    List<String> allowed() {
        return allowed;
    }

    private static String validate(String origin, boolean development) {
        try {
            URI uri = URI.create(origin);
            var scheme = uri.getScheme();
            if (uri.getHost() != null && uri.getRawUserInfo() == null
                    && uri.getRawQuery() == null && uri.getRawFragment() == null
                    && uri.getRawPath().isEmpty() && (uri.getPort() == -1 || (uri.getPort() >= 1 && uri.getPort() <= 65535))
                    && ("https".equals(scheme) || (development && "http".equals(scheme)))
                    && !uri.getRawAuthority().endsWith(":") && !origin.contains("*")) {
                return origin;
            }
        } catch (IllegalArgumentException ignored) {
            // Exposed errors describe the setting without including the input.
        }
        throw new IllegalArgumentException("CORS_ALLOWED_ORIGINS must contain exact HTTPS origins. The dev profile also accepts HTTP.");
    }
}
