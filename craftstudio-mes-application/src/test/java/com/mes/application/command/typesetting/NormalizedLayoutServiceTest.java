package com.mes.application.command.typesetting;

import com.mes.application.command.graphics.GraphicsWorkflowService;
import com.mes.application.command.typesetting.vo.TypesettingProductionPieceVO;
import com.mes.application.dto.req.typesetting.LayoutConfirmRequest;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.order.enums.OrderStatus;
import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.orderInfo.service.OrderInfoService;
import com.mes.domain.order.orderInfo.service.OrderItemService;
import com.mes.domain.order.productionPieceGenerationTask.entity.ProductionPieceGenerationTask;
import com.mes.domain.order.productionPieceGenerationTask.repository.ProductionPieceGenerationTaskRepository;
import com.mes.domain.order.productionPieceGenerationTask.service.ProductionPieceGenerationTaskService.PieceGenerationProgress;
import com.mes.domain.shared.graphics.GraphicsWorkflow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NormalizedLayoutServiceTest {
    private final ProductionPieceGenerationTaskRepository tasks = mock(ProductionPieceGenerationTaskRepository.class);
    private final OrderInfoService orders = mock(OrderInfoService.class);
    private final OrderItemService items = mock(OrderItemService.class);
    private final ProductionPieceService pieces = mock(ProductionPieceService.class);
    private final GraphicsWorkflowService workflows = mock(GraphicsWorkflowService.class);
    private final AppTypesettingService typesetting = new AppTypesettingService();
    private final NormalizedLayoutService layouts = new NormalizedLayoutService(tasks, orders, items, typesetting, workflows);
    private final OrderItem first = item("a");
    private final OrderItem last = item("b");
    private final OrderInfo order = new OrderInfo();
    private final ProductionPieceGenerationTask task = new ProductionPieceGenerationTask();

    @BeforeEach
    void setup() {
        ReflectionTestUtils.setField(typesetting, "productionPieceService", pieces);
        order.setStatus(OrderStatus.PENDING);
        when(orders.findByOrderIdAndManufacturerId("order", "factory")).thenReturn(order);
        when(items.findAllByOrderId("order")).thenReturn(List.of(first, last));
        task.setId("task");
        task.setManufacturerMetaId("factory");
        task.setOrderId("order");
        task.setAutoLayoutPending(true);
        when(tasks.findByOrderIds(List.of("order"))).thenReturn(List.of(task));
        when(tasks.findReadyLayouts("order")).thenReturn(List.of(task));
        when(pieces.findByOrderItemIds(any())).thenReturn(List.of(piece("2", "db-b"), piece("1", "a")));
    }

    @Test
    void submitsAllPiecesOnceAfterTheLastItemAndUsesTheExistingWorkflow() {
        task.setOrderItemIdList(List.of("b"));
        // 异步订单项等待回调时也可能处于生产中，不能只查看订单项状态。
        layouts.onPieceGenerated(new PieceGenerationProgress("order"));
        verifyNoInteractions(pieces, workflows);
        task.setOrderItemIdList(List.of());
        when(workflows.submit(anyString(), any(), anyString())).thenReturn(job());
        layouts.onPieceGenerated(new PieceGenerationProgress("order"));
        var input = ArgumentCaptor.forClass(LayoutConfirmRequest.class);
        verify(workflows).submit(eq("RESULT_TO_LAYOUT"), input.capture(), eq("normalized-order:order:1,2"));
        assertEquals("order", input.getValue().getOrderId());
        assertEquals("factory", input.getValue().getManufacturerMetaId());
        assertEquals(TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode(), input.getValue().getLayoutMode());
        assertEquals(List.of("1","2"), input.getValue().getTypesettingCells().stream()
                .map(TypesettingProductionPieceVO::getSourceId).toList());
        verify(tasks).finishAutoLayout(List.of("task"), "LAYOUT-RESULT-workflow");
        task.setAutoLayoutPending(false);
        layouts.onPieceGenerated(new PieceGenerationProgress("order"));
        verifyNoMoreInteractions(workflows);
    }

    @Test
    void mixedOrAbsentProcessesCannotBeSubmittedEvenIfTheStoredIntentIsStale() {
        last.getProcedureFlow().getNodes().getFirst().setNodeName("平板户内写真覆膜");
        layouts.onPieceGenerated(new PieceGenerationProgress("order"));
        verify(tasks).finishAutoLayout(List.of("task"), null);
        last.setProcedureFlow(null);
        assertThrows(IllegalArgumentException.class, () -> layouts.autoLayout("order", "factory"));
        verifyNoInteractions(pieces, workflows);
    }

    @Test
    void missingPiecesFailedItemsCancelledOrdersAndForeignFactoriesAreRejected() {
        when(pieces.findByOrderItemIds(any())).thenReturn(List.of(piece("1", "a")));
        assertThrows(IllegalArgumentException.class, () -> layouts.autoLayout("order", "factory"));
        last.setStatus(OrderStatus.FAILED);
        assertThrows(IllegalArgumentException.class, () -> layouts.autoLayout("order", "factory"));
        last.setStatus(OrderStatus.IN_PRODUCTION);
        order.setStatus(OrderStatus.RETURNED);
        assertThrows(IllegalArgumentException.class, () -> layouts.autoLayout("order", "factory"));
        assertThrows(IllegalArgumentException.class, () -> layouts.autoLayout("order", "other"));
        verifyNoInteractions(workflows);
    }

    @Test
    void admissionFailureDoesNotFailPreprocessingAndTheNextBatchUsesTheSameKey() {
        when(workflows.submit(anyString(), any(), anyString()))
                .thenThrow(new IllegalStateException("暂时不可用")).thenReturn(job());
        assertDoesNotThrow(() -> layouts.onPieceGenerated(new PieceGenerationProgress("order")));
        verify(tasks, never()).finishAutoLayout(any(), any());
        when(tasks.findReadyLayouts(null)).thenReturn(List.of(task));
        layouts.submitReadyOrders(null);
        verify(workflows, times(2)).submit(eq("RESULT_TO_LAYOUT"), any(), eq("normalized-order:order:1,2"));
        verify(tasks).finishAutoLayout(List.of("task"), "LAYOUT-RESULT-workflow");
    }

    private static GraphicsWorkflow job() {
        return new GraphicsWorkflow("workflow", "factory", "RESULT_TO_LAYOUT", "order", "QUEUED",
                "{}", null, null, null, null, null);
    }

    private static OrderItem item(String id) {
        OrderItem item = new OrderItem();
        item.setOrderItemId(id);
        item.setId("db-" + id);
        item.setOrderId("order");
        item.setManufacturerId("factory");
        item.setProcedureFlow(flow("平板户内写真"));
        item.setStatus(OrderStatus.IN_PRODUCTION);
        return item;
    }

    private static ProductionPiece piece(String id, String orderItemId) {
        ProductionPiece piece = new ProductionPiece();
        piece.setId(id);
        piece.setOrderItemId(orderItemId);
        piece.setManufacturerId("factory");
        piece.setProcedureFlow(flow("待排版"));
        return piece;
    }

    private static ProcedureFlow flow(String name) {
        ProcedureFlowNode node = new ProcedureFlowNode();
        node.setNodeName(name);
        node.setPieceQuantity(1);
        ProcedureFlow flow = new ProcedureFlow();
        flow.setNodes(List.of(node));
        return flow;
    }
}
