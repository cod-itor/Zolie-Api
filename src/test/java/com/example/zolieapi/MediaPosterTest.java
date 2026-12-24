package com.example.zolieapi;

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
import com.example.zolieapi.service.impl.MediaPosterServiceImpl;
import java.awt.image.BufferedImage;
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
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class MediaPosterTest {

    private static final String FFMPEG = findTool("ffmpeg");

    @TempDir
    Path dir;

    @Test
    void postVideoGetsAScaledJpegPosterAndIsNotPickedAgain() throws Exception {
        assumeThat(FFMPEG).isNotNull();
        Path source = dir.resolve("in.mp4");
        Process generate = new ProcessBuilder(FFMPEG, "-y", "-f", "lavfi", "-i", "testsrc=duration=2:size=1280x720:rate=30",
                "-c:v", "libx264", "-pix_fmt", "yuv420p", source.toString())
                .redirectErrorStream(true).redirectOutput(dir.resolve("gen.log").toFile()).start();
        assertThat(generate.waitFor(60, TimeUnit.SECONDS)).isTrue();
        assertThat(generate.exitValue()).isZero();

        MediaAsset video = MediaAsset.builder().id(UUID.randomUUID()).ownerId(UUID.randomUUID())
                .objectKey("users/x/post.mp4").kind(MediaKind.VIDEO).purpose(MediaPurpose.POST).mimeType("video/mp4")
                .sizeBytes(1L).status(MediaStatus.READY).build();
        MediaAssetRepository repository = mock(MediaAssetRepository.class);
        when(repository.findNextWithoutPoster()).thenReturn(Optional.of(video)).thenReturn(Optional.empty());
        when(repository.findById(video.getId())).thenReturn(Optional.of(video));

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
                    Files.copy(from, dir.resolve("poster.jpg"), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
                uploaded.add(key + "|" + mime);
            }
        };
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        ZolieProperties properties = new ZolieProperties(null, null,
                new ZolieProperties.Storage("http://localhost:9", null, "us-east-1", "b", "a", "s", null), null, null);
        MediaPosterServiceImpl service = new MediaPosterServiceImpl(repository, storage, properties,
                new TransactionTemplate(manager));

        assertThat(service.processNext()).isTrue();

        assertThat(video.getPosterKey()).isEqualTo("users/x/post.mp4.poster.jpg");
        assertThat(video.getPosterAttempts()).isEqualTo((short) 1);
        assertThat(uploaded).containsExactly("users/x/post.mp4.poster.jpg|image/jpeg");
        BufferedImage image = ImageIO.read(dir.resolve("poster.jpg").toFile());
        assertThat(image).isNotNull();
        assertThat(Math.max(image.getWidth(), image.getHeight())).isEqualTo(720);
        assertThat(service.processNext()).isFalse();
    }

    @Test
    void failedExtractionLeavesNoPosterAndCountsTheAttempt() {
        MediaAsset video = MediaAsset.builder().id(UUID.randomUUID()).ownerId(UUID.randomUUID())
                .objectKey("users/x/broken.mp4").kind(MediaKind.VIDEO).purpose(MediaPurpose.STORY).mimeType("video/mp4")
                .sizeBytes(1L).status(MediaStatus.READY).build();
        MediaAssetRepository repository = mock(MediaAssetRepository.class);
        when(repository.findNextWithoutPoster()).thenReturn(Optional.of(video));
        StorageService storage = mock(StorageService.class);
        org.mockito.Mockito.doThrow(new IllegalStateException("missing")).when(storage).download(any(), any());
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        ZolieProperties properties = new ZolieProperties(null, null,
                new ZolieProperties.Storage("http://localhost:9", null, "us-east-1", "b", "a", "s", null), null, null);
        MediaPosterServiceImpl service = new MediaPosterServiceImpl(repository, storage, properties,
                new TransactionTemplate(manager));

        assertThat(service.processNext()).isTrue();

        assertThat(video.getPosterKey()).isNull();
        assertThat(video.getPosterAttempts()).isEqualTo((short) 1);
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
