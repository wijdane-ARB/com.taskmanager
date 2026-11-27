package com.taskmanager.core.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.lang.NonNull;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final AccessSessions sessions;

    public JwtAuthenticationFilter(AccessSessions sessions) {
        this.sessions = sessions;
    }

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain
    ) throws ServletException, IOException {

        final String authHeader = request.getHeader("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        var context = SecurityContextHolder.getContext();
        if (context.getAuthentication() == null) {
            sessions.authenticate(authHeader.substring(7))
                    .ifPresent(session -> context.setAuthentication(sessions.principal(session)));
        }

        filterChain.doFilter(request, response);
    }
}