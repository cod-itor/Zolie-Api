package com.example.zolieapi.service.impl;

import com.example.zolieapi.repository.ScoreRepository;
import com.example.zolieapi.service.ScoreService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class ScoreServiceImpl implements ScoreService {

    private final ScoreRepository scoreRepository;

    @Override
    @Transactional
    public void refresh() {
        if (!scoreRepository.tryLock()) {
            return;
        }
        long started = System.currentTimeMillis();
        scoreRepository.allowLongStatement();
        int posts = scoreRepository.refreshPostScores();
        int stalePosts = scoreRepository.removeStalePostScores();
        int reels = scoreRepository.refreshReelScores();
        int staleReels = scoreRepository.removeStaleReelScores();
        log.debug("Scores refreshed: {} posts ({} removed), {} reels ({} removed) in {} ms",
                posts, stalePosts, reels, staleReels, System.currentTimeMillis() - started);
    }
}
