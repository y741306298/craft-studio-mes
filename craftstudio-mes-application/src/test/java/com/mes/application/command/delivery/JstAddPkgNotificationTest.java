package com.mes.application.command.delivery;

import com.mes.application.command.delivery.packaging.PackagingOperation;
import com.mes.application.command.delivery.packaging.PackagingTaskStore;
import com.mes.application.command.delivery.packaging.PackagingTaskWorker;
import com.mes.application.command.delivery.vo.DeliveryPkgPieceVO;
import com.mes.application.dto.req.delivery.DeliveryPkgAddRequest;
import com.mes.domain.delivery.deliveryPkg.entity.DeliveryPkg;
import com.mes.domain.delivery.deliveryPkg.service.DeliveryPkgService;
import com.mes.domain.gatherplatform.wdt.entity.WdtConfig;
import com.mes.domain.gatherplatform.wdt.entity.WdtLabelRecord;
import com.mes.domain.gatherplatform.wdt.repository.WdtLabelRecordRepository;
import com.mes.domain.gatherplatform.wdt.service.WdtService;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.order.enums.OrderChannelType;
import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.orderInfo.service.OrderInfoService;
import com.mes.domain.order.orderInfo.vo.LogisticsCarrierInfo;
import com.mes.domain.order.orderInfo.vo.OrderChannelInfo;
import com.mes.domain.order.preOrderLabelTask.entity.PreOrderLabelTask;
import com.mes.domain.order.preOrderLabelTask.enums.PreOrderLabelTaskStatus;
import com.mes.domain.order.preOrderLabelTask.service.PreOrderLabelTaskService;
import com.mes.infra.mq.LogisticsOrderProducer;
import com.piliofpala.craftstudio.pangolin.domain.logistics.vo.LogisticsLabel;
import com.piliofpala.craftstudio.pangolin.infra.gatherplatform.GatherPlatform;
import com.piliofpala.craftstudio.shared.domain.base.exception.BusinessNotAllowException;
import com.piliofpala.craftstudio.shared.domain.logistics.vo.LogisticsCarrierPresetType;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;

class JstAddPkgNotificationTest {
    private final AppDeliveryPkgService service = new AppDeliveryPkgService();
    private final DeliveryPkgService packages = mock(DeliveryPkgService.class);
    private final PreOrderLabelTaskService tasks = mock(PreOrderLabelTaskService.class);
    private final WdtLabelRecordRepository labels = mock(WdtLabelRecordRepository.class);
    private final WdtService configs = mock(WdtService.class);
    private final LogisticsOrderProducer producer = mock(LogisticsOrderProducer.class);
    private final GatherPlatform platform = mock(GatherPlatform.class);
    private final OrderInfo order = new OrderInfo();
    private final DeliveryPkgAddRequest request = new DeliveryPkgAddRequest();
    private final LogisticsLabel printed = new LogisticsLabel();
    private MockedStatic<GatherPlatform> platforms;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() throws Exception {
        OrderChannelInfo channel = new OrderChannelInfo();
        channel.setType(OrderChannelType.GATHER_PLATFORM);
        channel.setCode(" jst ");
        channel.setOrderId("external-id");
        order.setChannel(channel);
        order.setOrderId("12345");
        order.setManufacturerId("factory");
        order.setPlatformCode("SHOP");
        OrderInfoService orders = mock(OrderInfoService.class);
        when(orders.findByOrderId("12345")).thenReturn(order);
        setField(service, "orderInfoService", orders);
        setField(service, "deliveryPkgService", packages);
        setField(service, "wdtLabelRecordRepository", labels);
        setField(service, "wdtService", configs);
        setField(service, "preOrderLabelTaskService", tasks);
        ObjectProvider<RocketMQTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(mock(RocketMQTemplate.class));
        setField(service, "logisticsOrderNotifier", new LogisticsOrderNotifier(producer, provider));

        JstPrintGuard guard = mock(JstPrintGuard.class);
        when(guard.execute(any(), any())).thenAnswer(i -> i.getArgument(1, JstPrintGuard.PrintOperation.class).run());
        when(guard.retryForSmsAuth(any())).thenAnswer(i -> i.getArgument(0, JstPrintGuard.PrintOperation.class).run());
        setField(service, "jstPrintGuard", guard);
        WdtConfig config = new WdtConfig();
        config.setWarehouseId("warehouse");
        config.setLogisticsId("carrier");
        config.setPresetType("ZTO");
        when(configs.findConfig(anyString(), eq("factory"), eq("ZTO"))).thenReturn(config);
        when(labels.add(any())).thenAnswer(returnsFirstArg());
        when(packages.createDeliveryPkg(any())).thenAnswer(returnsFirstArg());
        printed.setLogisticsOrderId("ZTO-new");
        when(platform.printLogisticsLabel("external-id", "default", true, LogisticsCarrierPresetType.ZTO))
                .thenReturn(printed);
        preparePacking();
        platforms = mockStatic(GatherPlatform.class);
        platforms.when(() -> GatherPlatform.getInstance(any())).thenReturn(platform);
    }

    @AfterEach
    void closePlatform() {
        platforms.close();
    }

    private void preparePacking() {
        LogisticsCarrierInfo carrier = new LogisticsCarrierInfo();
        carrier.setPresetType("ZTO");
        order.setLogisticsCarrierInfo(carrier);
        DeliveryPkgPieceVO piece = new DeliveryPkgPieceVO();
        piece.setOrderId(order.getOrderId());
        piece.setOrderItemId("item");
        piece.setProductionPieceId("piece");
        piece.setLogisticsCarrierInfo(carrier);
        var part = new DeliveryPkgAddRequest.DeliveryPkgPieceItem();
        part.setPiece(piece);
        part.setQuantity(1);
        request.setPieces(List.of(part));
        request.setManufacturerMetaId("factory");

        ProcedureFlowNode waiting = new ProcedureFlowNode();
        waiting.setNodeName("待打包");
        waiting.setPieceQuantity(1);
        ProcedureFlowNode packed = new ProcedureFlowNode();
        packed.setNodeName("已打包");
        ProcedureFlow flow = new ProcedureFlow();
        flow.setNodes(List.of(waiting, packed));
        ProductionPiece persisted = new ProductionPiece();
        persisted.setId("db-piece");
        persisted.setProductionPieceId("piece");
        persisted.setOrderItemId("item");
        persisted.setManufacturerId("factory");
        persisted.setProcedureFlow(flow);
        OrderItem item = new OrderItem();
        item.setOrderItemId("item");
        item.setOrderId(order.getOrderId());
        PackagingTaskStore store = mock(PackagingTaskStore.class);
        when(store.create(any())).thenAnswer(returnsFirstArg());
        when(store.publish(anyString(), any())).thenReturn(new Document());
        when(store.pieces(List.of("piece"), "factory")).thenReturn(List.of(persisted));
        when(store.remarkItems(List.of("item"), "factory", "12345")).thenReturn(List.of(item));
        setField(service, "packagingOperation", new PackagingOperation(store, mock(PackagingTaskWorker.class)));
    }

    private PreOrderLabelTask task(PreOrderLabelTaskStatus status, String waybill) {
        PreOrderLabelTask task = new PreOrderLabelTask();
        task.setStatus(status);
        task.setKuaidiNum(waybill);
        when(tasks.findByOrderId("12345")).thenReturn(task);
        return task;
    }

    @Test
    void correctsPreprintFailureWithActualFirstWaybillAfterSavingLabel() throws Exception {
        task(PreOrderLabelTaskStatus.FAILED, null).setFailureReason("打印失败");
        order.setKuaidiNum("打印失败");
        DeliveryPkg pkg = service.addPkg(request);

        assertEquals("ZTO-new", pkg.getKuaidiNum());
        assertNull(order.getKuaidiNum());
        var calls = inOrder(platform, labels, producer);
        calls.verify(platform).configLogisticsWarehouse("carrier", "warehouse", "external-id");
        calls.verify(platform).printLogisticsLabel("external-id", "default", true, LogisticsCarrierPresetType.ZTO);
        calls.verify(labels).add(any());
        calls.verify(producer).send(assertArg(message -> {
            assertEquals("mes-logistics", message.getTopic());
            assertEquals("SHOP", message.getTag());
            assertEquals(12345L, message.getPayload().getOrderId());
            assertEquals("ZTO-new", message.getPayload().getLogisticsOrderId());
        }));
        verifyNoMoreInteractions(producer);
    }

    @Test
    void sendsOnFirstInstantPrintEvenWithoutAPreprintTask() {
        service.addPkg(request);
        verify(producer).send(any());
    }

    @Test
    void blankHistoricalLabelIsNotAReprint() {
        WdtLabelRecord incomplete = new WdtLabelRecord();
        incomplete.setLogisticsOrderId(" ");
        when(labels.findForPlatform("JST", "12345", "external-id", null)).thenReturn(incomplete);
        assertEquals("ZTO-new", service.addPkg(request).getKuaidiNum());
        verify(producer).send(any());
    }

    @Test
    void pendingPreprintIsCompletedSoItCannotSendAgain() {
        var pending = task(PreOrderLabelTaskStatus.PENDING, null);
        service.addPkg(request);
        verify(producer).send(any());
        verify(tasks).markProcessed(pending, "ZTO-new");
    }

    @Test
    void skipsSecondNewWaybillEvenWhenOrderAndLabelAreEmpty() {
        when(packages.hasWaybillForOrder("factory", "12345")).thenReturn(true);
        assertEquals("ZTO-new", service.addPkg(request).getKuaidiNum());
        verify(labels).add(any());
        verifyNoInteractions(producer);
    }

    @Test
    void skipsNewWaybillIfPreprintAlreadyIssuedOneButItsRecordIsMissing() {
        task(PreOrderLabelTaskStatus.PROCESSED, "ZTO-old");
        assertEquals("ZTO-new", service.addPkg(request).getKuaidiNum());
        verifyNoInteractions(producer);
    }

    @Test
    void skipsReusedLocalLabelWithoutCallingUpstream() {
        WdtLabelRecord existing = new WdtLabelRecord();
        existing.setLogisticsOrderId("ZTO-old");
        when(labels.findForPlatform("JST", "12345", "external-id", null)).thenReturn(existing);
        assertEquals("ZTO-old", service.addPkg(request).getKuaidiNum());
        verifyNoInteractions(platform, producer, tasks);
    }

    @Test
    void dyReprintDoesNotNotify() {
        WdtLabelRecord existing = new WdtLabelRecord();
        existing.setPlatformType("JST");
        existing.setChannelOrderId("external-id");
        existing.setPresetType("ZTO");
        existing.setLogisticsOrderId("ZTO-old");
        existing.setLogisticsCloudPrintData(Map.of("cloudPrintPlatform", "DY"));
        when(labels.findForPlatform("JST", "12345", "external-id", null)).thenReturn(existing);
        printed.setLogisticsOrderId("ZTO-old");
        when(platform.rePrint("external-id", "mes-logistics", true, LogisticsCarrierPresetType.ZTO, "ZTO-old"))
                .thenReturn(printed);
        assertEquals("ZTO-old", service.addPkg(request).getKuaidiNum());
        verify(platform).rePrint("external-id", "mes-logistics", true, LogisticsCarrierPresetType.ZTO, "ZTO-old");
        verifyNoInteractions(producer, tasks);
    }

    @Test
    void rechecksLabelUnderJstLockWhenPreprintWinsTheRace() {
        WdtLabelRecord existing = new WdtLabelRecord();
        existing.setLogisticsOrderId("ZTO-existing");
        when(labels.findForPlatform("JST", "12345", "external-id", null)).thenReturn(null, existing);
        assertEquals("ZTO-existing", service.addPkg(request).getKuaidiNum());
        verifyNoInteractions(producer, platform, tasks);
    }

    @Test
    void rejectsEmptyPrintResultWithoutNotification() {
        printed.setLogisticsOrderId(" ");
        assertThrows(BusinessNotAllowException.class, () -> service.addPkg(request));
        verify(labels, never()).add(any());
        verifyNoInteractions(producer);
    }

    @Test
    void doesNotNotifyIfWarehouseChangeFails() throws Exception {
        doThrow(new IllegalStateException("换仓失败")).when(platform).configLogisticsWarehouse(any(), any(), any());
        assertThrows(BusinessNotAllowException.class, () -> service.addPkg(request));
        verify(platform, never()).printLogisticsLabel(any(), any(), anyBoolean(), any());
        verifyNoInteractions(producer);
    }

    @Test
    void doesNotNotifyBeforeLabelIsPersisted() {
        when(labels.add(any())).thenThrow(new IllegalStateException("面单保存失败"));
        assertThrows(BusinessNotAllowException.class, () -> service.addPkg(request));
        verifyNoInteractions(producer);
    }

    @Test
    void mqFailureDoesNotTurnSuccessfulPrintIntoAnotherPrintAttempt() {
        var pending = task(PreOrderLabelTaskStatus.PENDING, null);
        doThrow(new IllegalStateException("broker unavailable")).when(producer).send(any());
        assertEquals("ZTO-new", service.addPkg(request).getKuaidiNum());
        verify(tasks).markFailed(pending, "ZTO-new", "MQ通知失败：broker unavailable");
        verify(platform).printLogisticsLabel(any(), any(), anyBoolean(), any());
    }

    @Test
    void skipsWdtInstantPrint() {
        order.getChannel().setCode("WDT");
        assertEquals("ZTO-new", service.addPkg(request).getKuaidiNum());
        verifyNoInteractions(producer, tasks);
    }

    @Test
    void skipsSmsRecoveryPrint() {
        assertEquals("ZTO-new", service.retryJstPrintForSmsAuth("12345").getLogisticsOrderId());
        verifyNoInteractions(producer, tasks);
    }

    @Test
    void skipsLocalCustomFallbackAndTestNumbers() {
        when(configs.findConfig("JST", "factory", "ZTO")).thenReturn(null);
        assertEquals("CUSTOM", service.addPkg(request).getPresetType());
        setField(service, "kuaidi100Environment", "test");
        assertEquals("TEST_KUAIDI100_NUM", service.addPkg(request).getKuaidiNum());
        verifyNoInteractions(producer, platform, tasks);
    }
}
