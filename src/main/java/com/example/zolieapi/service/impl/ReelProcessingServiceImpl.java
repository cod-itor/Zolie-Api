package com.example.zolieapi.service.impl;

import com.example.zolieapi.config.ZolieProperties;
import com.example.zolieapi.model.MediaAsset;
import com.example.zolieapi.model.Reel;
import com.example.zolieapi.model.enums.MediaKind;
import com.example.zolieapi.model.enums.MediaPurpose;
import com.example.zolieapi.model.enums.MediaStatus;
import com.example.zolieapi.model.enums.ReelStatus;
import com.example.zolieapi.repository.MediaAssetRepository;
import com.example.zolieapi.repository.ReelRepository;
import com.example.zolieapi.service.PushService;
import com.example.zolieapi.service.ReelProcessingService;
import com.example.zolieapi.service.StorageService;
import com.example.zolieapi.service.event.ReelStatusEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReelProcessingServiceImpl implements ReelProcessingService {

    private static final int MIN_REEL_MS = 1_000;
    private static final int MAX_REEL_MS = 90_000;
    private static final int MAX_SOURCE_MS = 600_000;
    private static final int DEFAULT_COVER_OFFSET_MS = 500;
    private static final int LAST_FRAME_MARGIN_MS = 100;
    private static final String OUTPUT_MIME = "video/mp4";
    private static final String THUMBNAIL_MIME = "image/jpeg";

    private final ReelRepository reelRepository;
    private final MediaAssetRepository mediaAssetRepository;
    private final StorageService storageService;
    private final PushService pushService;
    private final ZolieProperties properties;
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    public boolean processNext() {
        Optional<Job> next = transactionTemplate.execute(status -> reelRepository.findNextToProcess()
                .flatMap(reel -> mediaAssetRepository.findById(reel.getVideoId())
                        .map(video -> new Job(reel.getId(), reel.getAuthorId(), video.getId(), video.getObjectKey(),
                                reel.getTrimStartMs(), reel.getTrimEndMs(), reel.getCoverTimeMs()))));
        if (next == null || next.isEmpty()) {
            return false;
        }
        Job job = next.get();
        try {
            Transcoded transcoded = properties.storage().isConfigured() ? transcode(job) : null;
            transactionTemplate.executeWithoutResult(status -> markReady(job, transcoded));
            eventPublisher.publishEvent(new ReelStatusEvent(job.reelId(), job.authorId(), ReelStatusEvent.READY));
            pushService.send(job.authorId(), Map.of("type", "reel_ready", "reelId", job.reelId().toString()));
        } catch (IOException | InterruptedException | RuntimeException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.error("Reel processing failed: reel={} reason={}", job.reelId(), e.getMessage());
            transactionTemplate.executeWithoutResult(status -> markFailed(job));
            eventPublisher.publishEvent(new ReelStatusEvent(job.reelId(), job.authorId(), ReelStatusEvent.FAILED));
            pushService.send(job.authorId(), Map.of("type", "upload_failed", "reelId", job.reelId().toString()));
        }
        return true;
    }

    private void markReady(Job job, Transcoded transcoded) {
        Optional<Reel> found = reelRepository.findById(job.reelId());
        if (found.isEmpty()) {
            return;
        }
        Reel reel = found.get();
        MediaAsset video = mediaAssetRepository.findById(job.videoId()).orElseThrow();
        if (transcoded != null) {
            video.setMimeType(OUTPUT_MIME);
            video.setSizeBytes(transcoded.videoBytes());
            video.setDurationMs(transcoded.durationMs());
            video.setHeight(720);
            reel.setDurationMs(transcoded.durationMs());
            reel.setThumbnailId(mediaAssetRepository.save(MediaAsset.builder()
                    .ownerId(job.authorId())
                    .objectKey(transcoded.thumbnailKey())
                    .kind(MediaKind.IMAGE)
                    .purpose(MediaPurpose.REEL_THUMBNAIL)
                    .mimeType(THUMBNAIL_MIME)
                    .sizeBytes(transcoded.thumbnailBytes())
                    .status(MediaStatus.READY)
                    .build()).getId());
        }
        video.setStatus(MediaStatus.READY);
        reel.setStatus(ReelStatus.READY);
    }

    private void markFailed(Job job) {
        mediaAssetRepository.findById(job.videoId()).ifPresent(video -> video.setStatus(MediaStatus.FAILED));
        reelRepository.findById(job.reelId()).ifPresent(reel -> reel.setStatus(ReelStatus.FAILED));
    }

    private Transcoded transcode(Job job) throws IOException, InterruptedException {
        Path workDir = Files.createTempDirectory("zolie-reel-");
        try {
            Path input = workDir.resolve("input");
            Path output = workDir.resolve("output.mp4");
            Path thumbnail = workDir.resolve("thumbnail.jpg");
            storageService.download(job.objectKey(), input);

            int sourceMs = FfmpegSupport.probeDurationMs(workDir, input);
            int startMs = job.trimStartMs() == null ? 0 : job.trimStartMs();
            int endMs = job.trimEndMs() == null ? sourceMs : Math.min(job.trimEndMs(), sourceMs);
            int keptMs = endMs - startMs;
            if (sourceMs <= 0 || sourceMs > MAX_SOURCE_MS || keptMs < MIN_REEL_MS || keptMs > MAX_REEL_MS) {
                throw new IllegalStateException("Video duration is outside the allowed range: source=" + sourceMs
                        + " ms, kept=" + keptMs + " ms");
            }
            String hdrTransfer = FfmpegSupport.hdrTransfer(workDir, input);
            String videoFilter = (hdrTransfer == null ? "" : FfmpegSupport.hdrToSdr(hdrTransfer) + ",")
                    + FfmpegSupport.SCALE_SHORT_SIDE_TO_720 + ",format=yuv420p";
            FfmpegSupport.run(workDir, "ffmpeg", "-y", "-ss", FfmpegSupport.seconds(startMs), "-to", FfmpegSupport.seconds(endMs), "-i", input.toString(),
                    "-vf", videoFilter, "-c:v", "libx264", "-preset", "veryfast", "-crf", "26",
                    "-maxrate", "1800k", "-bufsize", "3600k",
                    "-pix_fmt", "yuv420p", "-profile:v", "high",
                    "-c:a", "aac", "-b:a", "128k", "-movflags", "+faststart", output.toString());
            int durationMs = Math.min(FfmpegSupport.probeDurationMs(workDir, output), keptMs);
            int coverOffsetMs = job.coverTimeMs() == null ? DEFAULT_COVER_OFFSET_MS : job.coverTimeMs() - startMs;
            coverOffsetMs = Math.max(0, Math.min(coverOffsetMs, durationMs - LAST_FRAME_MARGIN_MS));
            FfmpegSupport.run(workDir, "ffmpeg", "-y", "-ss", FfmpegSupport.seconds(coverOffsetMs), "-i", output.toString(), "-frames:v", "1",
                    "-q:v", "3", thumbnail.toString());

            String thumbnailKey = job.objectKey() + ".thumbnail.jpg";
            storageService.upload(output, job.objectKey(), OUTPUT_MIME);
            storageService.upload(thumbnail, thumbnailKey, THUMBNAIL_MIME);
            return new Transcoded(durationMs, Files.size(output), thumbnailKey, Files.size(thumbnail));
        } finally {
            FfmpegSupport.deleteRecursively(workDir);
        }
    }

    private record Job(UUID reelId, UUID authorId, UUID videoId, String objectKey, Integer trimStartMs,
                       Integer trimEndMs, Integer coverTimeMs) {
    }

    private record Transcoded(int durationMs, long videoBytes, String thumbnailKey, long thumbnailBytes) {
    }
}
