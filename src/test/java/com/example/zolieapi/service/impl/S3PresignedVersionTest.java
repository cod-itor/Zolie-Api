package com.example.zolieapi.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;

import com.example.zolieapi.config.ZolieProperties;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class S3PresignedVersionTest {

    private static final String LOCAL_S3 = System.getenv("ZOLIE_TEST_S3_ENDPOINT");

    @TempDir
    Path dir;

    @Test
    void presignedUrlCarriesASignedVersionOnlyAfterOptimisation() {
        S3StorageServiceImpl storage = new S3StorageServiceImpl(new ZolieProperties.Storage("http://localhost:9", null,
                "us-east-1", "bucket", "access", "secret", null));
        Instant optimizedAt = Instant.ofEpochSecond(1_800_000_000L);

        String before = storage.downloadUrl("users/a/video.mp4", null);
        String after = storage.downloadUrl("users/a/video.mp4", optimizedAt);

        assertThat(before).doesNotContain("v=1800000000").doesNotContain("&v=").doesNotContain("?v=");
        assertThat(after).contains("v=1800000000").contains("X-Amz-Signature=").contains("response-cache-control=");
        assertThat(storage.downloadUrl("users/a/video.mp4")).isEqualTo(storage.downloadUrl("users/a/video.mp4", null));
    }

    @Test
    void publicBaseUrlGetsAPlainVersionParameter() {
        S3StorageServiceImpl storage = new S3StorageServiceImpl(new ZolieProperties.Storage("http://localhost:9", null,
                "us-east-1", "bucket", "access", "secret", "https://cdn.example.com/"));

        assertThat(storage.downloadUrl("k.mp4", null)).isEqualTo("https://cdn.example.com/k.mp4");
        assertThat(storage.downloadUrl("k.mp4", Instant.ofEpochSecond(42))).isEqualTo("https://cdn.example.com/k.mp4?v=42");
    }

    @Test
    void versionedPresignedUrlReallyDownloadsFromARealS3() throws Exception {
        assumeThat(LOCAL_S3).isNotNull();
        S3StorageServiceImpl storage = new S3StorageServiceImpl(new ZolieProperties.Storage(LOCAL_S3, null, "us-east-1",
                "zolie-test", "verifyaccess", "verifysecret123", null));
        String key = "users/test/" + UUID.randomUUID() + ".mp4";
        Path file = dir.resolve("x.bin");
        Files.writeString(file, "hello optimised video");
        storage.upload(file, key, "video/mp4");

        HttpClient client = HttpClient.newHttpClient();
        for (Instant version : new Instant[] {null, Instant.ofEpochSecond(1_800_000_000L)}) {
            String url = storage.downloadUrl(key, version);
            HttpResponse<String> response = client.send(HttpRequest.newBuilder(URI.create(url)).build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertThat(response.statusCode()).as(url).isEqualTo(200);
            assertThat(response.body()).isEqualTo("hello optimised video");
            assertThat(response.headers().firstValue("Cache-Control")).hasValue("public, max-age=31536000, immutable");
        }

        String tampered = storage.downloadUrl(key, Instant.ofEpochSecond(1_800_000_000L)).replace("v=1800000000", "v=1800000001");
        assertThat(client.send(HttpRequest.newBuilder(URI.create(tampered)).build(), HttpResponse.BodyHandlers.ofString())
                .statusCode()).isEqualTo(403);
    }
}
