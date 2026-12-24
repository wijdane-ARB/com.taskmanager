package com.taskmanager.core.service.impl;

import com.taskmanager.core.service.StorageService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

@Service
@ConditionalOnProperty(name = "storage.type", havingValue = "local", matchIfMissing = true)
public class LocalDiskStorageServiceImpl implements StorageService {

    private final String uploadDir = "uploads";

    @Override
    public String store(UUID taskId, MultipartFile file, String verifiedType) {
        try {
            Path taskDir = Files.createDirectories(Path.of(uploadDir, taskId.toString()));
            String original = file.getOriginalFilename();
            String safe = original == null ? "file" : original.replaceAll("[^a-zA-Z0-9._-]", "_");
            Path target = taskDir.resolve(UUID.randomUUID() + "_" + safe.substring(0, Math.min(safe.length(), 150)));
            Path staged = Files.createTempFile(taskDir, ".upload-", ".tmp");
            try {
                try (var input = file.getInputStream()) {
                    Files.copy(input, staged, StandardCopyOption.REPLACE_EXISTING);
                }
                Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE);
                return "local:" + target;
            } finally {
                Files.deleteIfExists(staged);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to store attachment.", e);
        }
    }

    @Override
    public long storedBytes(String reference) {
        if (!reference.startsWith("local:")) throw new IllegalStateException("Unsupported attachment reference.");
        try {
            Path target = Path.of(reference.substring(6)).toRealPath();
            if (!target.startsWith(Path.of(uploadDir).toRealPath()) || !Files.isRegularFile(target)) {
                throw new IllegalStateException("Could not determine the size of an existing attachment.");
            }
            return Files.size(target);
        } catch (IOException e) {
            throw new IllegalStateException("Could not determine the size of an existing attachment.", e);
        }
    }

    @Override
    public void delete(String reference) {
        if (!reference.startsWith("local:")) throw new IllegalArgumentException("Unsupported attachment reference.");
        try {
            Path root = Path.of(uploadDir).toAbsolutePath().normalize();
            Path target = Path.of(reference.substring(6)).toAbsolutePath().normalize();
            if (!target.startsWith(root)) throw new IllegalArgumentException("Invalid attachment path.");
            if (Files.notExists(target, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
            if (!target.getParent().toRealPath().startsWith(root.toRealPath())) {
                throw new IllegalArgumentException("Invalid attachment path.");
            }
            Files.deleteIfExists(target);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to delete attachment.", e);
        }
    }
}
