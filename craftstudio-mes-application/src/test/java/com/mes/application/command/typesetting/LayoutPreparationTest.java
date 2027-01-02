package com.mes.application.command.typesetting;

import com.alibaba.fastjson2.JSON;
import com.mes.application.command.api.AlgorithmCoreApiService;
import com.mes.application.command.api.req.NestingRequest;
import com.mes.application.command.graphics.GraphicsWorkflowService;
import com.mes.application.command.typesetting.service.MarkedNestingElementService;
import com.mes.application.command.typesetting.strategy.NestingManifestStrategy;
import com.mes.application.dto.req.typesetting.LayoutConfirmRequest;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingStatus;
import com.mes.domain.manufacturer.typesetting.service.TypesettingService;
import com.mes.domain.shared.graphics.GraphicsWorkflow;
import com.piliofpala.craftstudio.shared.infra.cloud.platforms.alicloud.AliCloudAuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.*;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;

@SuppressWarnings("unchecked")
class LayoutPreparationTest {
    private static final String KEY = "typesetting:pieces:v1:factory:task";
    private final AppTypesettingService app = new AppTypesettingService();
    private final RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
    private final ValueOperations<String, Object> values = mock(ValueOperations.class);
    private final ProductionPieceService pieces = mock(ProductionPieceService.class);
    private final TypesettingService layouts = mock(TypesettingService.class);
    private final AlgorithmCoreApiService algorithm = mock(AlgorithmCoreApiService.class);
    private final LayoutPieceSnapshots snapshots = new LayoutPieceSnapshots(redis, pieces);
    private final Map<String, Object> cache = new HashMap<>();
    private final ProductionPiece piece = JSON.parseObject("""
            {"id":"a","productionPieceId":"P-A","manufacturerId":"factory","quantity":5,
             "templateCode":"test.png","routeSvg":"test.svg","materialConfig":{"materialSnapshot":{"name":"纸"}},
             "procedureFlow":{"nodes":[{"nodeName":"待排版","pieceQuantity":5},{"nodeName":"排版中","pieceQuantity":0}]}}
            """, ProductionPiece.class);
    private final LayoutConfirmRequest request = JSON.parseObject("""
            {"manufacturerMetaId":"factory","typesettingCells":[
              {"sourceType":"PRODUCTION_PIECE","sourceId":"a","quantity":2},
              {"sourceType":"PRODUCTION_PIECE","sourceId":"a","quantity":3}]}
            """, LayoutConfirmRequest.class);
    private GraphicsWorkflow job;

    @BeforeEach void setup() {
        request.setLayoutMode(TypesettingLayoutMode.RECT_TYPESETTING_BASIC.getCode());
        job = new GraphicsWorkflow("task", "factory", "TO_LAYOUT", "batch", "RUNNING",
                JSON.toJSONString(request), null, null, null, null, "worker", "layout", false);
        setField(app, "layoutPieceSnapshots", snapshots);
        setField(app, "productionPieceService", pieces);
        setField(app, "domainTypesettingService", layouts);
        setField(app, "redisTemplate", redis);
        setField(app, "algorithmCoreApiService", algorithm);
        setField(app, "graphicsWorkflowService", mock(GraphicsWorkflowService.class));
        setField(app, "generateNestedFilesCallbackUrl", "http://localhost/callback");
        setField(app, "aliCloudAuthService", mock(AliCloudAuthService.class));
        setField(app, "markedNestingElementService", new MarkedNestingElementService());
        setField(app, "nestingManifestStrategy", new NestingManifestStrategy());
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), any(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        doAnswer(c -> { cache.put(c.getArgument(0), c.getArgument(1)); return null; })
                .when(values).set(anyString(), any(), anyLong(), any(TimeUnit.class));
        when(values.get(anyString())).thenAnswer(c -> cache.get(c.getArgument(0)));
        when(redis.delete(anyString())).thenAnswer(c -> cache.remove(c.getArgument(0)) != null);
        when(pieces.findByIds(Set.of("a"))).thenReturn(Map.of("a", piece));
        var pending = new TypesettingInfo();
        pending.setManufacturerMetaId("factory");
        pending.setId("db");
        pending.setTypesettingId("layout");
        pending.setStatus(TypesettingStatus.LAYOUT_PROCESSING.getCode());
        when(layouts.findByExactTypesettingIdFromPrimary("layout")).thenReturn(List.of(pending));
    }

    private ProductionPiece state(long revision) {
        ProductionPiece live = JSON.parseObject(JSON.toJSONString(piece, com.alibaba.fastjson2.JSONWriter.Feature.FieldBased), ProductionPiece.class);
        live.setPackagingRevision(revision);
        live.setLayoutReservations(Map.of(job.id(), 5));
        live.getProcedureFlow().getNodes().getLast().setPieceQuantity(5);
        when(pieces.findLayoutReservationStates(Set.of("a"), job.id())).thenReturn(Map.of("a", live));
        return live;
    }

    @Test void oneBatchAcrossAdmissionAndSubmissionPreservesRowsAndCallbackCache() {
        var prepared = app.validateToLayoutRequest(request);
        assertTrue(cache.isEmpty());
        assertEquals(5, piece.getQuantity());
        app.reserveLayout(job, prepared);
        verify(values).set(eq(KEY), anyString(), eq(15L), eq(TimeUnit.MINUTES));
        verify(pieces).reserveLayoutPieces(job.id(), Map.of("a", 5));
        state(1);
        var result = app.executeReservedLayout(job);
        assertTrue(result.isSuccess(), result.getMessage());
        var submitted = ArgumentCaptor.forClass(NestingRequest.class);
        verify(algorithm).generateRectNestedFilesAsync(submitted.capture());
        assertEquals(List.of(2, 3), submitted.getValue().getNestManifest().getElements().stream()
                .map(NestingRequest.Element::getCounts).toList());
        verify(pieces, times(1)).findByIds(any());
        verify(pieces, never()).findById(any());
        verify(layouts, times(1)).findByProductionPieceSourceIds(any());
        assertEquals(Set.of("layout"), cache.keySet());
    }

    @Test void missingReceiptStopsSubmissionAndCleansSnapshot() {
        app.reserveLayout(job, app.validateToLayoutRequest(request));
        state(1).setLayoutReservations(Map.of("another", 5));
        assertThrows(IllegalStateException.class, () -> app.executeReservedLayout(job));
        assertTrue(cache.isEmpty());
        verifyNoInteractions(algorithm);
    }

    @Test void partialLockAcquisitionRunsCleanupBeforeReadingPieces() {
        request.getTypesettingCells().getLast().setSourceId("b");
        when(redis.executePipelined(any(RedisCallback.class))).thenReturn(List.of(1L, 0L), List.of(1L, 0L));
        assertThrows(IllegalStateException.class, () -> app.lockLayoutSources(request));
        verify(redis, times(2)).executePipelined(any(RedisCallback.class));
        verifyNoInteractions(pieces);
    }

    @Test void expiredOrCorruptSnapshotFallsBackToOneBatch() {
        cache.put(KEY, "broken");
        assertSame(piece, snapshots.load(job, Set.of("a")).get("a"));
        verify(pieces).findByIds(Set.of("a"));
        verify(pieces, never()).findLayoutReservationStates(any(), any());
    }

    @Test void changedRevisionReloadsAndCancellationDeletesOnlyOwnSnapshot() {
        snapshots.save(job, List.of(piece));
        state(2);
        assertSame(piece, snapshots.load(job, Set.of("a")).get("a"));
        verify(pieces).findByIds(Set.of("a"));
        cache.put("typesetting:pieces:v1:factory:other", "another task");
        app.rollbackLayout(job, "取消");
        assertEquals(Set.of("typesetting:pieces:v1:factory:other"), cache.keySet());
    }

    @Test void cacheCleanupCannotMaskSubmissionFailure() {
        app.reserveLayout(job, app.validateToLayoutRequest(request));
        state(1);
        when(algorithm.generateRectNestedFilesAsync(any())).thenThrow(new IllegalStateException("提交超时"));
        doThrow(new IllegalStateException("Redis 不可用")).when(redis).delete(KEY);
        assertEquals("提交超时", assertThrows(IllegalStateException.class, () -> app.executeReservedLayout(job)).getMessage());
        verify(redis).delete(KEY);
    }

    @Test void failedCallbackOnlyMarksThePlateUntilCustomerReleasesIt() {
        var sheet = new TypesettingInfo();
        sheet.setManufacturerMetaId("factory");
        sheet.setTypesettingId("layout");
        sheet.setId("sheet");
        sheet.setStatus(TypesettingStatus.IN_PROGRESS.getCode());
        var cell = new com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell();
        cell.setSourceType("PRODUCTION_PIECE");
        cell.setSourceId("a");
        cell.setQuantity(3);
        sheet.setTypesettingCells(List.of(cell));
        when(layouts.findByExactTypesettingIdFromPrimary("layout")).thenReturn(List.of(sheet));
        when(layouts.findById("sheet")).thenReturn(sheet);
        var response = new com.mes.application.command.api.resp.NestingResponse();
        response.setId("layout");
        response.setStatus("error");
        response.setError("算法无法放入");
        assertThrows(IllegalArgumentException.class, () -> app.applyNestingCallback(response, false, "other"));
        assertTrue(app.applyNestingCallback(response, false, "factory"));
        verify(layouts).batchUpdateCallbackFailure(List.of(sheet), "算法无法放入");
        sheet.setStatus(TypesettingStatus.FAILED.getCode());
        sheet.setNestingFailed(true);
        assertFalse(app.applyNestingCallback(response, false, "factory"));
        assertThrows(IllegalArgumentException.class, () -> app.releaseLayout(List.of("sheet"), "other"));
        assertThrows(IllegalArgumentException.class, () -> app.completeReleaseLayout(List.of("sheet")));
        verifyNoInteractions(pieces);
        var result = app.releaseLayout(List.of("sheet","sheet"), "factory");
        assertTrue(result.isSuccess(), result.getMessage());
        var ordered = inOrder(pieces, layouts);
        ordered.verify(pieces).releaseLayoutOnce(eq("factory"), eq("sheet"),
                argThat(rows -> rows.size() == 1 && rows.getFirst().getQuantity() == 3));
        ordered.verify(layouts).deleteTypesetting("sheet");
    }

    @Test void earlyCallbackWinsOverLaterSubmissionError() {
        var sheet = layouts.findByExactTypesettingIdFromPrimary("layout").getFirst();
        sheet.setStatus(TypesettingStatus.FAILED.getCode());
        sheet.setNestingFailed(true);
        sheet.setRemark("算法已返回失败");
        app.rollbackLayout(job, "迟到的提交错误");
        verify(pieces).commitLayoutPieces("task", Set.of("a"));
        verify(pieces, never()).releaseLayoutPieces(any(), any());
        verify(layouts, never()).updateTypesetting(any());
        assertEquals("算法已返回失败", sheet.getRemark());
    }

    @Test void malformedCallbackIsNotEvidenceOfAcceptance() {
        var response = new com.mes.application.command.api.resp.NestingResponse();
        response.setId("layout");
        response.setStatus("queued");
        assertThrows(IllegalArgumentException.class, () -> app.applyNestingCallback(response, false, "factory"));
        verify(layouts, never()).batchUpdateCallbackFailure(any(), any());
        verifyNoInteractions(pieces);
    }

    @Test void releasingAfterDeleteFailureOnlyReturnsSourcePlateOnce() {
        var sheet = JSON.parseObject("""
                {"id":"sheet","manufacturerMetaId":"factory","typesettingId":"layout","status":"failed",
                 "nestingFailed":true,"typesettingCells":[{"sourceType":"TYPESETTING","sourceId":"source","quantity":3}]}
                """, TypesettingInfo.class);
        var source = JSON.parseObject("""
                {"id":"source","manufacturerMetaId":"factory","typesettingId":"original","leaveQuantity":2}
                """, TypesettingInfo.class);
        when(layouts.findById("sheet")).thenReturn(sheet);
        when(layouts.findById("source")).thenReturn(source);
        doThrow(new IllegalStateException("删除失败")).doNothing().when(layouts).deleteTypesetting("sheet");
        var initial = app.releaseLayout(List.of("sheet"), "factory");
        assertFalse(initial.isSuccess());
        assertTrue(initial.getMessage().contains("删除失败"), initial.getMessage());
        var retried = app.releaseLayout(List.of("sheet"), "factory");
        assertTrue(retried.isSuccess(), retried.getMessage());
        assertEquals(5, source.getLeaveQuantity());
        assertEquals(List.of("sheet"), source.getLayoutReleaseIds());
        verify(layouts, times(1)).updateTypesetting(source);
    }

    @Test void normalizedFailureWithoutTextUsesDefaultRemarkAndPreservesCells() {
        var sheet = new com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo();
        sheet.setManufacturerMetaId("factory");
        sheet.setTypesettingId("LAYOUT-RESULT-1");
        sheet.setId("sheet");
        sheet.setLayoutMode(TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode());
        sheet.setOrderId("order");
        sheet.setStatus(TypesettingStatus.IN_PROGRESS.getCode());
        var cell = new com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell();
        cell.setSourceType("PRODUCTION_PIECE");
        cell.setSourceId("a");
        cell.setQuantity(3);
        sheet.setTypesettingCells(List.of(cell));
        when(layouts.findByExactTypesettingIdFromPrimary("LAYOUT-RESULT-1")).thenReturn(List.of(sheet));
        var response = new com.mes.application.command.api.resp.NestingResponse();
        response.setId("LAYOUT-RESULT-1");
        response.setStatus("FAILED");
        assertTrue(app.applyNestingCallback(response, true, "factory"));
        verify(layouts).batchUpdateCallbackFailure(List.of(sheet), "排版异步生成失败");
        assertEquals(List.of(cell), sheet.getTypesettingCells());
        verifyNoInteractions(pieces);
    }
}
