package com.mes.interfaces.api.platform.manufacturerSide.normalizedLayout;

import com.mes.application.command.typesetting.NormalizedLayoutService;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.interfaces.api.test.CompbusGangingService;
import com.mes.interfaces.api.test.RemainderBoardGangingService;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Arrays;
import java.util.Date;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

@Slf4j
@Component
public class NormalizedLayoutBatch {
    private static final long SLOT_MS = Duration.ofMinutes(1).toMillis();
    private static final int ORDER_INTERVAL_MINUTES = 10;
    private static final Duration LOCK_TTL = Duration.ofMinutes(20);
    private final NormalizedLayoutService layouts;
    private final TypesettingResultService results;
    private final RemainderBoardGangingService ganging;
    private final ObjectProvider<CompbusGangingService> compbus;
    private final RedisTemplate<String, Object> redis;
    private final long timeoutMs;
    private final ScheduledThreadPoolExecutor watchdog = new ScheduledThreadPoolExecutor(1,
            Thread.ofPlatform().name("normalized-layout-watchdog").factory());
    private final Job orders = new Job("订单补扫", "normalized-order-scan", "mes:normalized-layout:orders:");
    // 残版沿用原时段锁，避免新旧版本同时拼版。
    private final Job remainders = new Job("残版拼版", "normalized-layout-batch", "mes:normalized-layout:batch:");

    public NormalizedLayoutBatch(NormalizedLayoutService layouts, TypesettingResultService results,
                                 RemainderBoardGangingService ganging, ObjectProvider<CompbusGangingService> compbus,
                                 RedisTemplate<String, Object> redis,
                                 @Value("${mes.normalized-layout.batch-timeout-ms:600000}") long timeoutMs) {
        if (timeoutMs <= 0) {
            throw new IllegalArgumentException("mes.normalized-layout.batch-timeout-ms 必须大于 0");
        }
        this.layouts = layouts;
        this.results = results;
        this.ganging = ganging;
        this.compbus = compbus;
        this.redis = redis;
        this.timeoutMs = timeoutMs;
        watchdog.setRemoveOnCancelPolicy(true);
    }

    @Scheduled(cron = "0 * * * * *", zone = "Asia/Shanghai")
    public void schedule() {
        runBatch(new Date());
    }

    void runBatch(Date cutoff) {
        long slot = cutoff.getTime() / SLOT_MS;
        log.info("规范化排版批处理触发，slot={}, cutoff={}, previousOrderMs={}, previousGangingMs={}",
                slot, cutoff.toInstant(), orders.lastDurationMs, remainders.lastDurationMs);
        // 调度线程只投递任务，两条线程独立获取 Redis 锁，互不等待。
        if (slot % ORDER_INTERVAL_MINUTES == 0) {
            orders.start(slot / ORDER_INTERVAL_MINUTES, () -> layouts.submitReadyOrders(null));
        }
        remainders.start(slot, () -> gangRemainders(cutoff));
    }

    private void gangRemainders(Date cutoff) {
        CompbusGangingService service = compbus.getIfAvailable();
        if (service == null) {
            log.warn("未配置 mes.compbus.python，跳过残版自动拼版");
            return;
        }
        var factories = results.findPendingRemainderManufacturers();
        if (factories.isEmpty()) {
            log.info("跳过残版自动拼版，未找到有待拼残版的工厂，cutoff={}", cutoff.toInstant());
            return;
        }
        log.info("残版批处理开始，factories={}, cutoff={}", factories.size(), cutoff.toInstant());
        for (String factory : factories) {
            try {
                var result = ganging.gangUpBatch(factory, cutoff, service);
                log.info("残版批处理完成，manufacturerMetaId={}, formeTasks={}, manifest={}",
                        factory, result.formeTasks().size(), result.manifestUrl());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                log.warn("残版批处理被中断，停止本轮拼版，manufacturerMetaId={}", factory);
                return;
            } catch (RuntimeException ex) {
                log.error("工厂残版自动拼版失败，manufacturerMetaId={}", factory, ex);
            }
        }
    }

    private record Run(long slot, long startedNanos) {
        long elapsedMs() {
            return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
        }
    }

    private final class Job {
        private final String name;
        private final String lockPrefix;
        private final ExecutorService worker;
        private final AtomicReference<Run> running = new AtomicReference<>();
        private volatile Long lastDurationMs;

        Job(String name, String threadName, String lockPrefix) {
            this.name = name;
            this.lockPrefix = lockPrefix;
            worker = Executors.newSingleThreadExecutor(Thread.ofPlatform().name(threadName).factory());
        }

        void start(long slot, Runnable action) {
            Run run = new Run(slot, System.nanoTime());
            Run previous = running.compareAndExchange(null, run);
            if (previous != null) {
                log.warn("跳过{}，上一轮仍在运行，slot={}, runningSlot={}, elapsedMs={}",
                        name, slot, previous.slot(), previous.elapsedMs());
                return;
            }
            try {
                worker.execute(() -> execute(run, action));
            } catch (RejectedExecutionException ex) {
                running.compareAndSet(run, null);
                log.error("跳过{}，工作线程拒绝任务，slot={}", name, slot, ex);
            }
        }

        private void execute(Run run, Runnable action) {
            String key = lockPrefix + run.slot();
            Thread thread = Thread.currentThread();
            String stage = "启动超时监控";
            try {
                var alarm = watchdog.schedule(() -> warnIfRunning(run, thread), timeoutMs, TimeUnit.MILLISECONDS);
                try {
                    stage = "获取 Redis 时段锁";
                    boolean acquired = Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, "1", LOCK_TTL));
                    if (!acquired) {
                        log.info("跳过{}，未获得 Redis 时段锁，key={}, acquired=false", name, key);
                        return;
                    }
                    log.info("{}获得 Redis 时段锁，key={}, acquired=true", name, key);
                    stage = "执行任务";
                    action.run();
                } finally {
                    alarm.cancel(false);
                }
            } catch (RuntimeException ex) {
                log.error("规范化排版批处理异常，task={}, stage={}, key={}", name, stage, key, ex);
            } finally {
                long elapsed = run.elapsedMs();
                lastDurationMs = elapsed;
                running.set(null);
                log.info("规范化排版批处理结束，task={}, slot={}, elapsedMs={}", name, run.slot(), elapsed);
            }
        }

        private void warnIfRunning(Run run, Thread thread) {
            // 只采集现场。即使任务已超时，也必须由原工作线程退出后才能开始下一轮。
            var stack = thread.getStackTrace();
            if (running.get() == run) {
                log.warn("规范化排版批处理超时，task={}, slot={}, elapsedMs={}, timeoutMs={}, thread={}, state={}\n\tat {}",
                        name, run.slot(), run.elapsedMs(), timeoutMs, thread.getName(), thread.getState(),
                        Arrays.stream(stack).map(StackTraceElement::toString).collect(Collectors.joining("\n\tat ")));
            }
        }
    }

    @PreDestroy
    public void shutdown() {
        orders.worker.shutdownNow();
        remainders.worker.shutdownNow();
        watchdog.shutdownNow();
    }
}
