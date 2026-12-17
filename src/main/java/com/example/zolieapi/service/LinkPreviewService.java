package com.example.zolieapi.service;

import java.util.Optional;

public interface LinkPreviewService {

    Optional<String> firstUrl(String text);

    Optional<LinkPreview> fetch(String url);

    record LinkPreview(String url, String title, String description, String imageUrl) {
    }
}
