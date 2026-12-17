package com.example.zolieapi.common;

import java.util.UUID;

public record RankedItem(UUID id, UUID authorId, Cursor position) {
}
