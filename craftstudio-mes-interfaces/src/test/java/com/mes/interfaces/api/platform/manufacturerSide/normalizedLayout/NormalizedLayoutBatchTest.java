package com.mes.interfaces.api.platform.manufacturerSide.normalizedLayout;

import com.mes.application.command.typesetting.AppTypesettingService.AutoLayoutResult;
import com.mes.application.command.typesetting.NormalizedLayoutService;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor;
import com.mes.interfaces.api.test.CompbusGangingService;
import com.mes.interfaces.api.test.RemainderBoardGangingService;
import com.mes.interfaces.api.test.RemainderBoardGangingService.UploadResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    @Test
    @SuppressWarnings("unchecked")
    void scheduledRunIncludesOlderRemaindersIsolatesFactoriesAndSkipsDuplicateTicks() throws Exception {
        var scheduled = NormalizedLayoutBatch.class.getMethod("schedule").getAnnotation(Scheduled.class);
        assertEquals("0 */10 * * * *", scheduled.cron());
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
        ValueOperations<String, Object> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), eq("1"), any(Duration.class))).thenReturn(true, false);
        beans.addBean("compbus", compbus);
        var batch = new NormalizedLayoutBatch(layouts, results, ganging,
                beans.getBeanProvider(CompbusGangingService.class), redis);
        Date end = new Date();
        when(results.findPendingRemainderManufacturers()).thenReturn(List.of("first", "second"));
        when(ganging.gangUpEligible("first", new Date(0), end, compbus)).thenThrow(new IllegalStateException("failed"));
        when(ganging.gangUpEligible("second", new Date(0), end, compbus)).thenReturn(empty);
        batch.runBatch(end);
        batch.runBatch(end);
        verify(layouts).submitReadyOrders(null);
        verify(ganging).gangUpEligible("first", new Date(0), end, compbus);
        verify(ganging).gangUpEligible("second", new Date(0), end, compbus);
        batch.shutdown();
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
