package com.taskmanager.core.service.impl;

import com.taskmanager.core.service.StorageService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.IOException;
import java.util.UUID;

@Service
@ConditionalOnProperty(name = "storage.type", havingValue = "s3")
public class S3StorageServiceImpl implements StorageService {

    private final S3Client s3Client;
    private final String bucketName;

    public S3StorageServiceImpl(
            S3Client s3Client,
            @Value("${storage.s3.bucket}") String bucketName) {
        this.s3Client = s3Client;
        this.bucketName = bucketName;
    }

    @Override
    public String store(UUID taskId, MultipartFile file, String verifiedType) {
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || originalFilename.isBlank()) {
            originalFilename = "unnamed_file";
        }

        String safeFilename = UUID.randomUUID().toString().substring(0, 8) + "_"
                + originalFilename.replaceAll("[^a-zA-Z0-9\\.\\-]", "_");
        String objectKey = "tasks/" + taskId + "/" + safeFilename;

        try {
            PutObjectRequest putObjectRequest = PutObjectRequest.builder()
                    .bucket(bucketName)
                    .key(objectKey)
                    .contentType(verifiedType)
                    .build();

            try (var input = file.getInputStream()) {
                s3Client.putObject(putObjectRequest, RequestBody.fromInputStream(input, file.getSize()));
            }

            // Only the object key is stored; presigned URLs are generated on download.
            return "s3:" + objectKey;

        } catch (IOException e) {
            throw new RuntimeException("Failed to upload file to S3: " + e.getMessage(), e);
        }
    }

    @Override
    public long storedBytes(String reference) {
        if (!reference.startsWith("s3:")) throw new IllegalStateException("Unsupported attachment reference.");
        return s3Client.headObject(request -> request.bucket(bucketName).key(reference.substring(3))).contentLength();
    }

    @Override
    public void delete(String reference) {
        if (!reference.startsWith("s3:")) throw new IllegalArgumentException("Unsupported attachment reference.");
        s3Client.deleteObject(DeleteObjectRequest.builder().bucket(bucketName).key(reference.substring(3)).build());
    }
}
