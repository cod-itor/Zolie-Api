package com.example.zolieapi.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "zolie")
public record ZolieProperties(Auth auth, Firebase firebase, Storage storage, Cors cors, Email email) {

    public record Cors(List<String> allowedOrigins) {

        public List<String> origins() {
            return allowedOrigins == null ? List.of() : allowedOrigins.stream().filter(origin -> !origin.isBlank()).toList();
        }
    }

    public record Auth(boolean devTokensEnabled) {
    }

    public record Firebase(String credentialsPath, String webApiKey) {

        public boolean isConfigured() {
            return credentialsPath != null && !credentialsPath.isBlank();
        }
    }

    public record Storage(String endpoint, String publicEndpoint, String region, String bucket, String accessKey,
                          String secretKey, String publicBaseUrl) {

        public boolean isConfigured() {
            return endpoint != null && !endpoint.isBlank();
        }

        public String presignEndpoint() {
            return publicEndpoint == null || publicEndpoint.isBlank() ? endpoint : publicEndpoint;
        }
    }

    public record Email(String resendApiKey, String from, String logoUrl, String webUrl) {

        public boolean isConfigured() {
            return resendApiKey != null && !resendApiKey.isBlank();
        }
    }
}
