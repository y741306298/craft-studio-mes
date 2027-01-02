package com.mes.interfaces.api.platform.manufacturerSide.typesetting;

import com.alibaba.fastjson2.JSON;
import com.mes.application.command.graphics.*;
import com.mes.application.command.auth.AppLoginService;
import com.mes.interfaces.api.platform.manufacturerSide.graphics.GraphicsWorkflowController;
import com.mes.application.command.typesetting.AppTypesettingService;
import com.mes.application.command.typesetting.enums.TypesettingSourceType;
import com.mes.application.command.typesetting.vo.LayoutConfirmResult;
import com.mes.application.dto.req.typesetting.ToLayoutRequest;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingStatus;
import com.mes.domain.manufacturer.typesetting.service.TypesettingService;
import com.mes.domain.order.orderInfo.service.*;
import com.mes.domain.shared.graphics.GraphicsWorkflow;
import com.mes.infra.dal.graphics.GraphicsWorkflowRepository;
import com.mes.interfaces.api.handler.ApiControllerHandler;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class GraphicsAdmissionHttpTest {
    private final GraphicsWorkflowRepository repository=mock(GraphicsWorkflowRepository.class);
    private final AppTypesettingService app=mock(AppTypesettingService.class);
    private final TypesettingService layouts = mock(TypesettingService.class);
    private GraphicsWorkflowService workflows;
    private MockMvc mvc;
    private static final String RECEIPT = """
            {"success":true,"status":"SUBMITTED","message":"排版算法已受理，等待算法回调"}
            """;
    private String request;
    @BeforeEach @SuppressWarnings("unchecked") void setup() {
        ObjectProvider<AppTypesettingService> provider=mock(ObjectProvider.class);when(provider.getObject()).thenReturn(app);
        var info=new TypesettingInfo();info.setId("layout");info.setManufacturerMetaId("factory");when(layouts.findById("layout")).thenReturn(info);
        workflows=new GraphicsWorkflowService(repository,mock(ImgUtilClient.class),provider,mock(ObjectProvider.class),mock(ObjectProvider.class),mock(OrderItemService.class),layouts,mock(ProductionPieceService.class),mock(OrderInfoService.class),1);
        var factory=new AspectJProxyFactory(app);factory.setProxyTargetClass(true);factory.addAspect(new GraphicsWorkflowAspect(workflows));
        var controller=new TypesettingController();ReflectionTestUtils.setField(controller,"appTypesettingService",factory.getProxy());
        var results = new com.mes.interfaces.api.platform.manufacturerSide.typesettingResult.TypesettingResultController(
                factory.getProxy(), mock(com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService.class));
        var login = mock(AppLoginService.class);
        when(login.getManufacturerMetaIdByToken("valid")).thenReturn("factory");
        var queries = new GraphicsWorkflowController(workflows, login, "");
        mvc=MockMvcBuilders.standaloneSetup(controller, results, queries).setControllerAdvice(new ApiControllerHandler()).build();
        request=JSON.toJSONString(Map.of("manufacturerMetaId","factory","layoutMode","large_vision_layout",
                "typesettingCells",List.of(Map.of("sourceType",TypesettingSourceType.PART.getCode(),"sourceId","piece","quantity",1)),
                "containers",List.of(Map.of("width",1000,"height",1000))));
        when(app.allocateLayoutId(eq("factory"), anyString(), eq(false))).thenReturn("LAYOUT-1");
        when(repository.prepareLayout(anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenAnswer(c -> new GraphicsWorkflow(c.getArgument(0), "factory", c.getArgument(2), "batch", "PREPARING",
                        c.getArgument(4), null, null, new Date(), new Date(), null, "LAYOUT-1", false));
        when(repository.publishConfirmation(anyString())).thenAnswer(c -> new GraphicsWorkflow(c.getArgument(0),
                "factory", "TO_LAYOUT", "batch", "QUEUED", request, null, null, new Date(), new Date(), null, "LAYOUT-1", false));
    }
    @AfterEach void close(){workflows.close();}
    private GraphicsWorkflow layout(String id, String kind, String status, String receipt) {
        String payload = JSON.toJSONString(JSON.parseObject(request, ToLayoutRequest.class).toLayoutConfirmRequest());
        return new GraphicsWorkflow(id, "factory", kind, "batch", status, payload, receipt,
                "FAILED".equals(status) ? "算法拒单" : null, new Date(), new Date(), null, "LAYOUT-1",
                "RECOVERY_REQUIRED".equals(status) || "SUCCEEDED".equals(status));
    }

    private ResultActions submit() throws Exception {
        return mvc.perform(post("/api/manufacturerSide/typesetting/toLayout")
                        .header("X-Graphics-Request-Id", "same").contentType("application/json").content(request))
                .andExpect(request().asyncNotStarted());
    }

    private void assertAccepted(ResultActions response, String state) throws Exception {
        response.andExpect(request().asyncNotStarted()).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.code").value(202)).andExpect(jsonPath("$.data.accepted").value(true))
                .andExpect(jsonPath("$.data.success").value(false)).andExpect(jsonPath("$.data.status").value(state))
                .andExpect(jsonPath("$.data.graphicsTaskId").isNotEmpty()).andExpect(jsonPath("$.data.layoutId").value("LAYOUT-1"));
    }

    @Test void resultLayoutByOrderAndByPiecesReturnsAfterPublication() throws Exception {
        when(app.normalizedLayoutRequest("order-1", null)).thenReturn(
                JSON.parseObject(request, ToLayoutRequest.class).toLayoutConfirmRequest());
        when(app.allocateLayoutId(eq("factory"), anyString(), eq(true))).thenReturn("LAYOUT-1");
        when(repository.publishConfirmation(anyString())).thenAnswer(c ->
                layout(c.getArgument(0), "RESULT_TO_LAYOUT", "QUEUED", null));
        String path = "/api/manufacturerSide/typesettingResult/toLayout";
        assertAccepted(mvc.perform(post(path).contentType("application/json").content(request)), "QUEUED");
        var byOrder = mvc.perform(post(path).param("orderId","order-1"));
        assertAccepted(byOrder, "QUEUED");
        byOrder.andExpect(jsonPath("$.data.manufacturerMetaId").value("factory"));
        verify(app, times(2)).reserveLayout(any(), any());
        verify(repository, times(2)).publishConfirmation(anyString());
        verify(app, never()).executeReservedLayout(any());
    }

    @Test void oversizedToLayoutReturnsHttp400AndNeverEnqueues() throws Exception {
        doThrow(new IllegalArgumentException("PP-test零件的尺寸大于所选规格，不能排版")).when(app).validateToLayoutRequest(any());
        mvc.perform(post("/api/manufacturerSide/typesetting/toLayout").contentType("application/json").content(request))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("PP-test零件的尺寸大于所选规格，不能排版"));
        verify(repository,never()).prepareLayout(anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString());
        verify(app,never()).toLayout(any());
    }
    @Test void requestReturnsBeforeDispatchAndReceiptCanBeQueriedLater() throws Exception {
        var response = submit();
        assertAccepted(response, "QUEUED");
        verify(repository, never()).claim(anyString(), anySet(), anyLong());
        verify(app, never()).executeReservedLayout(any());
        var id = ArgumentCaptor.forClass(String.class);
        verify(repository).publishConfirmation(id.capture());
        response.andExpect(jsonPath("$.data.graphicsTaskId").value(id.getValue()));
        var running = layout(id.getValue(), "TO_LAYOUT", "RUNNING", null);
        when(repository.claim(anyString(), eq(Set.of("TO_LAYOUT", "RESULT_TO_LAYOUT")), anyLong())).thenReturn(running);
        when(app.executeReservedLayout(running)).thenReturn(JSON.parseObject(RECEIPT, LayoutConfirmResult.class));
        workflows.dispatch();
        var receipt = ArgumentCaptor.forClass(String.class);
        verify(repository, timeout(5000)).finish(eq(id.getValue()), anyString(), receipt.capture(), isNull());
        when(repository.findStatus(id.getValue(), "factory"))
                .thenReturn(layout(id.getValue(), "TO_LAYOUT", "SUCCEEDED", receipt.getValue()));
        mvc.perform(get("/api/manufacturerSide/graphics/workflows/{id}", id.getValue())
                        .param("manufacturerMetaId", "factory").header("Authorization", "Bearer valid"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.data.result.status").value("SUBMITTED"));
        var order = inOrder(repository, app);
        order.verify(app).lockLayoutSources(any());
        order.verify(app).validateToLayoutRequest(any());
        order.verify(repository).prepareLayout(anyString(), eq("factory"), eq("TO_LAYOUT"), anyString(), anyString(), anyString(), eq("LAYOUT-1"));
        order.verify(app).reserveLayout(any(), any());
        order.verify(repository).publishConfirmation(anyString());
        verify(app, never()).toLayout(any());
    }
    @Test void duplicateRunningRequestsReturnTheExistingIdWithoutReservingAgain() throws Exception {
        when(repository.findByDedupKey(anyString())).thenReturn(layout("same-task", "TO_LAYOUT", "RUNNING", null));
        for (int i = 0; i < 2; i++) {
            var replay = submit();
            assertAccepted(replay, "RUNNING");
            replay.andExpect(jsonPath("$.data.graphicsTaskId").value("same-task"));
        }
        verify(app, never()).reserveLayout(any(), any());
        verify(repository, never()).publishConfirmation(anyString());
    }

    @Test void asynchronousRejectionIsVisibleThroughTheStatusEndpoint() throws Exception {
        var response = submit();
        assertAccepted(response, "QUEUED");
        var id = ArgumentCaptor.forClass(String.class);
        verify(repository).publishConfirmation(id.capture());
        when(repository.findStatus(id.getValue(), "factory"))
                .thenReturn(layout(id.getValue(), "TO_LAYOUT", "FAILED", null));
        mvc.perform(get("/api/manufacturerSide/graphics/workflows/{id}", id.getValue())
                        .param("manufacturerMetaId", "factory").header("Authorization", "Bearer valid"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.error").value("算法拒单"))
                .andExpect(jsonPath("$.data.payload").doesNotExist());
    }

    @Test void anotherFactoryCannotReadTheReceipt() throws Exception {
        mvc.perform(get("/api/manufacturerSide/graphics/workflows/task")
                        .param("manufacturerMetaId", "another-factory").header("Authorization", "Bearer valid"))
                .andExpect(status().isBadRequest());
        verify(repository, never()).findStatus(anyString(), anyString());
    }

    @Test void rejectedOrUncertainSubmissionsNeverReportSuccessOnReplay() throws Exception {
        for (String state : List.of("FAILED", "RECOVERY_REQUIRED", "SUCCEEDED")) {
            when(repository.findByDedupKey(anyString())).thenReturn(layout("original", "TO_LAYOUT", state, null));
            var result = submit().andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value(409)).andReturn();
            String body = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(body.contains(switch (state) {
                case "FAILED" -> "算法拒单";
                case "RECOVERY_REQUIRED" -> "禁止直接重试";
                default -> "缺少有效接单回执";
            }));
        }
        verify(repository, never()).publishConfirmation(anyString());
    }

    @Test void publicationFailureDoesNotReturnAnAcceptedReceipt() throws Exception {
        when(repository.publishConfirmation(anyString())).thenThrow(new IllegalStateException("发布失败"));
        when(repository.cancelConfirmationPreparation(anyString(), eq("发布失败"))).thenReturn(true);
        submit().andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value(500));
        verify(app).rollbackLayout(any(), eq("发布失败"));
        verify(repository).finishCancelledConfirmation(anyString());
        verify(app, never()).executeReservedLayout(any());
    }

    @Test void capacityIsCheckedBeforeReservation() throws Exception {
        when(repository.queuedCount(anySet())).thenReturn(500L);
        mvc.perform(post("/api/manufacturerSide/typesetting/toLayout").contentType("application/json").content(request))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After","5"));
        verify(app, never()).reserveLayout(any(), any());
    }

    @Test void failedReservationIsCompensatedBeforePublishing() throws Exception {
        doThrow(new IllegalArgumentException("数量不足")).when(app).reserveLayout(any(), any());
        when(repository.cancelConfirmationPreparation(anyString(), anyString())).thenReturn(true);
        mvc.perform(post("/api/manufacturerSide/typesetting/toLayout").contentType("application/json").content(request))
                .andExpect(status().isBadRequest());
        verify(repository,never()).publishConfirmation(anyString());
        verify(app).rollbackLayout(any(), eq("数量不足"));
        verify(repository).finishCancelledConfirmation(anyString());
    }

    @Test void allConfirmEndpointsRejectAdmissionFailuresInsteadOfReturningSuccess() throws Exception {
        doThrow(new IllegalArgumentException("只有待确认的排版记录才能确认")).when(app).validateConfirmLayoutRequest(any());
        doThrow(new IllegalArgumentException("设备编号不存在")).when(app).validateConfirmPrintRequest(any());
        for(var entry:Map.of("confirmLayout","{\"id\":\"layout\"}","confirmLayout/batch","{\"typesettingInfos\":[{\"id\":\"layout\"}]}",
                "confirmPrint","{\"id\":\"layout\",\"deviceCode\":\"missing\"}","confirmPrint/batch","{\"requests\":[{\"id\":\"layout\",\"deviceCode\":\"missing\"}]}").entrySet()) {
            mvc.perform(post("/api/manufacturerSide/typesetting/"+entry.getKey()).contentType("application/json").content(entry.getValue())).andExpect(status().isBadRequest());
        }
        verify(repository,never()).insert(anyString(),anyString(),anyString(),anyString(),anyString(),anyString());
    }
    @Test void confirmsAndDispatchesOnlyAfterTheBusinessStatusIsReserved() throws Exception {
        for (boolean printing : List.of(false, true)) {
            clearInvocations(layouts, repository);
            TypesettingStatus progress = printing ? TypesettingStatus.DISPATCH_IN_PROGRESS
                    : TypesettingStatus.CONFIRM_IN_PROGRESS;
            String method = printing ? "confirmPrint" : "confirmLayout";
            String kind = printing ? "CONFIRM_PRINT" : "CONFIRM_LAYOUT";
            String json = printing ? "{\"id\":\"layout\",\"deviceCode\":\"device\"}" : "{\"id\":\"layout\"}";
            when(repository.prepareConfirmation(anyString(), eq("factory"), eq(kind), eq("layout"), anyString(), anyString()))
                    .thenAnswer(invocation -> new GraphicsWorkflow(invocation.getArgument(0), "factory",
                            kind, "layout", "PREPARING", invocation.getArgument(4), null, null, new Date(), new Date(), null));
            when(layouts.reserveConfirmation(eq("layout"), eq("factory"), eq(progress), anyString())).thenReturn(true);
            when(repository.publishConfirmation(anyString())).thenAnswer(invocation -> new GraphicsWorkflow(
                    invocation.getArgument(0), "factory", kind, "layout", "QUEUED", json, null, null, new Date(), new Date(), null));

            mvc.perform(post("/api/manufacturerSide/typesetting/" + method).contentType("application/json").content(json))
                    .andExpect(status().isAccepted()).andExpect(jsonPath("$.data.status").value("QUEUED"));
            var order = inOrder(repository, layouts);
            order.verify(repository).prepareConfirmation(anyString(), eq("factory"), eq(kind), eq("layout"), anyString(), anyString());
            order.verify(layouts).reserveConfirmation(eq("layout"), eq("factory"), eq(progress), anyString());
            order.verify(repository).publishConfirmation(anyString());
        }
        verify(app, never()).confirmLayout(any());
        verify(app, never()).confirmPrint(any());
    }

    @Test void aPartialBatchReservationCancelsAdmissionAndRestoresItsOwnedRecords() throws Exception {
        var other = new TypesettingInfo();
        other.setId("other");
        other.setManufacturerMetaId("factory");
        when(layouts.findById("other")).thenReturn(other);
        when(repository.prepareConfirmation(anyString(), anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenAnswer(invocation -> new GraphicsWorkflow(invocation.getArgument(0), "factory",
                        "BATCH_LAYOUT", "batch", "PREPARING", invocation.getArgument(4), null, null, new Date(), new Date(), null));
        when(layouts.reserveConfirmation(eq("layout"), eq("factory"), eq(TypesettingStatus.CONFIRM_IN_PROGRESS), anyString()))
                .thenReturn(true);
        when(repository.cancelConfirmationPreparation(anyString(), anyString())).thenReturn(true);

        mvc.perform(post("/api/manufacturerSide/typesetting/confirmLayout/batch").contentType("application/json")
                        .content("{\"typesettingInfos\":[{\"id\":\"layout\"},{\"id\":\"other\"}]}"))
                .andExpect(status().isConflict());
        var order = inOrder(repository, layouts);
        order.verify(layouts).reserveConfirmation(eq("layout"), eq("factory"), eq(TypesettingStatus.CONFIRM_IN_PROGRESS), anyString());
        order.verify(layouts).reserveConfirmation(eq("other"), eq("factory"), eq(TypesettingStatus.CONFIRM_IN_PROGRESS), anyString());
        order.verify(repository).cancelConfirmationPreparation(anyString(), anyString());
        order.verify(layouts).restoreUnsubmittedConfirmations(anyString(), anyString());
        order.verify(repository).finishCancelledConfirmation(anyString());
        verify(repository, never()).publishConfirmation(anyString());
    }

    @Test void knownFailedReplayReturnsHttp409WithOriginalTaskIdAndReason() throws Exception {
        String payload=JSON.toJSONString(JSON.parseObject(request,ToLayoutRequest.class).toLayoutConfirmRequest());
        when(repository.findByDedupKey(anyString())).thenReturn(new GraphicsWorkflow("failed-task","factory","TO_LAYOUT","batch","FAILED",payload,null,"尺寸超限",new Date(),new Date(),null));
        String body=mvc.perform(post("/api/manufacturerSide/typesetting/toLayout").header("X-Graphics-Request-Id","same").contentType("application/json").content(request))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(409)).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(body.contains("failed-task"));assertTrue(body.contains("尺寸超限"));
    }
    @Test void completedReplayReturnsHttp200WithCompletedStatus() throws Exception {
        String payload=JSON.toJSONString(JSON.parseObject(request,ToLayoutRequest.class).toLayoutConfirmRequest());
        when(repository.findByDedupKey(anyString())).thenReturn(new GraphicsWorkflow("done-task","factory","TO_LAYOUT","batch","SUCCEEDED",payload,"{\"success\":true,\"message\":\"排版任务已提交\"}",null,new Date(),new Date(),null));
        submit().andExpect(jsonPath("$.data.success").value(true))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("SUCCEEDED")).andExpect(jsonPath("$.data.graphicsTaskId").value("done-task"));
        verify(app,never()).validateToLayoutRequest(any());
    }

    @Test void statusKeepsAcceptedSubmissionSeparateFromFailedAlgorithmResult() throws Exception {
        var submission = layout("original", "TO_LAYOUT", "SUCCEEDED", RECEIPT);
        when(repository.findStatus("original", "factory")).thenReturn(submission);
        when(repository.findLayoutCallback("factory", "LAYOUT-1", submission.createdAt())).thenReturn(
                new GraphicsWorkflow("cb", "factory", "NESTING_CALLBACK", "LAYOUT-1", "FAILED",
                        null, null, "算法未能排入", new Date(), new Date(), "worker"));
        mvc.perform(get("/api/manufacturerSide/graphics/workflows/original")
                        .param("manufacturerMetaId", "factory").header("Authorization", "Bearer valid"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.data.result.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.data.callback.status").value("FAILED"))
                .andExpect(jsonPath("$.data.callback.graphicsTaskId").value("cb"))
                .andExpect(jsonPath("$.data.callback.error").value("算法未能排入"));
    }
}
