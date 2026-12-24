package com.taskmanager.core.security;

import com.taskmanager.core.event.AccessSessionsRevoked;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.event.TransactionalEventListener;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.security.revocation-pub-sub", havingValue = "true", matchIfMissing = true)
public class RedisSessionRevocations {
    private static final Logger log = LoggerFactory.getLogger(RedisSessionRevocations.class);
    static final ChannelTopic CHANNEL = new ChannelTopic("taskmanager:access-session-revocations");
    private final RedisMessageListenerContainer subscriber;
    private final StringRedisTemplate publisher;

    RedisSessionRevocations(RedisMessageListenerContainer subscriber, StringRedisTemplate publisher) {
        this.subscriber = subscriber;
        this.publisher = publisher;
    }

    @Bean
    static RedisMessageListenerContainer revocationSubscriber(RedisConnectionFactory factory, WebSocketSessionRegistry sessions) {
        var container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        // PostgreSQL remains authoritative. A listener outage must not prevent startup.
        container.setAutoStartup(false);
        container.addMessageListener((message, ignored) -> {
            String[] fields = new String(message.getBody(), StandardCharsets.UTF_8).split(":", -1);
            if (fields.length != 2) return;
            try {
                sessions.revokeSessions(new AccessSessionsRevoked(UUID.fromString(fields[0]), Long.parseLong(fields[1])));
            } catch (IllegalArgumentException e) {
                log.warn("Ignored an invalid access revocation notification");
            }
        }, CHANNEL);
        return container;
    }

    @Scheduled(fixedDelay = 5000)
    void startSubscriber() {
        if (subscriber.isRunning()) return;
        try {
            subscriber.start();
        } catch (RuntimeException e) {
            log.warn("Redis revocation subscriber could not connect. Database checks remain active.");
        }
    }

    @TransactionalEventListener
    public void publish(AccessSessionsRevoked event) {
        try {
            publisher.convertAndSend(CHANNEL.getTopic(), event.userId() + ":" + event.currentVersion());
        } catch (RuntimeException e) {
            log.warn("Redis revocation publish failed. Database checks remain active.");
        }
    }
}
