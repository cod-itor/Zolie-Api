package com.example.zolieapi.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.zolieapi.config.ZolieProperties;
import com.example.zolieapi.model.MediaAsset;
import com.example.zolieapi.model.enums.MediaKind;
import com.example.zolieapi.model.enums.MediaPurpose;
import com.example.zolieapi.model.enums.MediaStatus;
import com.example.zolieapi.repository.MediaAssetRepository;
import com.example.zolieapi.service.StorageService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class MediaOptimizationTest {

    private static final String FFMPEG = findTool("ffmpeg");
    private static final String KEY = "users/x/clip.mp4";

    @TempDir
    Path dir;

    @Test
    void highBitrate1080pVideoIsShrunkAndMadeStreamable() throws Exception {
        assumeThat(FFMPEG).isNotNull();
        Path source = generate("big.mp4", "1920x1080", "-preset", "ultrafast", "-crf", "8");
        FfmpegSupport.VideoInfo before = FfmpegSupport.probeVideo(dir, source);
        assumeThat(before.bitRate()).isGreaterThan(4_000_000L);
        Harness harness = new Harness(source, "video/mp4");

        assertThat(harness.service.processNext()).isTrue();

        FfmpegSupport.VideoInfo after = FfmpegSupport.probeVideo(dir, harness.uploaded);
        assertThat(after.codec()).isEqualTo("h264");
        assertThat(after.pixFmt()).isEqualTo("yuv420p");
        assertThat(after.shortSide()).isLessThanOrEqualTo(720);
        assertThat(after.bitRate()).isLessThanOrEqualTo(2_300_000L);
        assertThat(FfmpegSupport.moovBeforeMdat(harness.uploaded)).isTrue();
        assertThat(harness.uploadedKeys).containsExactly(KEY);
        assertThat(harness.asset.getOptimizedAt()).isNotNull();
        assertThat(harness.asset.getMimeType()).isEqualTo("video/mp4");
        assertThat(harness.asset.getWidth()).isEqualTo(after.width());
        assertThat(harness.asset.getHeight()).isEqualTo(after.height());
        assertThat(harness.asset.getSizeBytes()).isEqualTo(Files.size(harness.uploaded));
        assertThat(harness.asset.getDurationMs()).isBetween(2500, 3500);
        assertThat(harness.service.processNext()).isFalse();
    }

    @Test
    void alreadySmallH264VideoIsOnlyRemuxedWithTheIndexAtTheFront() throws Exception {
        assumeThat(FFMPEG).isNotNull();
        Path source = generate("small.mp4", "640x360", "-preset", "veryfast", "-b:v", "300k");
        assumeThat(FfmpegSupport.moovBeforeMdat(source)).isFalse();
        Harness harness = new Harness(source, "video/mp4");

        assertThat(harness.service.processNext()).isTrue();

        FfmpegSupport.VideoInfo before = FfmpegSupport.probeVideo(dir, source);
        FfmpegSupport.VideoInfo after = FfmpegSupport.probeVideo(dir, harness.uploaded);
        assertThat(FfmpegSupport.moovBeforeMdat(harness.uploaded)).isTrue();
        assertThat(after.width()).isEqualTo(640);
        assertThat(after.height()).isEqualTo(360);
        assertThat((double) Files.size(harness.uploaded)).isBetween(Files.size(source) * 0.9, Files.size(source) * 1.1);
        assertThat(frames(harness.uploaded)).isEqualTo(frames(source));
        assertThat(before.codec()).isEqualTo(after.codec());
        assertThat(harness.asset.getOptimizedAt()).isNotNull();
    }

    @Test
    void smallStreamableMp4IsLeftAloneAndJustMarkedDone() throws Exception {
        assumeThat(FFMPEG).isNotNull();
        Path source = generate("ready.mp4", "640x360", "-preset", "veryfast", "-b:v", "300k", "-movflags", "+faststart");
        Harness harness = new Harness(source, "video/mp4");

        assertThat(harness.service.processNext()).isTrue();

        assertThat(harness.uploadedKeys).isEmpty();
        assertThat(harness.asset.getOptimizedAt()).isNotNull();
        assertThat(harness.asset.getSizeBytes()).isEqualTo(1L);
    }

    @Test
    void aFailingVideoIsTriedThreeTimesAndThenLeftAlone() {
        MediaAsset asset = asset("video/mp4");
        MediaAssetRepository repository = mock(MediaAssetRepository.class);
        when(repository.findNextToOptimize()).thenAnswer(call ->
                asset.getOptimizeAttempts() < 3 && asset.getOptimizedAt() == null ? Optional.of(asset) : Optional.empty());
        when(repository.findById(asset.getId())).thenReturn(Optional.of(asset));
        StorageService storage = mock(StorageService.class);
        org.mockito.Mockito.doThrow(new IllegalStateException("missing")).when(storage).download(any(), any());
        MediaOptimizationServiceImpl service = new MediaOptimizationServiceImpl(repository, storage, configured(),
                new TransactionTemplate(transactions()));

        int runs = 0;
        while (service.processNext()) {
            runs++;
        }

        assertThat(runs).isEqualTo(3);
        assertThat(asset.getOptimizeAttempts()).isEqualTo((short) 3);
        assertThat(asset.getOptimizedAt()).isNull();
    }

    @Test
    void chatVideoIsOptimisedLikeAPostVideoButOverThreeMinutesIsFailedWithoutRetries() throws Exception {
        assumeThat(FFMPEG).isNotNull();
        Path source = generate("chat.mp4", "1280x720", "-preset", "ultrafast", "-crf", "10");
        Harness harness = new Harness(source, "video/mp4");
        harness.asset.setPurpose(MediaPurpose.CHAT);

        assertThat(harness.service.processNext()).isTrue();

        FfmpegSupport.VideoInfo after = FfmpegSupport.probeVideo(dir, harness.uploaded);
        assertThat(after.bitRate()).isLessThanOrEqualTo(2_300_000L);
        assertThat(FfmpegSupport.moovBeforeMdat(harness.uploaded)).isTrue();
        assertThat(harness.asset.getOptimizedAt()).isNotNull();

        Path longVideo = generateSeconds("long.mp4", 185);
        Harness tooLong = new Harness(longVideo, "video/mp4");
        tooLong.asset.setPurpose(MediaPurpose.CHAT);
        assertThat(tooLong.service.processNext()).isTrue();
        assertThat(tooLong.asset.getStatus()).isEqualTo(MediaStatus.FAILED);
        assertThat(tooLong.uploadedKeys).isEmpty();
    }

    private Path generateSeconds(String name, int seconds) throws Exception {
        Path target = dir.resolve(name);
        Process process = new ProcessBuilder(FFMPEG, "-y", "-f", "lavfi", "-i", "color=c=blue:size=160x90:rate=1:duration=" + seconds,
                "-c:v", "libx264", "-pix_fmt", "yuv420p", target.toString()).redirectErrorStream(true)
                .redirectOutput(dir.resolve(name + ".log").toFile()).start();
        assertThat(process.waitFor(120, TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).isZero();
        return target;
    }

    private MediaAsset asset(String mime) {
        return MediaAsset.builder().id(UUID.randomUUID()).ownerId(UUID.randomUUID()).objectKey(KEY).kind(MediaKind.VIDEO)
                .purpose(MediaPurpose.POST).mimeType(mime).sizeBytes(1L).status(MediaStatus.READY).build();
    }

    private Path generate(String name, String size, String... encoder) throws Exception {
        Path target = dir.resolve(name);
        List<String> command = new ArrayList<>(List.of(FFMPEG, "-y", "-f", "lavfi", "-i",
                "testsrc2=size=" + size + ":rate=30:duration=3", "-f", "lavfi", "-i", "sine=frequency=440:duration=3",
                "-c:v", "libx264", "-pix_fmt", "yuv420p", "-c:a", "aac", "-shortest"));
        command.addAll(List.of(encoder));
        command.add(target.toString());
        Process process = new ProcessBuilder(command).redirectErrorStream(true)
                .redirectOutput(dir.resolve(name + ".log").toFile()).start();
        assertThat(process.waitFor(120, TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).isZero();
        return target;
    }

    private String frames(Path file) throws Exception {
        return FfmpegSupport.run(dir, "ffprobe", "-v", "error", "-count_packets", "-select_streams", "v:0",
                "-show_entries", "stream=nb_read_packets", "-of", "default=noprint_wrappers=1:nokey=1", file.toString()).trim();
    }

    private static ZolieProperties configured() {
        return new ZolieProperties(null, null,
                new ZolieProperties.Storage("http://localhost:9", null, "us-east-1", "b", "a", "s", null), null, null);
    }

    private static PlatformTransactionManager transactions() {
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        return manager;
    }

    private final class Harness {

        final MediaAsset asset;
        final MediaOptimizationServiceImpl service;
        final Path uploaded = dir.resolve("uploaded.mp4");
        final List<String> uploadedKeys = new ArrayList<>();

        Harness(Path source, String mime) {
            asset = asset(mime);
            MediaAssetRepository repository = mock(MediaAssetRepository.class);
            when(repository.findNextToOptimize()).thenAnswer(call ->
                    asset.getOptimizedAt() == null ? Optional.of(asset) : Optional.empty());
            when(repository.findById(asset.getId())).thenReturn(Optional.of(asset));
            StorageService storage = new StorageService() {
                public PresignedUpload presignUpload(String key, String mime, long size) {
                    return new PresignedUpload("x", Instant.now());
                }

                public String downloadUrl(String key) {
                    return key;
                }

                public String privateDownloadUrl(String key, Duration validFor) {
                    return key;
                }

                public Optional<StoredObject> stat(String key) {
                    return Optional.empty();
                }

                public void delete(String key) {
                }

                public void download(String key, Path target) {
                    try {
                        Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException e) {
                        throw new IllegalStateException(e);
                    }
                }

                public void upload(Path from, String key, String mimeType) {
                    try {
                        Files.copy(from, uploaded, StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException e) {
                        throw new IllegalStateException(e);
                    }
                    uploadedKeys.add(key);
                }
            };
            service = new MediaOptimizationServiceImpl(repository, storage, configured(), new TransactionTemplate(transactions()));
        }
    }

    private static String findTool(String name) {
        for (String folder : List.of("/opt/homebrew/bin", "/usr/local/bin", "/usr/bin")) {
            if (Files.isExecutable(Path.of(folder, name))) {
                return folder + "/" + name;
            }
        }
        return null;
    }
}
