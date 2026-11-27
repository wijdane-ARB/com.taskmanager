package com.taskmanager.core.event;

import java.util.UUID;

public record AccessSessionsRevoked(UUID userId, long currentVersion) {}
