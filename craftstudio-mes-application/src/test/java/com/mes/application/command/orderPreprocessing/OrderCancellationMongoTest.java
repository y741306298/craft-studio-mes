package com.mes.application.command.orderPreprocessing;

import com.mes.application.command.order.AppOrderService;
import com.mes.application.command.orderPreprocessing.strategy.OrderItemProcessingStrategy;
import com.mes.domain.manufacturer.procedureFlow.service.ProcedureFlowService;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.order.enums.OrderStatus;
import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.orderInfo.service.OrderInfoService;
import com.mes.domain.order.orderInfo.service.OrderItemService;
import com.mes.domain.order.orderTransferRecord.service.OrderTransferRecordService;
import com.mes.domain.order.productionPieceGenerationTask.service.ProductionPieceGenerationTaskService;
import com.mes.infra.dal.manufacurer.ProductionPiece.ProductionPieceRepositoryImp;
import com.mes.infra.dal.order.OrderInfoRepositoryImp;
import com.mes.infra.dal.order.OrderItemRepositoryImp;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;

/** 设置 MES_TEST_MONGO_URI 指向测试副本集即可运行，使用独立的随机数据库。 */
@EnabledIfEnvironmentVariable(named = "MES_TEST_MONGO_URI", matches = ".+")
class OrderCancellationMongoTest {
    private final String database = "mes_return_test_" + UUID.randomUUID().toString().replace("-", "");
    private final OrderItemService items = new OrderItemService();
    private final OrderInfoService orders = new OrderInfoService();
    private final ProductionPieceService pieces = new ProductionPieceService();
    private final OrderPreprocessTaskQueue queue = mock(OrderPreprocessTaskQueue.class);
    private final OrderItemRepositoryImp itemRepo = new OrderItemRepositoryImp();
    private final OrderInfoRepositoryImp orderRepo = new OrderInfoRepositoryImp();
    private MongoClient client;
    private MongoTransactionManager transactions;
    private AppOrderService cancellation;

    @BeforeEach
    void setUp() {
        client = MongoClients.create(System.getenv("MES_TEST_MONGO_URI"));
        var factory = new SimpleMongoClientDatabaseFactory(client, database);
        var mongo = new MongoTemplate(factory);
        transactions = new MongoTransactionManager(factory);
        var pieceRepo = new ProductionPieceRepositoryImp();
        setField(orderRepo, "mongoTemplate", mongo);
        setField(itemRepo, "mongoTemplate", mongo);
        setField(pieceRepo, "mongoTemplate", mongo);
        setField(items, "orderItemRepository", itemRepo);
        setField(orders, "orderInfoRepository", orderRepo);
        setField(pieces, "productionPieceRepository", pieceRepo);
        setField(pieces, "orderItemService", items);
        setField(pieces, "orderInfoService", orders);
        var service = new AppOrderService();
        setField(service, "domainOrderInfoService", orders);
        setField(service, "domainOrderItemService", items);
        setField(service, "productionPieceService", pieces);
        setField(service, "orderTransferRecordService", mock(OrderTransferRecordService.class));
        setField(service, "orderPreprocessTaskQueue", queue);
        cancellation = transactional(service);
        OrderInfo order = new OrderInfo();
        order.setOrderId("order");
        order.setStatus(OrderStatus.PENDING);
        orderRepo.add(order);
    }

    @SuppressWarnings("unchecked")
    private <T> T transactional(T service) {
        TransactionInterceptor interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(transactions);
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        ProxyFactory proxy = new ProxyFactory(service);
        proxy.addAdvice(interceptor);
        return (T) proxy.getProxy();
    }

    @AfterEach
    void cleanUp() {
        try (MongoClient mongo = client) {
            if (mongo != null) {
                mongo.getDatabase(database).drop();
            }
        }
    }

    @Test
    void cancellationBetweenReadAndWriteProtectsAll41Items() {
        var snapshots = IntStream.rangeClosed(1, 41).mapToObj(i -> add("item-" + i, OrderStatus.PENDING)).toList();
        OrderItem old = snapshots.get(28);
        OrderInfo otherOrder = new OrderInfo();
        otherOrder.setOrderId("other");
        otherOrder.setStatus(OrderStatus.PENDING);
        orderRepo.add(otherOrder);
        var other = add("other", "keep", OrderStatus.PENDING);
        // 在生成事务读到未退单主单之后，另一个线程先提交整单退单，稳定触发写冲突。
        OrderInfoService pausedOrders = mock(OrderInfoService.class);
        when(pausedOrders.findByOrderId("other")).thenReturn(otherOrder);
        when(pausedOrders.findByOrderId("order")).thenAnswer(call -> {
            OrderInfo before = orders.findByOrderId("order");
            CompletableFuture.runAsync(() -> assertEquals(200, cancellation.cancelOrder(null, "order").getCode()))
                    .get(10, TimeUnit.SECONDS);
            return before;
        }).thenAnswer(call -> orders.findByOrderId("order"));
        var writer = transactional(new PreprocessedPieceWriter(items, pausedOrders, pieces));
        var processing = new AppOrderPreprocessingService();
        var tasks = mock(ProductionPieceGenerationTaskService.class);
        var strategy = mock(OrderItemProcessingStrategy.class);
        when(strategy.matches(any(), any())).thenReturn(true);
        when(strategy.process(any(), any(), same(processing))).thenAnswer(call -> List.of(piece(call.getArgument(0))));
        setField(processing, "procedureFlowService", mock(ProcedureFlowService.class));
        setField(processing, "orderItemProcessingStrategies", List.of(strategy));
        setField(processing, "pieceWriter", writer);
        setField(processing, "productionPieceGenerationTaskService", tasks);
        processing.preprocessOrder(List.of(other, old));

        verify(pausedOrders, times(2)).findByOrderId("order");
        verify(tasks).markGenerated("other", "keep", null);
        verifyNoMoreInteractions(tasks);
        assertEquals(1, pieces.findByOrderItemIds(List.of("keep")).size());
        assertFalse(items.markInProductionIfCurrent(old));
        assertFalse(items.markFailedIfCurrent(old, "late"));
        assertFalse(items.updateMaskIfCurrent(old));
        assertFalse(items.changePreprocessRequestIdIfCurrent(old, "late"));
        var saved = items.findAllByOrderId("order");
        assertEquals(41, saved.size());
        assertTrue(saved.stream().allMatch(i -> i.getStatus() == OrderStatus.RETURNED
                && i.getPreprocessRequestId().startsWith("OPR")));
        assertEquals(OrderStatus.RETURNED, orders.findByOrderId("order").getStatus());
        assertTrue(pieces.findByOrderItemIds(List.of(old.getOrderItemId())).isEmpty());
        verify(queue).cancel(snapshots.stream().map(OrderItem::getOrderItemId).toList());
    }

    @Test
    void rolledBackCancellationLeavesTasksAndRequestIdsIntact() {
        add("pending", OrderStatus.PENDING);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            assertEquals(200, cancellation.cancelOrder(null, "order").getCode());
            assertEquals(OrderStatus.RETURNED, items.findByOrderItemId("pending").getStatus());
            verifyNoInteractions(queue);
            tx.setRollbackOnly();
        });
        verifyNoInteractions(queue);
        OrderItem pending = items.findByOrderItemId("pending");
        assertEquals(OrderStatus.PENDING, pending.getStatus());
        assertNull(pending.getPreprocessRequestId());
        assertEquals(OrderStatus.PENDING, orders.findByOrderId("order").getStatus());
    }

    @Test
    void staleRequestIsExcludedWhileFailedAndPendingItemsCanProduce() {
        var stale = add("old", OrderStatus.PENDING);
        var failed = add("retry", OrderStatus.FAILED);
        var pending = add("new", OrderStatus.PENDING);
        assertTrue(items.changePreprocessRequestIdIfCurrent(items.findByOrderItemId("old"), "new-request"));
        assertTrue(items.changePreprocessRequestIdIfCurrent(failed, "retry-request"));
        var writer = transactional(new PreprocessedPieceWriter(items, orders, pieces));
        var batch = List.of(stale, failed, pending);
        var result = writer.save(batch, batch.stream().map(this::piece).toList());
        assertEquals(List.of("retry", "new"), result.stream().map(ProductionPiece::getOrderItemId).toList());
        assertEquals(OrderStatus.PENDING, items.findByOrderItemId("old").getStatus());
        assertEquals("new-request", items.findByOrderItemId("old").getPreprocessRequestId());
        assertEquals(OrderStatus.IN_PRODUCTION, items.findByOrderItemId("retry").getStatus());
        assertEquals(OrderStatus.IN_PRODUCTION, items.findByOrderItemId("new").getStatus());
    }

    @Test
    void callbackForInProductionItemUsesTheOriginalRequestOnly() {
        var item = add("async", OrderStatus.IN_PRODUCTION);
        assertTrue(items.changePreprocessRequestIdIfCurrent(item, "original"));
        var writer = transactional(new PreprocessedPieceWriter(items, orders, pieces));
        assertEquals(2, writer.save(List.of(item), List.of(piece(item), piece(item))).size());
        assertTrue(items.changePreprocessRequestIdIfCurrent(items.findByOrderItemId("async"), "redo"));
        assertTrue(writer.save(List.of(item), List.of(piece(item))).isEmpty());
        assertFalse(items.markFailedIfCurrent(item, "stale callback"));
        assertEquals(2, pieces.findByOrderItemIds(List.of("async")).size());
    }

    @Test
    void invalidPieceRollsBackStatusChange() {
        var item = add("new", OrderStatus.PENDING);
        var invalid = piece(item);
        invalid.setProductionPieceType(null);
        var writer = transactional(new PreprocessedPieceWriter(items, orders, pieces));
        assertThrows(RuntimeException.class, () -> writer.save(List.of(item), List.of(invalid)));
        assertEquals(OrderStatus.PENDING, items.findByOrderItemId("new").getStatus());
    }

    private OrderItem add(String id, OrderStatus status) {
        return add("order", id, status);
    }

    private OrderItem add(String orderId, String id, OrderStatus status) {
        var item = new OrderItem();
        item.setOrderId(orderId);
        item.setOrderItemId(id);
        item.setStatus(status);
        return itemRepo.add(item);
    }

    private ProductionPiece piece(OrderItem item) {
        var piece = new ProductionPiece();
        piece.setOrderItemId(item.getOrderItemId());
        piece.setProductionPieceType("ORIGINAL");
        return piece;
    }
}
