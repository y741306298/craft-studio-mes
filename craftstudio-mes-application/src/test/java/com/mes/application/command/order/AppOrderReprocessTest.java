package com.mes.application.command.order;

import com.mes.application.command.orderPreprocessing.OrderPreprocessTaskQueue;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.order.enums.OrderStatus;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.orderInfo.service.OrderItemService;
import com.mes.domain.order.productionPieceGenerationTask.entity.ProductionPieceGenerationTask;
import com.mes.domain.order.productionPieceGenerationTask.repository.ProductionPieceGenerationTaskRepository;
import com.mes.domain.order.productionPieceGenerationTask.service.ProductionPieceGenerationTaskService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AppOrderReprocessTest {
    private final AppOrderService orders = new AppOrderService();
    private final OrderItemService items = mock(OrderItemService.class);
    private final ProductionPieceGenerationTaskRepository tasks = mock(ProductionPieceGenerationTaskRepository.class);
    private final OrderPreprocessTaskQueue queue = mock(OrderPreprocessTaskQueue.class);

    @BeforeEach
    void setup() {
        ReflectionTestUtils.setField(orders, "domainOrderItemService", items);
        ReflectionTestUtils.setField(orders, "productionPieceService", mock(ProductionPieceService.class));
        ReflectionTestUtils.setField(orders, "productionPieceGenerationTaskService",
                new ProductionPieceGenerationTaskService(tasks, event -> fail("零件生成前不能触发排版检查")));
        ReflectionTestUtils.setField(orders, "orderPreprocessTaskQueue", queue);
    }

    @Test
    void registersOnlyCurrentItemsBeforeEnqueueingTheOrder() {
        var first = item("a", "平板户内写真");
        var last = item("b", "写真板材直喷");
        var stale = item("c", "其他");
        when(items.filterList(1, 100, Map.of("orderId", "order"))).thenReturn(List.of(first, last, stale));
        when(items.changePreprocessRequestIdIfCurrent(eq(first), anyString())).thenReturn(true);
        when(items.changePreprocessRequestIdIfCurrent(eq(last), anyString())).thenReturn(true);

        orders.reprocessOrderItem(null, "order");

        var task = ArgumentCaptor.forClass(ProductionPieceGenerationTask.class);
        var steps = inOrder(tasks, queue);
        steps.verify(tasks).add(task.capture());
        steps.verify(queue).submit(List.of(first, last));
        assertEquals("order", task.getValue().getOrderId());
        assertEquals("factory", task.getValue().getManufacturerMetaId());
        assertEquals(List.of("a", "b"), task.getValue().getOrderItemIdList());
        assertTrue(task.getValue().isAutoLayoutPending());
    }

    @Test
    void singleItemWithOtherProcessStillRegeneratesWithoutAutoLayout() {
        var other = item("a", "其他");
        when(items.findByOrderItemId("a")).thenReturn(other);
        when(items.changePreprocessRequestIdIfCurrent(eq(other), anyString())).thenReturn(true);

        orders.reprocessOrderItem("a");

        verify(tasks).add(argThat(task -> !task.isAutoLayoutPending()));
        verify(queue).submit(List.of(other));
    }

    @Test
    void retryTracksOnlyFailedOrPendingItems() {
        var done = item("a", "其他");
        var failed = item("b", "平板户内写真");
        failed.setStatus(OrderStatus.FAILED);
        when(items.filterList(1, 100, Map.of("orderId", "order"))).thenReturn(List.of(done, failed));
        when(items.changePreprocessRequestIdIfCurrent(any(), anyString())).thenReturn(true);

        orders.reprocessPendingOrFailedOrderItems("order");

        verify(tasks).add(argThat(task -> task.getOrderItemIdList().equals(List.of("b"))));
        verify(queue).submit(List.of(failed));
    }

    @Test
    void staleRequestCreatesNoTask() {
        when(items.findByOrderItemId("a")).thenReturn(item("a", "平板户内写真"));

        orders.reprocessOrderItem("a");

        verifyNoInteractions(tasks, queue);
    }

    private static OrderItem item(String id, String process) {
        var node = new ProcedureFlowNode();
        node.setNodeName(process);
        var flow = new ProcedureFlow();
        flow.setNodes(List.of(node));
        var item = new OrderItem();
        item.setOrderId("order");
        item.setOrderItemId(id);
        item.setManufacturerId("factory");
        item.setStatus(OrderStatus.IN_PRODUCTION);
        item.setProcedureFlow(flow);
        return item;
    }
}
