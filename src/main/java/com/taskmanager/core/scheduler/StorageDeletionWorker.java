package com.taskmanager.core.scheduler;

import com.taskmanager.core.service.StorageDeletionQueue;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.storage.cleanup-enabled", havingValue = "true", matchIfMissing = true)
public class StorageDeletionWorker {
    private final StorageDeletionQueue queue;

    StorageDeletionWorker(StorageDeletionQueue queue) {
        this.queue = queue;
    }

    @Scheduled(fixedDelay = 10000)
    void run() {
        queue.processBatch();
    }
}
