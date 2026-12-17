package com.example.zolieapi.dto.response;

import java.util.List;

public record BulkFollowResponse(
        List<BulkFollowItemResponse> results,
        int following,
        int requested
) {
}
