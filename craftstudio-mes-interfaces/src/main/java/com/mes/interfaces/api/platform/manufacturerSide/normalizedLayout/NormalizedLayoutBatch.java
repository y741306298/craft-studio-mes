package com.mes.interfaces.api.platform.manufacturerSide.normalizedLayout;

import com.mes.application.command.typesetting.NormalizedLayoutService;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.interfaces.api.test.CompbusGangingService;
import com.mes.interfaces.api.test.RemainderBoardGangingService;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Date;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Component
@RequiredArgsConstructor
public class NormalizedLayoutBatch {
    private final NormalizedLayoutService layouts;
    private final TypesettingResultService results;
    private final RemainderBoardGangingService ganging;
    private final ObjectProvider<CompbusGangingService> compbus;
    private final RedisTemplate<String, Object> redis;
    private final AtomicBoolean running = new AtomicBoolean();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("normalized-layout-batch").factory());

    @Scheduled(cron = "0 */10 * * * *", zone = "Asia/Shanghai")
    public void schedule() {
        // Python 和 OSS 调用可能耗时，不能阻塞图形队列调度和心跳。
        if (running.compareAndSet(false, true)) {
            worker.execute(() -> {
                try {
                    runBatch(new Date());
                } catch (RuntimeException ex) {
                    log.error("规范化排版批处理异常", ex);
                } finally {
                    running.set(false);
                }
            });
        }
    }

    void runBatch(Date cutoff) {
        // 同一十分钟时段由一个实例执行。下轮仍扫描全部积压，避免跨时段的残版丢失。
        long slot = cutoff.getTime() / Duration.ofMinutes(10).toMillis();
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(
                "mes:normalized-layout:batch:" + slot, "1", Duration.ofMinutes(20)))) {
            return;
        }
        try {
            layouts.submitReadyOrders(null);
        } catch (RuntimeException ex) {
            log.error("补扫规范化排版任务失败，继续处理待拼残版", ex);
        }
        CompbusGangingService service = compbus.getIfAvailable();
        if (service == null) {
            log.warn("未配置 mes.compbus.python，跳过残版自动拼版");
            return;
        }
        for (String factory : results.findPendingRemainderManufacturers()) {
            try {
                var result = ganging.gangUpEligible(factory, new Date(0), cutoff, service);
                log.info("残版批处理完成，manufacturerMetaId={}, formeTasks={}, manifest={}",
                        factory, result.formeTasks().size(), result.manifestUrl());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException ex) {
                log.error("工厂残版自动拼版失败，manufacturerMetaId={}", factory, ex);
            }
        }
    }

    @PreDestroy
    public void shutdown() {
        worker.shutdownNow();
    }
}
