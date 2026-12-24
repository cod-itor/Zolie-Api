package com.example.zolieapi.service.impl;

import com.example.zolieapi.config.ZolieProperties;
import com.example.zolieapi.service.StorageService;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@Slf4j
public class S3StorageServiceImpl implements StorageService {

    private static final Duration UPLOAD_TTL = Duration.ofMinutes(10);
    private static final Duration DOWNLOAD_TTL = Duration.ofHours(1);

    private final String bucket;
    private final String publicBaseUrl;
    private final S3Client client;
    private static final String IMMUTABLE_CACHE_CONTROL = "public, max-age=31536000, immutable";

    private final S3Presigner presigner;
    private volatile boolean bucketReady;

    public S3StorageServiceImpl(ZolieProperties.Storage storage) {
        this.bucket = storage.bucket();
        this.publicBaseUrl = storage.publicBaseUrl();
        Region region = Region.of(storage.region());
        StaticCredentialsProvider credentials = StaticCredentialsProvider.create(
                AwsBasicCredentials.create(storage.accessKey(), storage.secretKey()));
        S3Configuration configuration = S3Configuration.builder().pathStyleAccessEnabled(true).build();
        this.client = S3Client.builder()
                .endpointOverride(URI.create(storage.endpoint()))
                .region(region)
                .credentialsProvider(credentials)
                .serviceConfiguration(configuration)
                .build();
        this.presigner = S3Presigner.builder()
                .endpointOverride(URI.create(storage.presignEndpoint()))
                .region(region)
                .credentialsProvider(credentials)
                .serviceConfiguration(configuration)
                .build();
        try {
            createBucketIfMissing();
        } catch (SdkException e) {
            log.warn("File storage is not reachable yet, the bucket will be checked on the first upload: {}",
                    e.getMessage());
        }
    }

    private void createBucketIfMissing() {
        if (bucketReady) {
            return;
        }
        try {
            client.headBucket(request -> request.bucket(bucket));
        } catch (NoSuchBucketException e) {
            client.createBucket(request -> request.bucket(bucket));
            log.info("Created storage bucket {}", bucket);
        } catch (S3Exception e) {
            if (e.statusCode() != HttpStatus.FORBIDDEN.value()) {
                throw e;
            }
            log.warn("The storage key may not inspect bucket {}, assuming it exists", bucket);
        }
        bucketReady = true;
    }

    @Override
    public PresignedUpload presignUpload(String objectKey, String mimeType, long sizeBytes) {
        createBucketIfMissing();
        String url = presigner.presignPutObject(presign -> presign
                        .signatureDuration(UPLOAD_TTL)
                        .putObjectRequest(put -> put
                                .bucket(bucket)
                                .key(objectKey)
                                .contentType(mimeType)
                                .contentLength(sizeBytes)))
                .url()
                .toString();
        return new PresignedUpload(url, Instant.now().plus(UPLOAD_TTL));
    }

    @Override
    public String downloadUrl(String objectKey) {
        return downloadUrl(objectKey, null);
    }

    @Override
    public String downloadUrl(String objectKey, Instant version) {
        if (publicBaseUrl != null && !publicBaseUrl.isBlank()) {
            String url = publicBaseUrl.replaceAll("/+$", "") + "/" + objectKey;
            return version == null ? url : url + "?v=" + version.getEpochSecond();
        }
        return presigner.presignGetObject(presign -> presign
                        .signatureDuration(DOWNLOAD_TTL)
                        .getObjectRequest(get -> {
                            get.bucket(bucket).key(objectKey).responseCacheControl(IMMUTABLE_CACHE_CONTROL);
                            if (version != null) {
                                get.overrideConfiguration(config -> config
                                        .putRawQueryParameter("v", String.valueOf(version.getEpochSecond())));
                            }
                        }))
                .url()
                .toString();
    }

    @Override
    public String privateDownloadUrl(String objectKey, Duration validFor) {
        return presigner.presignGetObject(presign -> presign
                        .signatureDuration(validFor)
                        .getObjectRequest(get -> get.bucket(bucket).key(objectKey)))
                .url()
                .toString();
    }

    @Override
    public Optional<StoredObject> stat(String objectKey) {
        try {
            HeadObjectResponse head = client.headObject(request -> request.bucket(bucket).key(objectKey));
            return Optional.of(new StoredObject(head.contentLength(), head.contentType()));
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        }
    }

    @Override
    public void delete(String objectKey) {
        client.deleteObject(request -> request.bucket(bucket).key(objectKey));
    }

    @Override
    public void download(String objectKey, Path target) {
        client.getObject(request -> request.bucket(bucket).key(objectKey), target);
    }

    @Override
    public void upload(Path source, String objectKey, String mimeType) {
        client.putObject(request -> request.bucket(bucket).key(objectKey).contentType(mimeType)
                        .cacheControl(IMMUTABLE_CACHE_CONTROL),
                RequestBody.fromFile(source));
    }
}
