package com.example.zolieapi.common;

import com.example.zolieapi.model.enums.MessageType;
import lombok.experimental.UtilityClass;

@UtilityClass
public class MessagePreviews {

    private static final String VIDEO = "🎥 Video";
    private static final String VOICE = "🎤 Voice message";

    public String describe(MessageType type, Integer durationMs) {
        return switch (type) {
            case VIDEO -> VIDEO;
            case VOICE -> durationMs == null || durationMs <= 0 ? VOICE : VOICE + " (" + clock(durationMs) + ")";
            default -> null;
        };
    }

    public String clock(int durationMs) {
        int seconds = Math.round(durationMs / 1000f);
        return (seconds / 60) + ":" + "%02d".formatted(seconds % 60);
    }
}
