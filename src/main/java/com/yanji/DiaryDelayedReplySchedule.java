package com.yanji;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "app.diary", name = "delayed-reply-enabled", havingValue = "true", matchIfMissing = true)
class DiaryDelayedReplySchedule {
    private static final Logger LOG = LoggerFactory.getLogger(DiaryDelayedReplySchedule.class);
    private final DiaryDelayedReplyService delayedReplies;

    DiaryDelayedReplySchedule(DiaryDelayedReplyService delayedReplies) {
        this.delayedReplies = delayedReplies;
    }

    @Scheduled(initialDelay = 12_000, fixedDelay = 60_000)
    public void tick() {
        for (var item : delayedReplies.due()) {
            try {
                delayedReplies.deliver(item);
            } catch (RuntimeException failure) {
                LOG.warn("Will retry delayed diary reply: {}", failure.getClass().getSimpleName());
            }
        }
    }
}
