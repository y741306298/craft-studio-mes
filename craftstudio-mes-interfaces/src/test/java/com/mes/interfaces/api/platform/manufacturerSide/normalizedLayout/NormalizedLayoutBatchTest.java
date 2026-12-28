package com.mes.interfaces.api.platform.manufacturerSide.normalizedLayout;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.mes.application.command.typesetting.AppTypesettingService.AutoLayoutResult;
import com.mes.application.command.typesetting.NormalizedLayoutService;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor;
import com.mes.interfaces.api.test.CompbusGangingService;
import com.mes.interfaces.api.test.RemainderBoardGangingService;
import com.mes.interfaces.api.test.RemainderBoardGangingService.UploadResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class NormalizedLayoutBatchTest {
    private final NormalizedLayoutService layouts = mock(NormalizedLayoutService.class);
    private final TypesettingResultService results = mock(TypesettingResultService.class);
    private final RemainderBoardGangingService ganging = mock(RemainderBoardGangingService.class);
    private final CompbusGangingService compbus = mock(CompbusGangingService.class);
    private final StaticListableBeanFactory beans = new StaticListableBeanFactory();
    private final UploadResult empty = new UploadResult(null, List.of(), List.of());

    private final Logger logger = (Logger) LoggerFactory.getLogger(NormalizedLayoutBatch.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, Object> values = mock(ValueOperations.class);
    private NormalizedLayoutBatch batch;

    private void startBatch(long timeoutMs) {
        logs.list = new CopyOnWriteArrayList<>();
        logs.start();
        logger.addAppender(logs);
        beans.addBean("compbus", compbus);
        batch = newBatch("test", timeoutMs);
    }

    @SuppressWarnings("unchecked")
    private NormalizedLayoutBatch newBatch(String namespace, long timeoutMs) {
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
        when(redis.opsForValue()).thenReturn(values);
        var env = new MockEnvironment().withProperty("mes.normalized-layout.lock-namespace", namespace);
        var keys = new NormalizedLayoutLockKeys(env, mock(MongoDatabaseFactory.class), null);
        return new NormalizedLayoutBatch(layouts, results, ganging,
                beans.getBeanProvider(CompbusGangingService.class), redis, keys, timeoutMs);
    }

    @AfterEach
    void cleanup() {
        if (batch != null) {
            batch.shutdown();
        }
        logger.detachAppender(logs);
        logs.stop();
    }

    private List<String> messages(String part) {
        return logs.list.stream().map(ILoggingEvent::getFormattedMessage).filter(s -> s.contains(part)).toList();
    }

    private void waitForRuns(int count) {
        await().atMost(Duration.ofSeconds(5)).until(() -> messages("规范化排版批处理结束").size() == count);
    }

    @Test
    void scheduledRunIncludesOlderRemaindersIsolatesFactoriesAndSkipsDuplicateTicks() throws Exception {
        var scheduled = NormalizedLayoutBatch.class.getMethod("schedule").getAnnotation(Scheduled.class);
        assertEquals("0 * * * * *", scheduled.cron());
        startBatch(600_000);
        Date end = new Date(1_200_000);
        for (String key : List.of("mes:normalized-layout:test:batch:20", "mes:normalized-layout:test:orders:2")) {
            when(values.setIfAbsent(key, "1", Duration.ofMinutes(20))).thenReturn(true, false);
        }
        when(results.findPendingRemainderManufacturers()).thenReturn(List.of("first", "second"));
        when(ganging.gangUpBatch("first", end, compbus)).thenThrow(new IllegalStateException("failed"));
        when(ganging.gangUpBatch("second", end, compbus)).thenReturn(empty);
        batch.runBatch(end);
        waitForRuns(2);
        batch.runBatch(end);
        waitForRuns(4);
        verify(layouts).submitReadyOrders(null);
        verify(ganging).gangUpBatch("first", end, compbus);
        verify(ganging).gangUpBatch("second", end, compbus);
        assertThat(messages("acquired=true")).hasSize(2);
        assertThat(messages("acquired=false")).hasSize(2);
        assertThat(messages("批处理触发")).hasSize(2).last().asString()
                .doesNotContain("previousOrderMs=null", "previousGangingMs=null");
    }

    @Test
    void sharedRedisRunsBothTasksOncePerEnvironmentAndSlot() {
        startBatch(600_000);
        var replica = newBatch("test", 600_000);
        var local = newBatch("local", 600_000);
        var taken = ConcurrentHashMap.<String>newKeySet();
        when(values.setIfAbsent(anyString(), eq("1"), eq(Duration.ofMinutes(20))))
                .thenAnswer(call -> taken.add(call.getArgument(0)));
        try {
            Date cutoff = new Date(1_200_000);
            batch.runBatch(cutoff);
            replica.runBatch(cutoff);
            local.runBatch(cutoff);
            waitForRuns(6);
            assertThat(taken).containsExactlyInAnyOrder(
                    "mes:normalized-layout:test:batch:20", "mes:normalized-layout:test:orders:2",
                    "mes:normalized-layout:local:batch:20", "mes:normalized-layout:local:orders:2");
            verify(results, times(2)).findPendingRemainderManufacturers();
            verify(layouts, times(2)).submitReadyOrders(null);
        } finally {
            replica.shutdown();
            local.shutdown();
        }
    }

    @Test
    void consecutiveMinutesRunGangingButOnlyOneOrderScan() throws Exception {
        startBatch(600_000);
        when(values.setIfAbsent(anyString(), eq("1"), any(Duration.class))).thenReturn(true);
        batch.runBatch(new Date(0));
        waitForRuns(2);
        batch.runBatch(new Date(60_000));
        waitForRuns(3);
        verify(values).setIfAbsent("mes:normalized-layout:test:batch:1", "1", Duration.ofMinutes(20));
        verify(results, times(2)).findPendingRemainderManufacturers();
        verify(layouts).submitReadyOrders(null);
    }

    @Test
    void blockedOrderScanDoesNotDelayGangingOrRestartOnTimeout() throws Exception {
        startBatch(500);
        var release = new CountDownLatch(1);
        when(values.setIfAbsent(anyString(), eq("1"), any(Duration.class))).thenReturn(true);
        when(results.findPendingRemainderManufacturers()).thenReturn(List.of("factory"));
        when(ganging.gangUpBatch(eq("factory"), any(), eq(compbus))).thenReturn(empty);
        doAnswer(call -> {
            release.await();
            return null;
        }).when(layouts).submitReadyOrders(null);

        batch.runBatch(new Date(0));
        waitForRuns(1);
        await().atMost(Duration.ofSeconds(5)).until(() -> !messages("批处理超时，task=订单补扫").isEmpty());
        assertThat(messages("批处理超时，task=订单补扫")).singleElement().asString()
                .contains("thread=normalized-order-scan", "CountDownLatch.await");
        batch.runBatch(new Date(600_000));
        waitForRuns(2);
        verify(ganging, times(2)).gangUpBatch(eq("factory"), any(), eq(compbus));
        verify(layouts).submitReadyOrders(null);
        assertThat(messages("跳过订单补扫，上一轮仍在运行")).hasSize(1);
        release.countDown();
        waitForRuns(3);
    }

    @Test
    void timedOutGangingStaysReservedUntilWorkerExitsWhileOrdersContinue() throws Exception {
        startBatch(500);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(values.setIfAbsent(anyString(), eq("1"), any(Duration.class))).thenReturn(true);
        when(results.findPendingRemainderManufacturers()).thenReturn(List.of("factory"));
        when(ganging.gangUpBatch(eq("factory"), any(), eq(compbus))).thenAnswer(call -> {
            entered.countDown();
            release.await();
            return empty;
        });

        batch.runBatch(new Date(0));
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        waitForRuns(1);
        await().atMost(Duration.ofSeconds(5)).until(() -> !messages("批处理超时，task=残版拼版").isEmpty());
        batch.runBatch(new Date(600_000));
        waitForRuns(2);
        verify(layouts, times(2)).submitReadyOrders(null);
        verify(ganging).gangUpBatch(eq("factory"), any(), eq(compbus));
        verify(values, never()).setIfAbsent(eq("mes:normalized-layout:test:batch:10"), any(), any(Duration.class));
        assertThat(messages("跳过残版拼版，上一轮仍在运行")).hasSize(1);
        release.countDown();
        waitForRuns(3);
        batch.runBatch(new Date(1_200_000));
        waitForRuns(5);
        verify(ganging).gangUpBatch("factory", new Date(1_200_000), compbus);
        assertThat(messages("批处理超时，task=残版拼版")).hasSize(1);
    }

    @Test
    void redisFailureDoesNotBlockOtherJobOrNextSlot() {
        startBatch(600_000);
        when(values.setIfAbsent(anyString(), eq("1"), any(Duration.class))).thenReturn(true);
        when(values.setIfAbsent("mes:normalized-layout:test:batch:0", "1", Duration.ofMinutes(20)))
                .thenThrow(new IllegalStateException("redis unavailable"));
        batch.runBatch(new Date(0));
        waitForRuns(2);
        batch.runBatch(new Date(600_000));
        waitForRuns(4);
        verify(layouts, times(2)).submitReadyOrders(null);
        verify(results).findPendingRemainderManufacturers();
        assertThat(messages("批处理异常")).singleElement().asString()
                .contains("stage=获取 Redis 时段锁", "mes:normalized-layout:test:batch:0");
        assertThat(messages("未找到有待拼残版的工厂")).hasSize(1);
    }

    @Test
    void normalizedRoutesPassAuthenticatedFactoryAndConvertBeijingTime() throws Exception {
        beans.addBean("compbus", compbus);
        var mvc = MockMvcBuilders.standaloneSetup(new NormalizedLayoutController(
                layouts, ganging, beans.getBeanProvider(CompbusGangingService.class))).build();
        String base = "/api/manufacturerSide/normalizedLayout/";
        String auth = ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE;
        when(layouts.autoLayout("order", "factory")).thenReturn(new AutoLayoutResult("id", "factory", "job"));
        mvc.perform(post(base + "autoLayout").param("orderId","order").requestAttr(auth, "factory"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.graphicsTaskId").value("job"));
        Date start = Date.from(Instant.parse("2026-12-10T16:00:00Z"));
        Date end = Date.from(Instant.parse("2026-12-11T15:59:59Z"));
        when(ganging.gangUpEligible("factory", start, end, compbus)).thenReturn(empty);
        mvc.perform(post(base + "gangUpRemainderBoards").param("manufacturerMetaId", "factory")
                        .param("startTime", "2026-12-11 00:00:00").param("endTime", "2026-12-11 23:59:59")
                        .requestAttr(auth, "other"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(ganging);
        mvc.perform(post(base + "gangUpRemainderBoards").param("manufacturerMetaId", "factory")
                        .param("startTime", "2026-12-11 00:00:00").param("endTime", "2026-12-11 23:59:59")
                        .requestAttr(auth, "factory"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.formeTasks").isArray());
        verify(ganging).gangUpEligible("factory", start, end, compbus);
    }
}
