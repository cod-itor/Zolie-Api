package com.example.zolieapi.service.impl;

import com.example.zolieapi.common.EmailTemplates;
import com.example.zolieapi.common.Enums;
import com.example.zolieapi.config.ZolieProperties;
import com.example.zolieapi.dto.response.DataExportResponse;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.exception.ErrorCode;
import com.example.zolieapi.model.DataExport;
import com.example.zolieapi.model.User;
import com.example.zolieapi.model.enums.DataExportStatus;
import com.example.zolieapi.model.enums.NotificationTarget;
import com.example.zolieapi.model.enums.NotificationType;
import com.example.zolieapi.repository.DataExportRepository;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.service.DataExportService;
import com.example.zolieapi.service.EmailService;
import com.example.zolieapi.service.IdempotencyService;
import com.example.zolieapi.service.NotificationService;
import com.example.zolieapi.service.StorageService;
import com.example.zolieapi.service.event.DataExportRequestedEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
@RequiredArgsConstructor
public class DataExportServiceImpl implements DataExportService {

    private static final Duration ONE_PER = Duration.ofHours(24);
    private static final Duration LINK_VALID_FOR = Duration.ofHours(48);
    private static final Duration STUCK_AFTER = Duration.ofHours(1);
    private static final int MAX_ATTEMPTS = 3;
    private static final int BATCH = 5;
    private static final int MAX_ERROR = 500;
    private static final String NONE = "none";

    private final DataExportRepository exportRepository;
    private final UserRepository userRepository;
    private final DataExportWriter writer;
    private final StorageService storageService;
    private final EmailService emailService;
    private final NotificationService notificationService;
    private final IdempotencyService idempotencyService;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;
    private final LoginIdentifierResolver identifierResolver;
    private final ZolieProperties properties;

    @Override
    @Transactional
    public DataExportResponse request(UUID userId) {
        idempotencyService.lock("data-export:" + userId);
        Instant now = Instant.now();
        exportRepository.findCountedSince(userId, now.minus(ONE_PER)).ifPresent(recent -> {
            Instant allowedAt = recent.getRequestedAt().plus(ONE_PER);
            throw new ApiException(ErrorCode.RATE_LIMITED, "You can download your data once every 24 hours.",
                    Math.max(1, Duration.between(now, allowedAt).toSeconds()));
        });
        DataExport export = exportRepository.saveAndFlush(DataExport.builder().userId(userId).build());
        eventPublisher.publishEvent(new DataExportRequestedEvent(export.getId()));
        log.info("Data export requested: user={} export={}", userId, export.getId());
        return toResponse(export);
    }

    @Override
    @Transactional(readOnly = true)
    public DataExportResponse latest(UUID userId) {
        return exportRepository.findFirstByUserIdOrderByRequestedAtDesc(userId)
                .map(this::toResponse)
                .orElseGet(() -> new DataExportResponse(null, NONE, null, null, null, null, null, null));
    }

    @Override
    public void process(UUID exportId) {
        Integer claimed = transactionTemplate.execute(status -> exportRepository.claim(exportId));
        if (claimed == null || claimed == 0) {
            return;
        }
        DataExport export = exportRepository.findById(exportId).orElse(null);
        if (export == null) {
            return;
        }
        Path file = null;
        try {
            file = Files.createTempFile("zolie-export-", ".zip");
            writer.write(export.getUserId(), file);
            String objectKey = "exports/%s/%s.zip".formatted(export.getUserId(), exportId);
            long size = Files.size(file);
            storageService.upload(file, objectKey, "application/zip");
            Ready ready = transactionTemplate.execute(status -> markReady(exportId, objectKey, size));
            if (ready == null) {
                storageService.delete(objectKey);
                return;
            }
            sendEmail(ready);
            log.info("Data export ready: user={} export={} bytes={}", export.getUserId(), exportId, size);
        } catch (IOException | RuntimeException e) {
            log.error("Data export failed: export={}", exportId, e);
            String error = String.valueOf(e.getMessage());
            transactionTemplate.executeWithoutResult(status -> markFailed(exportId,
                    error.substring(0, Math.min(error.length(), MAX_ERROR))));
        } finally {
            deleteQuietly(file);
        }
    }

    @Override
    public void processQueued() {
        transactionTemplate.executeWithoutResult(status ->
                exportRepository.requeueStuck(Instant.now().minus(STUCK_AFTER), MAX_ATTEMPTS));
        for (UUID exportId : exportRepository.findQueued(BATCH)) {
            process(exportId);
        }
    }

    private Ready markReady(UUID exportId, String objectKey, long size) {
        DataExport export = exportRepository.findById(exportId).orElse(null);
        if (export == null) {
            return null;
        }
        Instant now = Instant.now();
        export.setStatus(DataExportStatus.READY);
        export.setObjectKey(objectKey);
        export.setSizeBytes(size);
        export.setError(null);
        export.setCompletedAt(now);
        export.setExpiresAt(now.plus(LINK_VALID_FOR));
        exportRepository.saveAndFlush(export);
        notificationService.send(export.getUserId(), null, NotificationType.DATA_EXPORT_READY,
                NotificationTarget.DATA_EXPORT, exportId);
        User user = userRepository.findById(export.getUserId()).orElse(null);
        return user == null ? null : new Ready(user.getEmail(), user.getDisplayName(), objectKey, size);
    }

    private void markFailed(UUID exportId, String error) {
        exportRepository.findById(exportId).ifPresent(export -> {
            boolean retry = export.getAttempts() < MAX_ATTEMPTS;
            export.setStatus(retry ? DataExportStatus.QUEUED : DataExportStatus.FAILED);
            export.setError(error);
            exportRepository.saveAndFlush(export);
        });
    }

    private void sendEmail(Ready ready) {
        if (ready.email() == null || identifierResolver.isInternal(ready.email())) {
            return;
        }
        try {
            String link = storageService.privateDownloadUrl(ready.objectKey(), LINK_VALID_FOR);
            emailService.send(EmailTemplates.dataExport(new EmailTemplates.DataExportEmail(ready.email(), ready.name(),
                    link, LINK_VALID_FOR, ready.size(), properties.email().logoUrl())));
        } catch (RuntimeException e) {
            log.warn("Could not send the data export email: {}", e.getMessage());
        }
    }

    private DataExportResponse toResponse(DataExport export) {
        Instant now = Instant.now();
        boolean downloadable = export.getStatus() == DataExportStatus.READY && export.getObjectKey() != null
                && export.getExpiresAt() != null && export.getExpiresAt().isAfter(now);
        String url = downloadable
                ? storageService.privateDownloadUrl(export.getObjectKey(), Duration.between(now, export.getExpiresAt()))
                : null;
        Instant nextAllowedAt = export.getStatus() == DataExportStatus.FAILED ? null
                : export.getRequestedAt().plus(ONE_PER);
        return new DataExportResponse(export.getId(), Enums.value(export.getStatus()), export.getRequestedAt(),
                export.getCompletedAt(), export.getSizeBytes(), url, downloadable ? export.getExpiresAt() : null,
                nextAllowedAt != null && nextAllowedAt.isAfter(now) ? nextAllowedAt : null);
    }

    private void deleteQuietly(Path file) {
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("Could not delete a temporary export file: {}", e.getMessage());
        }
    }

    private record Ready(String email, String name, String objectKey, long size) {
    }
}
