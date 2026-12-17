package com.example.zolieapi.dto.response;

import java.util.List;

public record HiddenWordsResponse(
        List<String> words,
        boolean hideOffensive
) {
}
