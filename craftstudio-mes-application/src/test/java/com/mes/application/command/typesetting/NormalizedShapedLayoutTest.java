package com.mes.application.command.typesetting;

import com.mes.application.command.api.AlgorithmCoreApiService;
import com.mes.application.command.api.req.NestingRequest;
import com.mes.application.command.api.resp.NestingResponse;
import com.mes.application.command.typesetting.enums.TypesettingSourceType;
import com.mes.application.command.typesetting.service.MarkedNestingElementService;
import com.mes.application.command.typesetting.strategy.NestingManifestStrategy;
import com.mes.application.command.typesetting.vo.LayoutConfirmResult;
import com.mes.application.dto.req.typesetting.LayoutConfirmRequest;
import com.mes.application.dto.req.typesetting.ToLayoutCellRequest;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingContainerWidthInset;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingSequenceUsageType;
import com.mes.domain.manufacturer.typesetting.service.TypesettingContainerWidthInsetService;
import com.mes.domain.manufacturer.typesetting.service.TypesettingSequencePoolService;
import com.mes.domain.manufacturer.typesetting.service.TypesettingService;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.orderInfo.service.OrderItemService;
import com.mes.domain.shared.algorithm.repository.AlgorithmCoreApiCallRecordRepository;
import com.piliofpala.craftstudio.shared.domain.product.mtoproduct.vo.MaterialConfig;
import com.piliofpala.craftstudio.shared.infra.cloud.platforms.alicloud.AliCloudAuthService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class NormalizedShapedLayoutTest {

    @Mock private OrderItemService orderItems;
    @Mock private ProductionPieceService pieces;
    @Mock private TypesettingService typesettings;
    @Mock private TypesettingSequencePoolService sequences;
    @Mock private TypesettingContainerWidthInsetService insets;
    @Mock private RestTemplate restTemplate;
    @Mock private AlgorithmCoreApiCallRecordRepository algorithmRecords;
    @Spy private AlgorithmCoreApiService algorithm = new AlgorithmCoreApiService();
    @Mock private AliCloudAuthService ossAuth;
    @Mock private RedisTemplate<String, Object> redis;
    @Mock private ValueOperations<String, Object> redisValues;
    @InjectMocks private AppTypesettingService service;

    @Test
    void logsAndSubmitsPendingPiecesAtFullWidthWithoutWritingState(CapturedOutput output) {
        String originalMode = TypesettingLayoutMode.SHAPED_CUTTING_PLT_QR_CIRCLE.getCode();
        String callbackUrl = "https://example.test/mes/api/manufacturerSide/typesetting/callback/generate_nested_files";
        String normalizedCallbackUrl = "https://example.test/mes/api/manufacturerSide/test/callback/normalized_layout";
        String algorithmUrl = "https://algorithm.example.test/nesting";
        String testRequestId = "LAYOUT-TEST-123";
        ReflectionTestUtils.setField(service, "generateNestedFilesCallbackUrl", callbackUrl);
        ReflectionTestUtils.setField(service, "markedNestingElementService", new MarkedNestingElementService());
        ReflectionTestUtils.setField(service, "nestingManifestStrategy", new NestingManifestStrategy());
        ReflectionTestUtils.setField(algorithm, "restTemplate", restTemplate);
        ReflectionTestUtils.setField(algorithm, "algorithmCoreApiCallRecordRepository", algorithmRecords);
        ReflectionTestUtils.setField(algorithm, "nestFilesUrl", algorithmUrl);
        when(restTemplate.postForEntity(eq(algorithmUrl), any(HttpEntity.class), eq(NestingResponse.class)))
                .thenAnswer(invocation -> {
                    assertThat(output.getAll()).contains("AlgorithmCoreApiService request start: mode=async",
                            "requestBody=", testRequestId, "\"width\":1200", "\"norm\":true");
                    return ResponseEntity.accepted().build();
                })
                .thenReturn(ResponseEntity.accepted().build());

        ProductionPiece first = piece("piece-1", "item-1", 2);
        ProductionPiece second = piece("piece-2", "item-2", 1);
        when(orderItems.findAllByOrderId("order")).thenReturn(List.of(orderItem("item-1"), orderItem("item-2")));
        when(pieces.findByOrderItemIds(List.of("item-1", "item-2")))
                .thenReturn(List.of(first, second, piece("piece-3", "item-2", 0)));

        service.testNormalizedShapedLayout(" order ", testRequestId, "factory");

        verifyNoInteractions(algorithmRecords, redis, sequences, typesettings, insets);
        verify(pieces).findByOrderItemIds(List.of("item-1", "item-2"));
        verifyNoMoreInteractions(pieces);
        verify(restTemplate).postForEntity(eq(algorithmUrl),
                argThat(request -> request instanceof HttpEntity<?> entity
                        && "Async".equals(entity.getHeaders().getFirst("X-Fc-Invocation-Type"))),
                eq(NestingResponse.class));
        assertEquals(3, first.getQuantity());
        assertEquals(3, second.getQuantity());
        assertEquals("processing", first.getStatus());
        assertEquals(2, first.getProcedureFlow().getNodes().get(0).getPieceQuantity());
        assertEquals(1, second.getProcedureFlow().getNodes().get(0).getPieceQuantity());

        when(pieces.findById(first.getId())).thenReturn(first);
        when(pieces.findById(second.getId())).thenReturn(second);
        Map<String, Integer> firstReservation = Map.of(first.getId(), 2);
        Map<String, Integer> secondReservation = Map.of(second.getId(), 1);
        when(pieces.reservePendingTypesettingQuantities(firstReservation)).thenReturn(1L);
        when(pieces.reservePendingTypesettingQuantities(secondReservation)).thenReturn(1L);
        when(redis.opsForValue()).thenReturn(redisValues);
        when(redisValues.setIfAbsent(anyString(), any(), anyLong(), eq(TimeUnit.MINUTES))).thenReturn(true);
        when(sequences.nextSequence("factory", TypesettingSequenceUsageType.LAYOUT_ID)).thenReturn(10);
        TypesettingContainerWidthInset inset = new TypesettingContainerWidthInset();
        inset.setWidthInset(25);
        when(insets.findByMaterialIdAndLayoutMode("material", originalMode)).thenReturn(inset);

        LayoutConfirmRequest originalRequest = new LayoutConfirmRequest();
        originalRequest.setManufacturerMetaId("factory");
        originalRequest.setLayoutMode(originalMode);
        originalRequest.setTypesettingCells(List.of(first, second).stream().map(piece -> {
            ToLayoutCellRequest cell = new ToLayoutCellRequest();
            cell.setSourceType(TypesettingSourceType.PART.getCode());
            cell.setSourceId(piece.getId());
            cell.setQuantity(piece.getProcedureFlow().getNodes().get(0).getPieceQuantity());
            return cell.toTypesettingProductionPiece();
        }).toList());
        originalRequest.setContainers(List.of(new LayoutConfirmRequest.ContainerInfo(1250, 2400),
                new LayoutConfirmRequest.ContainerInfo(1250, 1800), new LayoutConfirmRequest.ContainerInfo(1250, 1600)));
        LayoutConfirmResult originalResult = service.toLayout(originalRequest);
        assertTrue(originalResult.isSuccess(), originalResult.getMessage());

        AppTypesettingService.AutoLayoutResult autoLayout = service.autoNormalizedLayout("order", "factory");
        ArgumentCaptor<NestingRequest> requests = ArgumentCaptor.forClass(NestingRequest.class);
        verify(algorithm).generateTestNestedFilesAsync(requests.capture());
        verify(algorithm, times(2)).generateNestedFilesAsync(requests.capture());
        NestingRequest normalized = requests.getAllValues().get(0);
        NestingRequest original = requests.getAllValues().get(1);
        NestingRequest automatic = requests.getAllValues().get(2);
        assertEquals(normalizedCallbackUrl, normalized.getCallbackConfig().getCallbackUrl());
        assertEquals(normalizedCallbackUrl, automatic.getCallbackConfig().getCallbackUrl());
        assertEquals(autoLayout.layoutId(), automatic.getCallbackConfig().getCallbackCustomValue().getId());
        assertEquals(testRequestId, normalized.getCallbackConfig().getCallbackCustomValue().getId());
        assertEquals(callbackUrl, original.getCallbackConfig().getCallbackUrl());
        assertEquals(List.of(2400, 1800, 1600, 2400, 1800, 1600), normalized.getNestManifest().getContainers().stream()
                .map(NestingRequest.Container::getHeight).toList());
        assertEquals(List.of(1200, 1200, 1200, 1000, 1000, 1000), normalized.getNestManifest().getContainers().stream()
                .map(NestingRequest.Container::getWidth).toList());
        assertEquals(List.of(1225, 1225, 1225), original.getNestManifest().getContainers().stream()
                .map(NestingRequest.Container::getWidth).toList());
        assertEquals(List.of(2, 1), normalized.getNestManifest().getElements().stream()
                .map(NestingRequest.Element::getCounts).toList());
        verify(pieces, times(2)).reservePendingTypesettingQuantities(firstReservation);
        verify(pieces, times(2)).reservePendingTypesettingQuantities(secondReservation);

        JsonMapper mapper = JsonMapper.builder().build();
        ObjectNode normalizedManifest = mapper.valueToTree(normalized.getNestManifest());
        ObjectNode originalManifest = mapper.valueToTree(original.getNestManifest());
        assertTrue(normalizedManifest.remove("norm").asBoolean());
        normalizedManifest.remove("containers");
        originalManifest.remove("containers");
        assertEquals(originalManifest, normalizedManifest);

        ArgumentCaptor<TypesettingInfo> plates = ArgumentCaptor.forClass(TypesettingInfo.class);
        verify(typesettings, times(2)).addTypesetting(plates.capture());
        TypesettingInfo originalPlate = plates.getAllValues().getFirst();
        assertEquals(originalMode, originalPlate.getLayoutMode());
        assertEquals(originalPlate.getTypesettingId(), original.getCallbackConfig().getCallbackCustomValue().getId());
    }

    @Test
    void rejectsAnOrderWithoutAnyPendingPieces() {
        when(orderItems.findAllByOrderId("order")).thenReturn(List.of(orderItem("item")));
        when(pieces.findByOrderItemIds(List.of("item"))).thenReturn(List.of(piece("piece", "item", 0)));

        assertThrows(IllegalArgumentException.class, () -> service.testNormalizedShapedLayout("order", "LAYOUT-TEST-123", "factory"));
        verifyNoInteractions(algorithm, algorithmRecords, redis, sequences, typesettings);
    }

    @Test
    void rejectsPendingPiecesOwnedByAnotherFactory() {
        when(orderItems.findAllByOrderId("order")).thenReturn(List.of(orderItem("item")));
        when(pieces.findByOrderItemIds(List.of("item"))).thenReturn(List.of(piece("piece", "item", 1)));

        assertThrows(IllegalArgumentException.class,
                () -> service.testNormalizedShapedLayout("order", "LAYOUT-TEST-123", "another-factory"));
        verifyNoInteractions(algorithm, algorithmRecords, redis, sequences, typesettings);
    }

    private OrderItem orderItem(String id) {
        OrderItem item = new OrderItem();
        item.setOrderItemId(id);
        return item;
    }

    private ProductionPiece piece(String id, String orderItemId, int pendingQuantity) {
        ProcedureFlowNode pending = new ProcedureFlowNode();
        pending.setNodeId("NODE_TYPESETTING");
        pending.setNodeName("待排版");
        pending.setPieceQuantity(pendingQuantity);
        ProcedureFlow flow = new ProcedureFlow();
        flow.setNodes(List.of(pending));
        MaterialConfig.MaterialSnapshot snapshot = new MaterialConfig.MaterialSnapshot();
        snapshot.setName("测试材料");
        MaterialConfig material = new MaterialConfig();
        material.setMaterialId("material");
        material.setMaterialSnapshot(snapshot);

        ProductionPiece piece = new ProductionPiece();
        piece.setId(id);
        piece.setProductionPieceId(id);
        piece.setOrderItemId(orderItemId);
        piece.setManufacturerId("factory");
        piece.setStatus("processing");
        piece.setQuantity(3);
        piece.setTemplateCode("https://example.test/" + id + ".tif");
        piece.setRouteSvg("https://example.test/" + id + ".svg");
        piece.setProcedureFlow(flow);
        piece.setMaterialConfig(material);
        return piece;
    }
}
