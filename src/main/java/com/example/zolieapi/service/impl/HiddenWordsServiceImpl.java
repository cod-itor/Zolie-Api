package com.example.zolieapi.service.impl;

import com.example.zolieapi.common.OffensiveWords;
import com.example.zolieapi.common.Texts;
import com.example.zolieapi.common.WordFilter;
import com.example.zolieapi.dto.request.HiddenWordsRequest;
import com.example.zolieapi.dto.response.HiddenWordsResponse;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.repository.HiddenWordRepository;
import com.example.zolieapi.service.HiddenWordsService;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class HiddenWordsServiceImpl implements HiddenWordsService {

    private static final int MAX_WORDS = 100;
    private static final int MAX_WORD = 50;

    private final HiddenWordRepository hiddenWordRepository;

    @Override
    @Transactional(readOnly = true)
    public HiddenWordsResponse get(UUID userId) {
        return new HiddenWordsResponse(hiddenWordRepository.findWords(userId),
                hiddenWordRepository.hidesOffensiveWords(userId));
    }

    @Override
    @Transactional
    public HiddenWordsResponse update(UUID userId, HiddenWordsRequest request) {
        if (request.words() != null) {
            Set<String> words = new LinkedHashSet<>();
            for (String word : request.words()) {
                String normalized = WordFilter.normalize(Texts.clean(word, MAX_WORD, "word"));
                if (normalized != null) {
                    words.add(normalized);
                }
            }
            if (words.size() > MAX_WORDS) {
                throw ApiException.rule("You can hide up to " + MAX_WORDS + " words.");
            }
            hiddenWordRepository.deleteAllOf(userId);
            words.forEach(word -> hiddenWordRepository.insert(userId, word));
        }
        if (request.hideOffensive() != null) {
            hiddenWordRepository.setHideOffensiveWords(userId, request.hideOffensive());
        }
        return get(userId);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isHiddenFor(UUID ownerId, String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        List<String> words = hiddenWordRepository.findWords(ownerId);
        if (WordFilter.containsAny(text, words)) {
            return true;
        }
        return hiddenWordRepository.hidesOffensiveWords(ownerId) && WordFilter.containsAny(text, OffensiveWords.WORDS);
    }
}
