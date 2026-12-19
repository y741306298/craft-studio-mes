package com.mes.application.command.orderPreprocessing;

import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.order.enums.OrderStatus;
import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.orderInfo.service.OrderInfoService;
import com.mes.domain.order.orderInfo.service.OrderItemService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderPreprocessCancellationTest {
    @Test
    void cancelRemovesOnlyTargetedEntriesAndFlagsRunningItems() {
        var preprocessing = new AppOrderPreprocessingService();
        var queue = new OrderPreprocessTaskQueue(preprocessing);
        var pending = new LinkedBlockingQueue<>(2);
        ReflectionTestUtils.setField(queue, "queue", pending);
        ReflectionTestUtils.setField(queue, "batchSize", 2);
        ReflectionTestUtils.setField(queue, "processingOrderItemIds", Set.of("running"));
        OrderItem keep = item("keep");
        queue.submit(List.of(item("cancel"), keep));
        queue.submitConvertedOrderItem(item("converted"));

        queue.cancel(List.of("cancel", "converted", "running"));

        assertEquals(1, pending.size());
        assertEquals(List.of(keep), ReflectionTestUtils.getField(pending.element(), "orderItems"));
        assertTrue(preprocessing.isOrderItemCancelled("running"));
        assertFalse(preprocessing.isOrderItemCancelled("keep"));
    }

    @Test
    void productionOnlyStartsForItemsAcceptedByTheDatabase() {
        OrderItemService items = mock(OrderItemService.class);
        OrderInfoService orders = mock(OrderInfoService.class);
        ProductionPieceService pieces = mock(ProductionPieceService.class);
        OrderItem current = item("current");
        OrderItem stale = item("stale");
        OrderItem returned = item("returned");
        returned.setOrderId("returned-order");
        OrderInfo returnedOrder = new OrderInfo();
        returnedOrder.setStatus(OrderStatus.RETURNED);
        when(orders.findByOrderId("order")).thenReturn(new OrderInfo());
        when(orders.findByOrderId("returned-order")).thenReturn(returnedOrder);
        when(items.markInProductionIfCurrent(current)).thenReturn(true);
        List<OrderItem> batch = List.of(current, stale, returned);
        List<ProductionPiece> candidates = batch.stream().map(i -> {
            ProductionPiece piece = new ProductionPiece();
            piece.setOrderItemId(i.getOrderItemId());
            return piece;
        }).toList();

        new PreprocessedPieceWriter(items, orders, pieces).save(batch, candidates);

        verify(items, never()).markInProductionIfCurrent(returned);
        verify(items).markInProductionIfCurrent(stale);
        verify(pieces).batchAddProductionPieces(List.of(candidates.get(0)));
    }

    private OrderItem item(String id) {
        OrderItem item = new OrderItem();
        item.setOrderItemId(id);
        item.setOrderId("order");
        item.setStatus(OrderStatus.PENDING);
        return item;
    }
}
