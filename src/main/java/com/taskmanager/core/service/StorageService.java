package com.taskmanager.core.service;

import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

public interface StorageService {
    /**
     * Stores a file and returns its storage reference ("local:<path>" or "s3:<key>").
     */
    String store(UUID taskId, MultipartFile file, String verifiedType);

    long storedBytes(String reference);

    /**
     * Idempotent deletion of a stored object. Storage failures propagate to the retry worker.
     */
    void delete(String fileUrl);
}