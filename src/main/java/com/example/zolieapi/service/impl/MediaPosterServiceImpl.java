package com.example.zolieapi.service.impl;

import com.example.zolieapi.config.ZolieProperties;
import com.example.zolieapi.model.MediaAsset;
import com.example.zolieapi.repository.MediaAssetRepository;
import com.example.zolieapi.service.MediaPosterService;
import com.example.zolieapi.service.StorageService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
@RequiredArgsConstructor
public class MediaPosterServiceImpl implements MediaPosterService {

    private static final int POSTER_OFFSET_MS = 500;
    private static final int LAST_FRAME_MARGIN_MS = 100;
    private static final String POSTER_MIME = "image/jpeg";
    private static final String POSTER_SUFFIX = ".poster.jpg";

    private final MediaAssetRepository mediaAssetRepository;
    private final StorageService storageService;
    private final ZolieProperties properties;
    private final TransactionTemplate transactionTemplate;

    @Override
    public boolean processNext() {
        if (!properties.storage().isConfigured()) {
            return false;
        }
        Optional<Job> next = transactionTemplate.execute(status -> mediaAssetRepository.findNextWithoutPoster()
                .map(asset -> {
                    asset.setPosterAttempts((short) (asset.getPosterAttempts() + 1));
                    return new Job(asset.getId(), asset.getObjectKey());
                }));
        if (next == null || next.isEmpty()) {
            return false;
        }
        Job job = next.get();
        try {
            String posterKey = extract(job);
            transactionTemplate.executeWithoutResult(status ->
                    mediaAssetRepository.findById(job.id()).ifPresent(asset -> asset.setPosterKey(posterKey)));
        } catch (IOException | InterruptedException | RuntimeException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("Poster generation failed: media={} reason={}", job.id(), e.getMessage());
        }
        return true;
    }

    private String extract(Job job) throws IOException, InterruptedException {
        Path workDir = Files.createTempDirectory("zolie-poster-");
        try {
            Path input = workDir.resolve("input");
            Path poster = workDir.resolve("poster.jpg");
            storageService.download(job.objectKey(), input);
            int durationMs = FfmpegSupport.probeDurationMs(workDir, input);
            int offsetMs = Math.max(0, Math.min(POSTER_OFFSET_MS, durationMs - LAST_FRAME_MARGIN_MS));
            String hdrTransfer = FfmpegSupport.hdrTransfer(workDir, input);
            String filter = (hdrTransfer == null ? "" : FfmpegSupport.hdrToSdr(hdrTransfer) + ",")
                    + FfmpegSupport.SCALE_LONG_SIDE_TO_720 + ",format=yuv420p";
            FfmpegSupport.run(workDir, "ffmpeg", "-y", "-ss", FfmpegSupport.seconds(offsetMs), "-i", input.toString(),
                    "-frames:v", "1", "-vf", filter, "-q:v", "3", poster.toString());
            String key = job.objectKey() + POSTER_SUFFIX;
            storageService.upload(poster, key, POSTER_MIME);
            return key;
        } finally {
            FfmpegSupport.deleteRecursively(workDir);
        }
    }

    private record Job(UUID id, String objectKey) {
    }
}
