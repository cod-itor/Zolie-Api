package com.example.zolieapi.service.event;

import java.util.UUID;

public record ContentStatsEvent(String targetType, UUID id) {

    public static final String POST = "post";
    public static final String REEL = "reel";
}
