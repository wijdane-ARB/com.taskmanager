package com.taskmanager.core.controller;

import com.taskmanager.core.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class AttachmentLocalFileTest {
    @TempDir Path root;
    @Test void acceptsOnlyExistingRegularFilesInTheTaskDirectory() throws Exception {
        UUID task = UUID.randomUUID();
        Path uploads = Files.createDirectory(root.resolve("uploads"));
        Path taskDir = Files.createDirectory(uploads.resolve(task.toString()));
        Path allowed = Files.writeString(taskDir.resolve("report.txt"), "fixture");
        Path outside = Files.writeString(root.resolve("other.txt"), "fixture");
        Path otherTask = Files.createDirectory(uploads.resolve(UUID.randomUUID().toString()));
        Path otherFile = Files.writeString(otherTask.resolve("report.txt"), "fixture");
        assertEquals(allowed.toRealPath(), AttachmentController.resolveLocalFile(uploads, task, "local:" + allowed));
        assertThrows(ResourceNotFoundException.class, () -> AttachmentController.resolveLocalFile(uploads, task, "local:" + outside));
        assertThrows(ResourceNotFoundException.class, () -> AttachmentController.resolveLocalFile(uploads, task, "local:" + otherFile));
        assertThrows(ResourceNotFoundException.class, () -> AttachmentController.resolveLocalFile(uploads, task, "local:" + taskDir));
        assertThrows(ResourceNotFoundException.class, () -> AttachmentController.resolveLocalFile(uploads, task, "local:" + taskDir.resolve("missing")));
    }
}
