package com.mes.application.command.typesetting;

import com.mes.application.command.api.AlgorithmCoreApiService;
import com.mes.application.command.api.resp.FormeGenerationResponse;
import com.mes.application.command.graphics.ImgUtilClient;
import com.mes.application.command.graphics.RemoteGraphics;
import com.mes.application.command.typesetting.layout.FormeLayoutBuildResult;
import com.mes.application.command.typesetting.layout.TypesettingLayoutModeBuildService;
import com.mes.application.command.typesetting.strategy.MirrorFormeStrategy;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingStatus;
import com.mes.domain.manufacturer.typesetting.service.TypesettingService;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.piliofpala.craftstudio.shared.infra.cloud.platforms.alicloud.AliCloudAuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TypesettingConfirmationCallbackTest {
    private final AppTypesettingService service = new AppTypesettingService();
    private final TypesettingService layouts = mock(TypesettingService.class);
    private final TypesettingInfo info = new TypesettingInfo();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
        ValueOperations<String, Object> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), any(), anyLong(), eq(TimeUnit.MINUTES))).thenReturn(true);
        ReflectionTestUtils.setField(service, "redisTemplate", redis);
        ReflectionTestUtils.setField(service, "domainTypesettingService", layouts);

        info.setId("plate");
        info.setStatus(TypesettingStatus.CONFIRM_IN_PROGRESS.getCode());
        info.setConfirmationPreviousStatus(TypesettingStatus.CONFIRMING.getCode());
        info.setConfirmationWorkflowId("current");
        when(layouts.findById("plate")).thenReturn(info);
    }

    @Test
    void algorithmFailureRestoresTheCurrentAttempt() {
        service.handleGenerateFormeCallback(failedCallback("plate#current"));
        verify(layouts).restoreConfirmation(info, "current", "算法生成失败");
        verify(layouts, never()).updateTypesetting(any());
    }

    @Test
    void anOldCallbackCannotRestoreANewerAttempt() {
        service.handleGenerateFormeCallback(failedCallback("plate#previous"));
        service.handleGenerateFormeCallback(failedCallback("plate"));
        verify(layouts, never()).restoreConfirmation(any(), any(), any());
        verify(layouts, never()).updateTypesetting(any());
    }

    @Test
    void aWorkerValidationFailureRestoresItsAdmissionReservation() {
        RemoteGraphics.enter(mock(ImgUtilClient.class), "current");
        try {
            assertFalse(service.confirmLayout(info).isSuccess());
        } finally {
            RemoteGraphics.exit();
        }
        verify(layouts).restoreConfirmation(eq(info), eq("current"), contains("nestedSvg"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void mirrorPreparationFailureRestoresTheFrontBeforeItHasBeenSubmitted() {
        info.setLayoutMode(TypesettingLayoutMode.LARGE_VISION_LAYOUT.getCode());
        var element = new TypesettingElement();
        element.setWidth(BigDecimal.TEN);
        element.setHeight(BigDecimal.TEN);
        element.setNestedSvg("test.svg");
        info.setElement(element);

        var builder = mock(TypesettingLayoutModeBuildService.class);
        when(builder.build(any())).thenReturn(new FormeLayoutBuildResult());
        var builders = (Map<TypesettingLayoutMode, TypesettingLayoutModeBuildService>)
                ReflectionTestUtils.getField(service, "layoutModeBuildServiceMap");
        builders.put(TypesettingLayoutMode.LARGE_VISION_LAYOUT, builder);
        var mirror = mock(MirrorFormeStrategy.class);
        when(mirror.supports(info)).thenReturn(true);
        when(mirror.buildMirrorTypesettingInfo(info)).thenThrow(new IllegalStateException("反面图形准备失败"));
        ReflectionTestUtils.setField(service, "mirrorFormeStrategies", List.of(mirror));
        ReflectionTestUtils.setField(service, "aliCloudAuthService", mock(AliCloudAuthService.class));
        var algorithm = mock(AlgorithmCoreApiService.class);
        ReflectionTestUtils.setField(service, "algorithmCoreApiService", algorithm);

        RemoteGraphics.enter(mock(ImgUtilClient.class), "current");
        try {
            assertFalse(service.confirmLayout(info).isSuccess());
        } finally {
            RemoteGraphics.exit();
        }
        verifyNoInteractions(algorithm);
        verify(layouts).restoreConfirmation(eq(info), eq("current"), contains("反面图形准备失败"));
    }

    private FormeGenerationResponse failedCallback(String id) {
        FormeGenerationResponse response = new FormeGenerationResponse();
        response.setId(id);
        response.setStatus("error");
        response.setError("算法生成失败");
        return response;
    }
}
