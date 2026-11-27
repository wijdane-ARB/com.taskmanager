package com.taskmanager.core.security;

import com.taskmanager.core.repository.UserRepository;
import com.taskmanager.core.security.JwtService.AccessSession;
import io.jsonwebtoken.JwtException;
import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Component
public class AccessSessions {

    private final JwtService jwtService;
    private final UserRepository users;

    public AccessSessions(JwtService jwtService, UserRepository users) {
        this.jwtService = jwtService;
        this.users = users;
    }

    public Optional<AccessSession> authenticate(String token) {
        try {
            var session = jwtService.extractSession(token);
            return isActive(session) ? Optional.of(session) : Optional.empty();
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public boolean isActive(AccessSession session) {
        try {
            return Instant.now().isBefore(session.expiresAt())
                    && users.existsByIdAndAccessTokenVersionAndEmailVerifiedTrue(session.userId(), session.version());
        } catch (DataAccessException e) {
            return false;
        }
    }

    UsernamePasswordAuthenticationToken principal(AccessSession session) {
        var authentication = UsernamePasswordAuthenticationToken.authenticated(
                session.userId(), null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
        authentication.setDetails(session);
        return authentication;
    }
}
