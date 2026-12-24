package com.example.zolieapi.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on the background jobs (fetchers, video processing, cleanup). Tests switch it off with
 * {@code zolie.scheduling.enabled=false}, so no job calls live services or changes data mid-test;
 * tests call the services directly instead.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "zolie.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
