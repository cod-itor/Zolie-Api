package com.example.zolieapi.service;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

public interface StorageService {

    PresignedUpload presignUpload(String objectKey, String mimeType, long sizeBytes);

    String downloadUrl(String objectKey);

    default String downloadUrl(String objectKey, Instant version) {
        return downloadUrl(objectKey);
    }

    String privateDownloadUrl(String objectKey, Duration validFor);

    Optional<StoredObject> stat(String objectKey);

    void delete(String objectKey);

    void download(String objectKey, Path target);

    void upload(Path source, String objectKey, String mimeType);

    record PresignedUpload(String url, Instant expiresAt) {
    }

    record StoredObject(long sizeBytes, String contentType) {
    }
}
