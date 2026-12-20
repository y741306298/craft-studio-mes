package com.mes.application.command.typesetting;

import com.alibaba.fastjson2.JSON;
import com.mes.application.command.api.AlgorithmCoreApiService;
import com.mes.application.command.graphics.GraphicsWorkflowService;
import com.mes.application.command.typesetting.service.MarkedNestingElementService;
import com.mes.application.command.typesetting.strategy.NestingManifestStrategy;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.service.TypesettingService;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import com.mes.domain.shared.graphics.GraphicsWorkflow;
import com.piliofpala.craftstudio.shared.infra.cloud.platforms.alicloud.AliCloudAuthService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;

class ReservedLayoutTest {
    @ParameterizedTest
    @ValueSource(strings = {"TO_LAYOUT", "RESULT_TO_LAYOUT"})
    @SuppressWarnings("unchecked")
    void reservesAtAdmissionAndUsesSameRecordToSubmitWithoutReservingAgain(String kind) {
        var app = new AppTypesettingService();
        var pieces = mock(ProductionPieceService.class);
        var layouts = mock(TypesettingService.class);
        var workflows = mock(GraphicsWorkflowService.class);
        var algorithms = mock(AlgorithmCoreApiService.class);
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class, RETURNS_DEEP_STUBS);
        when(redis.opsForValue().setIfAbsent(anyString(), any(), anyLong(), eq(TimeUnit.MINUTES))).thenReturn(true);
        setField(app, "redisTemplate", redis);
        setField(app, "productionPieceService", pieces);
        setField(app, "domainTypesettingService", layouts);
        setField(app, "graphicsWorkflowService", workflows);
        setField(app, "algorithmCoreApiService", algorithms);
        setField(app, "markedNestingElementService", mock(MarkedNestingElementService.class));
        setField(app, "nestingManifestStrategy", mock(NestingManifestStrategy.class));
        setField(app, "aliCloudAuthService", mock(AliCloudAuthService.class));
        setField(app, "generateNestedFilesCallbackUrl", "https://callback.test/layout");

        String payload = """
                {"manufacturerMetaId":"factory","layoutMode":"shaped_cutting_plt_qr_circle",
                 "typesettingCells":[{"sourceType":"PRODUCTION_PIECE","sourceId":"piece","quantity":2}]}
                """;
        var job = new GraphicsWorkflow("job", "factory", kind, "batch", "PREPARING", payload,
                null, null, new Date(), new Date(), null, "LAYOUT-A", false);
        var piece = JSON.parseObject("""
                {"id":"piece","manufacturerId":"factory","productionPieceId":"PP1","quantity":2,
                 "materialConfig":{"materialId":"m","materialSnapshot":{"name":"paper"}},
                 "routeSvg":"a.svg","templateCode":"a.png","width":50,"height":100,
                 "procedureFlow":{"nodes":[{"nodeId":"NODE_TYPESETTING","nodeName":"待排版","pieceQuantity":2},
                     {"nodeId":"NODE_TYPESETTING_IN_PROGRESS","nodeName":"排版中","pieceQuantity":0}]}}
                """, ProductionPiece.class);
        when(pieces.findById("piece")).thenReturn(piece);
        app.reserveLayout(job);
        verify(pieces).reserveLayoutPieces("job", Map.of("piece", 2));
        var saved = ArgumentCaptor.forClass(TypesettingInfo.class);
        verify(layouts).addTypesetting(saved.capture());
        TypesettingInfo info = saved.getValue();
        assertEquals("layout_processing", info.getStatus());
        assertEquals(kind.equals("RESULT_TO_LAYOUT"), info instanceof TypesettingResultInfo);
        assertEquals(2, info.getTypesettingCells().getFirst().getQuantity());
        verifyNoInteractions(algorithms);

        info.setId("record");
        when(layouts.findByExactTypesettingIdFromPrimary("LAYOUT-A")).thenReturn(List.of(info));
        piece.getProcedureFlow().getNodes().getFirst().setPieceQuantity(0);
        piece.getProcedureFlow().getNodes().getLast().setPieceQuantity(2);
        piece.setLayoutReservations(Map.of("job", 2));
        var result = app.executeReservedLayout(job);
        assertTrue(result.isSuccess(), result.getMessage());
        assertEquals("SUBMITTED", result.getStatus());
        assertEquals("LAYOUT-A", result.getLayoutId());
        assertEquals("in_progress", info.getStatus());
        verify(pieces, times(1)).reserveLayoutPieces(any(), any());
        verify(pieces, never()).reservePendingTypesettingQuantities(any());
        var order = inOrder(workflows, layouts, algorithms);
        order.verify(workflows).beginLayoutSubmission("job");
        order.verify(layouts).updateTypesetting(same(info));
        order.verify(algorithms).generateNestedFilesAsync(any());
    }
}
