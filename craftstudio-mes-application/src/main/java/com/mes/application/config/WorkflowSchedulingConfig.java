package com.mes.application.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** 专用调度器只供显式指定名称的任务使用，其他定时任务继续使用 Boot 默认调度器。 */
@Configuration(proxyBeanMethods = false)
public class WorkflowSchedulingConfig {
    @Bean(defaultCandidate = false)
    ThreadPoolTaskScheduler graphicsDispatchScheduler() {
        return singleThreadScheduler("mes-graphics-dispatch-");
    }

    @Bean(defaultCandidate = false)
    ThreadPoolTaskScheduler preOrderLabelScheduler() {
        // 同一实例的预打单批次串行执行，跨实例仍由原有的 Redis 任务锁保护。
        return singleThreadScheduler("mes-preorder-label-");
    }

    @Bean(defaultCandidate = false)
    ThreadPoolTaskScheduler layoutRecoveryScheduler() {
        return singleThreadScheduler("mes-layout-review-");
    }

    private static ThreadPoolTaskScheduler singleThreadScheduler(String prefix) {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix(prefix);
        return scheduler;
    }
}
