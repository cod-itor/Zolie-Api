package com.example.zolieapi.service.impl;

import com.example.zolieapi.config.ZolieProperties;
import com.example.zolieapi.model.enums.MediaPurpose;
import com.example.zolieapi.model.enums.MediaStatus;
import com.example.zolieapi.repository.MediaAssetRepository;
import com.example.zolieapi.service.MediaOptimizationService;
import com.example.zolieapi.service.StorageService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
@RequiredArgsConstructor
public class MediaOptimizationServiceImpl implements MediaOptimizationService {

    private static final int MAX_SHORT_SIDE = 720;
    private static final long MAX_SKIP_BITRATE = 2_000_000;
    private static final String OUTPUT_MIME = "video/mp4";
    private static final int MAX_CHAT_VIDEO_MS = 182_000;

    private final MediaAssetRepository mediaAssetRepository;
    private final StorageService storageService;
    private final ZolieProperties properties;
    private final TransactionTemplate transactionTemplate;

    @Override
    public boolean processNext() {
        if (!properties.storage().isConfigured()) {
            return false;
        }
        Optional<Job> next = transactionTemplate.execute(status -> mediaAssetRepository.findNextToOptimize()
                .map(asset -> {
                    asset.setOptimizeAttempts((short) (asset.getOptimizeAttempts() + 1));
                    return new Job(asset.getId(), asset.getObjectKey(), asset.getMimeType(),
                            asset.getPurpose() == MediaPurpose.CHAT);
                }));
        if (next == null || next.isEmpty()) {
            return false;
        }
        Job job = next.get();
        try {
            Result result = optimize(job);
            transactionTemplate.executeWithoutResult(status -> mediaAssetRepository.findById(job.id()).ifPresent(asset -> {
                if (result.replaced()) {
                    asset.setMimeType(OUTPUT_MIME);
                    asset.setSizeBytes(result.sizeBytes());
                    asset.setWidth(result.width());
                    asset.setHeight(result.height());
                    asset.setDurationMs(result.durationMs());
                }
                asset.setOptimizedAt(Instant.now());
            }));
        } catch (IOException | InterruptedException | RuntimeException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("Video optimisation failed: media={} reason={}", job.id(), e.getMessage());
            if (e instanceof TooLong) {
                transactionTemplate.executeWithoutResult(status ->
                        mediaAssetRepository.findById(job.id()).ifPresent(asset -> asset.setStatus(MediaStatus.FAILED)));
            }
        }
        return true;
    }

    private Result optimize(Job job) throws IOException, InterruptedException {
        Path workDir = Files.createTempDirectory("zolie-optimize-");
        try {
            Path input = workDir.resolve("input");
            Path output = workDir.resolve("output.mp4");
            storageService.download(job.objectKey(), input);
            FfmpegSupport.VideoInfo info = FfmpegSupport.probeVideo(workDir, input);
            if (info.width() <= 0 || info.height() <= 0) {
                throw new IllegalStateException("The file has no video stream");
            }
            if (job.chat() && info.durationMs() > MAX_CHAT_VIDEO_MS) {
                throw new TooLong("A chat video can be at most 3 minutes long");
            }
            String hdrTransfer = FfmpegSupport.hdrTransfer(workDir, input);
            boolean alreadyLight = "h264".equals(info.codec()) && "yuv420p".equals(info.pixFmt())
                    && info.shortSide() <= MAX_SHORT_SIDE && info.bitRate() > 0 && info.bitRate() <= MAX_SKIP_BITRATE
                    && hdrTransfer == null;
            if (alreadyLight) {
                if (OUTPUT_MIME.equals(job.mimeType()) && FfmpegSupport.moovBeforeMdat(input)) {
                    return Result.unchanged();
                }
                FfmpegSupport.run(workDir, "ffmpeg", "-y", "-i", input.toString(), "-map", "0:v:0", "-map", "0:a?",
                        "-c", "copy", "-movflags", "+faststart", output.toString());
            } else {
                String filter = (hdrTransfer == null ? "" : FfmpegSupport.hdrToSdr(hdrTransfer) + ",")
                        + FfmpegSupport.SCALE_SHORT_SIDE_TO_720 + ",format=yuv420p";
                FfmpegSupport.run(workDir, "ffmpeg", "-y", "-i", input.toString(), "-map", "0:v:0", "-map", "0:a?",
                        "-vf", filter, "-c:v", "libx264", "-preset", "veryfast", "-crf", "26",
                        "-maxrate", "1800k", "-bufsize", "3600k", "-pix_fmt", "yuv420p", "-profile:v", "high",
                        "-c:a", "aac", "-b:a", "112k", "-movflags", "+faststart", output.toString());
            }
            FfmpegSupport.VideoInfo result = FfmpegSupport.probeVideo(workDir, output);
            storageService.upload(output, job.objectKey(), OUTPUT_MIME);
            return new Result(true, Files.size(output), result.width(), result.height(), result.durationMs());
        } finally {
            FfmpegSupport.deleteRecursively(workDir);
        }
    }

    private static final class TooLong extends IllegalStateException {

        TooLong(String message) {
            super(message);
        }
    }

    private record Job(UUID id, String objectKey, String mimeType, boolean chat) {
    }

    private record Result(boolean replaced, long sizeBytes, int width, int height, int durationMs) {

        static Result unchanged() {
            return new Result(false, 0, 0, 0, 0);
        }
    }
}
