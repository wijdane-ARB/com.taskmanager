package com.taskmanager.core.security;

import com.taskmanager.core.event.AccessSessionsRevoked;
import com.taskmanager.core.event.TeamMemberRemovedEvent;
import com.taskmanager.core.security.JwtService.AccessSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

@Component
public class WebSocketSessionRegistry {

    private static final Logger log = LoggerFactory.getLogger(WebSocketSessionRegistry.class);
    private static final CloseStatus MEMBERSHIP_CHANGED = CloseStatus.POLICY_VIOLATION
            .withReason("Team membership changed");
    private static final CloseStatus SESSION_ENDED = CloseStatus.POLICY_VIOLATION
            .withReason("Session ended");

    private final Map<String, Connection> connections = new HashMap<>();
    private final AccessSessions accessSessions;

    public WebSocketSessionRegistry(AccessSessions accessSessions) {
        this.accessSessions = accessSessions;
    }

    public synchronized void register(WebSocketSession socket) {
        connections.put(socket.getId(), new Connection(socket));
    }

    public synchronized void unregister(String socketId) {
        connections.remove(socketId);
    }

    public boolean bindSession(String socketId, AccessSession session) {
        synchronized (this) {
            Connection connection = connections.get(socketId);
            if (connection == null || connection.revoked || connection.session != null) {
                return false;
            }
            connection.session = session;
        }
        return isActive(socketId);
    }

    public boolean isActive(String socketId) {
        AccessSession session;
        synchronized (this) {
            Connection connection = connections.get(socketId);
            if (connection == null || connection.revoked || connection.session == null) {
                return false;
            }
            session = connection.session;
        }
        if (!accessSessions.isActive(session)) {
            close(markRevoked(session::equals), SESSION_ENDED);
            return false;
        }
        synchronized (this) {
            Connection connection = connections.get(socketId);
            return connection != null && !connection.revoked;
        }
    }

    @TransactionalEventListener
    public void revokeSessions(TeamMemberRemovedEvent event) {
        close(markRevoked(session -> event.memberUserId().equals(session.userId())), MEMBERSHIP_CHANGED);
    }

    @TransactionalEventListener
    public void revokeSessions(AccessSessionsRevoked event) {
        close(markRevoked(session -> event.userId().equals(session.userId()) && session.version() < event.currentVersion()), SESSION_ENDED);
    }

    // A different application instance may have committed the revocation.
    @Scheduled(fixedDelayString = "${app.security.revocation-sweep-ms:5000}")
    public void closeInactiveSessions() {
        List<String> socketIds;
        synchronized (this) {
            socketIds = new ArrayList<>(connections.keySet());
        }
        socketIds.forEach(this::isActive);
    }

    private synchronized List<WebSocketSession> markRevoked(Predicate<AccessSession> matches) {
        List<WebSocketSession> sockets = new ArrayList<>();
        for (Connection connection : connections.values()) {
            if (!connection.revoked && connection.session != null && matches.test(connection.session)) {
                connection.revoked = true;
                sockets.add(connection.socket);
            }
        }
        return sockets;
    }

    private void close(List<WebSocketSession> sockets, CloseStatus status) {
        for (WebSocketSession socket : sockets) {
            try {
                socket.close(status);
            } catch (IOException | RuntimeException e) {
                log.warn("Could not close revoked WebSocket session {}", socket.getId(), e);
            }
        }
    }

    private static class Connection {
        private final WebSocketSession socket;
        private AccessSession session;
        private boolean revoked;

        private Connection(WebSocketSession socket) {
            this.socket = socket;
        }
    }
}
