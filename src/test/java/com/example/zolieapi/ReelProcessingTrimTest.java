package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.zolieapi.config.ZolieProperties;
import com.example.zolieapi.model.MediaAsset;
import com.example.zolieapi.model.Reel;
import com.example.zolieapi.model.enums.MediaKind;
import com.example.zolieapi.model.enums.MediaPurpose;
import com.example.zolieapi.model.enums.ReelStatus;
import com.example.zolieapi.repository.MediaAssetRepository;
import com.example.zolieapi.repository.ReelRepository;
import com.example.zolieapi.service.PushService;
import com.example.zolieapi.service.StorageService;
import com.example.zolieapi.service.impl.ReelProcessingServiceImpl;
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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class ReelProcessingTrimTest {

    private static final String FFMPEG = findTool("ffmpeg");

    @TempDir
    Path dir;

    @Test
    void trimmedReelIsReadyWithTheKeptLengthAndAThumbnail() throws Exception {
        assumeThat(FFMPEG).isNotNull();
        Path source = dir.resolve("in.mp4");
        Process generate = new ProcessBuilder(FFMPEG, "-y", "-f", "lavfi", "-i", "testsrc=duration=5:size=640x360:rate=30",
                "-f", "lavfi", "-i", "sine=frequency=440:duration=5", "-c:v", "libx264", "-c:a", "aac", "-shortest",
                source.toString()).redirectErrorStream(true).redirectOutput(dir.resolve("gen.log").toFile()).start();
        assertThat(generate.waitFor(60, TimeUnit.SECONDS)).isTrue();
        assertThat(generate.exitValue()).isZero();

        UUID authorId = UUID.randomUUID();
        MediaAsset video = MediaAsset.builder().id(UUID.randomUUID()).ownerId(authorId).objectKey("users/x/reel.mp4")
                .kind(MediaKind.VIDEO).purpose(MediaPurpose.REEL).mimeType("video/mp4").sizeBytes(1L).build();
        Reel reel = Reel.builder().id(UUID.randomUUID()).authorId(authorId).videoId(video.getId()).durationMs(2500)
                .trimStartMs(1000).trimEndMs(3500).coverTimeMs(2000).build();

        ReelRepository reelRepository = mock(ReelRepository.class);
        MediaAssetRepository mediaRepository = mock(MediaAssetRepository.class);
        when(reelRepository.findNextToProcess()).thenReturn(Optional.of(reel));
        when(reelRepository.findById(reel.getId())).thenReturn(Optional.of(reel));
        when(mediaRepository.findById(video.getId())).thenReturn(Optional.of(video));
        when(mediaRepository.save(any(MediaAsset.class))).thenAnswer(call -> {
            MediaAsset saved = call.getArgument(0);
            saved.setId(UUID.randomUUID());
            return saved;
        });

        List<String> uploaded = new ArrayList<>();
        StorageService storage = new StorageService() {
            public PresignedUpload presignUpload(String key, String mime, long size) {
                return new PresignedUpload("x", Instant.now());
            }

            public String downloadUrl(String key) {
                return key;
            }

            public String privateDownloadUrl(String key, Duration validFor) {
                return downloadUrl(key);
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

            public void upload(Path from, String key, String mime) {
                try {
                    Files.copy(from, dir.resolve(key.replace('/', '_')), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
                uploaded.add(key);
            }
        };

        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        ZolieProperties properties = new ZolieProperties(null, null,
                new ZolieProperties.Storage("http://localhost:9", null, "us-east-1", "b", "a", "s", null), null, null);
        ReelProcessingServiceImpl service = new ReelProcessingServiceImpl(reelRepository, mediaRepository, storage,
                mock(PushService.class), properties, new TransactionTemplate(manager), mock(ApplicationEventPublisher.class));

        assertThat(service.processNext()).isTrue();

        assertThat(reel.getStatus()).isEqualTo(ReelStatus.READY);
        assertThat(reel.getDurationMs()).isBetween(2350, 2650);
        assertThat(reel.getThumbnailId()).isNotNull();
        assertThat(uploaded).contains("users/x/reel.mp4", "users/x/reel.mp4.thumbnail.jpg");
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
