package com.example.zolieapi.job;

import com.example.zolieapi.service.DataExportService;
import com.example.zolieapi.service.MaintenanceService;
import com.example.zolieapi.service.MediaOptimizationService;
import com.example.zolieapi.service.MediaPosterService;
import com.example.zolieapi.service.ReelProcessingService;
import com.example.zolieapi.service.ScoreService;
import com.example.zolieapi.today.TodayFetcher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class ScheduledJobs {

    private static final int MAX_REELS_PER_RUN = 2;
    private static final int MAX_POSTERS_PER_RUN = 3;
    private static final int MAX_OPTIMIZATIONS_PER_RUN = 2;

    private final MaintenanceService maintenanceService;
    private final ReelProcessingService reelProcessingService;
    private final MediaPosterService mediaPosterService;
    private final MediaOptimizationService mediaOptimizationService;
    private final DataExportService dataExportService;
    private final ScoreService scoreService;
    private final TodayFetcher todayFetcher;

    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT1M")
    public void expireStories() {
        run("expire stories", maintenanceService::expireStories);
    }

    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT30S")
    public void sendCountdownReminders() {
        run("countdown reminders", maintenanceService::sendCountdownReminders);
    }

    @Scheduled(fixedDelayString = "PT10S", initialDelayString = "PT10S")
    public void processReels() {
        run("reel processing", () -> {
            int processed = 0;
            while (processed < MAX_REELS_PER_RUN && reelProcessingService.processNext()) {
                processed++;
            }
        });
    }

    @Scheduled(fixedDelayString = "PT10S", initialDelayString = "PT12S")
    public void optimizeVideos() {
        run("video optimisation", () -> {
            int processed = 0;
            while (processed < MAX_OPTIMIZATIONS_PER_RUN && mediaOptimizationService.processNext()) {
                processed++;
            }
        });
    }

    @Scheduled(fixedDelayString = "PT10S", initialDelayString = "PT15S")
    public void generatePosters() {
        run("video posters", () -> {
            int processed = 0;
            while (processed < MAX_POSTERS_PER_RUN && mediaPosterService.processNext()) {
                processed++;
            }
        });
    }

    @Scheduled(cron = "0 15 8,16 * * *", zone = "Asia/Phnom_Penh")
    public void fetchExchangeRates() {
        run("exchange rates", todayFetcher::fetchExchange);
    }

    @Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT10S")
    public void fetchExchangeRatesIfMissing() {
        run("exchange rates (first load)", () -> {
            if (!todayFetcher.hasExchange()) {
                todayFetcher.fetchExchange();
            }
        });
    }

    @Scheduled(fixedDelayString = "PT30M", initialDelayString = "PT30S")
    public void fetchWeather() {
        run("weather", todayFetcher::fetchWeather);
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT45S")
    public void fetchAirQuality() {
        run("air quality", todayFetcher::fetchAir);
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT20S")
    public void fetchGold() {
        run("gold price", todayFetcher::fetchGold);
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1M")
    public void fetchDisasterAlerts() {
        run("disaster alerts", todayFetcher::fetchAlerts);
    }

    @Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT2M")
    public void cleanStorage() {
        run("storage cleanup", maintenanceService::cleanStorage);
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
    public void removeAbandonedUploads() {
        run("abandoned uploads", maintenanceService::removeAbandonedUploads);
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT3M")
    public void liftEndedSuspensions() {
        run("suspension end", maintenanceService::liftEndedSuspensions);
    }

    @Scheduled(fixedDelayString = "P1D", initialDelayString = "PT10M")
    public void purgeIdempotencyKeys() {
        run("idempotency purge", maintenanceService::purgeIdempotencyKeys);
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT7M")
    public void completeAccountDeletions() {
        run("account deletions", maintenanceService::completeAccountDeletions);
    }

    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT45S")
    public void sendEventReminders() {
        run("event reminders", maintenanceService::sendEventReminders);
    }

    @Scheduled(fixedDelayString = "PT2M", initialDelayString = "PT1M")
    public void processDataExports() {
        run("data exports", dataExportService::processQueued);
    }

    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT20S")
    public void refreshScores() {
        run("discovery scores", scoreService::refresh);
    }

    private void run(String name, Runnable job) {
        try {
            job.run();
        } catch (RuntimeException e) {
            log.error("Scheduled job failed: {}", name, e);
        }
    }
}
