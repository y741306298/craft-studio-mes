package com.mes.infra.dal.order;

import com.alibaba.fastjson2.JSON;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;
import com.mes.domain.order.enums.OrderStatus;
import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.orderInfo.service.OrderItemService;
import com.mes.domain.order.orderInfo.service.OrderPreprocessingService;
import com.mes.domain.order.productionPieceGenerationTask.entity.ProductionPieceGenerationTask;
import com.mes.domain.order.productionPieceGenerationTask.service.ProductionPieceGenerationTaskService;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.piliofpala.craftstudio.shared.application.product.mtoproduct.dto.MTOProductSpecDTO;
import de.bwaldvogel.mongo.MongoServer;
import de.bwaldvogel.mongo.backend.memory.MemoryBackend;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ProductionPieceGenerationTaskRepositoryTest {
    private final MongoServer server = new MongoServer(new MemoryBackend());
    private final ProductionPieceGenerationTaskRepositoryImp tasks = new ProductionPieceGenerationTaskRepositoryImp();
    private final OrderItemRepositoryImp items = new OrderItemRepositoryImp();
    private final List<Object> events = new ArrayList<>();
    private final ProductionPieceGenerationTaskService service =
            new ProductionPieceGenerationTaskService(tasks, events::add);
    private MongoClient client;

    @BeforeEach
    void start() {
        client = MongoClients.create("mongodb://127.0.0.1:" + server.bind().getPort() + "/?retryWrites=false");
        var mongo = new MongoTemplate(client, "generation_test");
        ReflectionTestUtils.setField(tasks, "mongoTemplate", mongo);
        ReflectionTestUtils.setField(items, "mongoTemplate", mongo);
    }

    @AfterEach
    void stop() {
        client.close();
        server.shutdownNow();
    }

    @Test
    void addOrderItemSavesOrderCountAndPreservesItWhenOmitted() {
        var orders = new OrderInfoRepositoryImp();
        ReflectionTestUtils.setField(orders, "mongoTemplate", ReflectionTestUtils.getField(items, "mongoTemplate"));
        var order = new OrderInfo();
        order.setOrderId("o");
        order.setManufacturerId("factory");
        order.setCount(2);
        orders.add(order);
        assertEquals(2, orders.findByOrderIds(List.of("o")).getFirst().getCount());

        var orderItems = new OrderItemService();
        ReflectionTestUtils.setField(orderItems, "orderItemRepository", items);
        ReflectionTestUtils.setField(orderItems, "orderInfoRepository", orders);
        orderItems.addOrderItem(item("a", "覆膜"), 5);
        orderItems.addOrderItem(item("b", "覆膜"));
        assertEquals(5, orders.findByOrderIds(List.of("o")).getFirst().getCount());
    }

    @ParameterizedTest
    @ValueSource(strings = {"平板户内写真", "写真板材直喷", "写真板材直喷(水性)", "UV写真板材直喷"})
    void addOrderItemConvertsTheProductFlowAndRegistersSupportedProcesses(String processName) {
        var orderItems = new OrderItemService();
        ReflectionTestUtils.setField(orderItems, "orderItemRepository", items);
        ReflectionTestUtils.setField(orderItems, "generationTasks", service);
        ReflectionTestUtils.setField(orderItems, "orderPreprocessingService", new OrderPreprocessingService());
        var eligible = item("a", null);
        eligible.setProcedureFlow(null);
        eligible.setMtoProduct(JSON.parseObject("""
                {"materialConfig":{"materialId":"6b31fcb7da685b6557d17f8a"}, "processFlow":{"rootProcess":{"processMetaId":"root","processMetaSnapshot":{"name":"制作"},
                  "next":{"processMetaId":"print","processMetaSnapshot":{"name":"%s"}}}}}
                """.formatted(processName), MTOProductSpecDTO.class));
        var saved = orderItems.addOrderItem(eligible);
        assertTrue(saved.hasFlatbedIndoorPhotoProcess());
        assertEquals("6b31fcb7da685b6557d17f8a", saved.getMaterial().getMaterialId());
        orderItems.addOrderItem(item("b", "平板户内写真覆膜"));

        var registered = tasks.findByOrderIds(List.of("o"));
        assertEquals(1, registered.size());
        assertTrue(registered.getFirst().isAutoLayoutPending());
        assertEquals(List.of("a"), registered.getFirst().getOrderItemIdList());
        assertTrue(tasks.findReadyLayouts("o").isEmpty());
        assertTrue(events.isEmpty());
    }

    @Test
    void onlyTheLastCompletionMakesTheWholeOrderReadyAndReplaysDoNotNotify() {
        service.createForItems("o", List.of(item("a", "平板户内写真"), item("b", "平板户内写真")));
        service.markGenerated("o", "b", "another");
        service.markGenerated("o", "a", "factory");
        service.markGenerated("o", "a", "factory");
        assertEquals(1, events.size());
        assertTrue(tasks.findReadyLayouts(null).isEmpty());
        service.markGenerated("o", "b", "factory");
        assertEquals(2, events.size());
        var ready = tasks.findReadyLayouts("o");
        assertEquals(1, ready.size());
        assertEquals("factory", ready.getFirst().getManufacturerMetaId());
        tasks.finishAutoLayout(List.of(ready.getFirst().getId()), "layout");
        assertTrue(tasks.findReadyLayouts(null).isEmpty());
        assertEquals("layout", tasks.findByOrderIds(List.of("o")).getFirst().getAutoLayoutId());
    }

    @Test
    void mixedProcessesAndHistoricalTasksNeverBecomeCandidates() {
        service.createForItems("o", List.of(item("a", "平板户内写真"), item("b", "平板户内写真覆膜")));
        service.markGenerated("o", "b", "factory");
        service.markGenerated("o", "a", "factory");
        var legacy = new ProductionPieceGenerationTask();
        legacy.setOrderId("other");
        tasks.add(legacy);
        assertTrue(tasks.findReadyLayouts(null).isEmpty());
    }

    @Test
    void gangingReadsProcessNamesAndStatusOnlyForTheRequestedFactory() {
        items.add(item("a", "平板户内写真"));
        var foreign = item("b", "其他");
        foreign.setManufacturerId("another");
        items.add(foreign);
        List<OrderItem> loaded = items.findLayoutItems("factory", List.of("o"));
        assertEquals(1, loaded.size());
        assertTrue(loaded.getFirst().hasFlatbedIndoorPhotoProcess());
        assertEquals(OrderStatus.IN_PRODUCTION, loaded.getFirst().getStatus());
    }

    private static OrderItem item(String id, String process) {
        var item = new OrderItem();
        item.setOrderId("o");
        item.setOrderItemId(id);
        item.setManufacturerId("factory");
        item.setStatus(OrderStatus.IN_PRODUCTION);
        var node = new ProcedureFlowNode();
        node.setNodeName(process);
        var flow = new ProcedureFlow();
        flow.setNodes(List.of(node));
        item.setProcedureFlow(flow);
        return item;
    }
}
