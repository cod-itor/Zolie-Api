package com.example.zolieapi.dto.response;

import java.util.List;
import java.util.UUID;

public record PollEventResponse(
        String type,
        UUID postId,
        long totalVotes,
        List<Option> options
) {

    public record Option(UUID id, long voteCount, int percent) {
    }
}
