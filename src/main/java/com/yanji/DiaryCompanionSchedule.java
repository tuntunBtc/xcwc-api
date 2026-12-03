package com.yanji;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "app.diary", name = "companion-enabled", havingValue = "true")
class DiaryCompanionSchedule {
    private static final Logger LOG = LoggerFactory.getLogger(DiaryCompanionSchedule.class);
    private final DiaryCompanionService companions;

    DiaryCompanionSchedule(DiaryCompanionService companions) {
        this.companions = companions;
    }

    @Scheduled(initialDelay = 10_000, fixedDelay = 60_000)
    public void tick() {
        try {
            companions.discover();
        } catch (RuntimeException failure) {
            LOG.warn("Will retry diary companion enrollment: {}", failure.getClass().getSimpleName());
        }
        for (DiaryBook book : companions.due()) {
            try {
                companions.deliver(book);
            } catch (RuntimeException failure) {
                LOG.warn("Will retry diary companion delivery: {}", failure.getClass().getSimpleName());
                companions.retryLater(book);
            }
        }
    }
}
