package com.yanji;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix="app.diary",name="daily-generation-enabled",havingValue="true",matchIfMissing=true)
class DiaryPlanSchedule {
    private static final Logger LOG=LoggerFactory.getLogger(DiaryPlanSchedule.class);
    private final DiaryPlanService plans;
    DiaryPlanSchedule(DiaryPlanService plans) { this.plans=plans; }

    @Scheduled(initialDelay=20_000,fixedDelay=60_000)
    public void deliverDue() {
        for (String id : plans.due()) {
            try { plans.deliver(id); }
            catch (RuntimeException ex) { LOG.warn("Diary reminder delivery will retry: {}",ex.getClass().getSimpleName()); }
        }
    }
}
