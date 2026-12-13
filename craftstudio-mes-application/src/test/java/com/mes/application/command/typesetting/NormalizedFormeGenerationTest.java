package com.mes.application.command.typesetting;

import com.alibaba.fastjson2.JSON;
import com.mes.application.command.api.AlgorithmCoreApiService;
import com.mes.application.command.api.req.FormeGenerationRequest;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest;
import com.mes.application.command.api.resp.FormeGenerationResponse;
import com.mes.application.command.graphics.ImgUtilClient;
import com.mes.application.command.graphics.RemoteGraphics;
import com.mes.application.command.graphics.RemoteImage;
import com.mes.application.command.printingPlate.AppPrintingPlateService;
import com.mes.application.command.typesetting.enums.TypesettingSourceType;
import com.mes.application.command.typesetting.layout.NormalizedFormeLayoutBuildService;
import com.mes.application.command.typesetting.layout.NormalizedFormeProperties;
import com.mes.application.dto.req.typesetting.GangedFormeInput;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingSequenceUsageType;
import com.mes.domain.manufacturer.typesetting.service.TypesettingSequencePoolService;
import com.mes.domain.manufacturer.typesetting.service.TypesettingService;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import com.piliofpala.craftstudio.shared.infra.cloud.platforms.alicloud.AliCloudAuthService;
import com.piliofpala.craftstudio.shared.application.product.mtoproduct.dto.MTOProductSpecDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NormalizedFormeGenerationTest {
    @Mock private TypesettingService typesettings;
    @Mock private TypesettingResultService results;
    @Mock private TypesettingSequencePoolService sequences;
    @Mock private ProductionPieceService productionPieces;
    @Mock private RedisTemplate<String, Object> redis;
    @Mock private ValueOperations<String, Object> values;
    @Mock private ImgUtilClient graphics;
    @Mock private AliCloudAuthService ossAuth;
    @Mock private AlgorithmCoreApiService algorithm;
    @Mock private AppPrintingPlateService printingPlates;
    @InjectMocks private AppTypesettingService app;

    private final NormalizedFormeProperties formeProperties = new NormalizedFormeProperties();
    private TypesettingResultInfo board;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(app, "normalizedFormeLayoutBuildService", new NormalizedFormeLayoutBuildService());
        ReflectionTestUtils.setField(app, "normalizedFormeProperties", formeProperties);
        ReflectionTestUtils.setField(app, "generateFormeUrl",
                "https://mes.test/mes/api/manufacturerSide/typesetting/callback/generate_forme");
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), any(), anyLong(), eq(TimeUnit.MINUTES))).thenReturn(true);
        board = new TypesettingResultInfo();
        board.setId("board");
        board.setOrderId("ORDER-123");
        board.setParcelNumber(42);
        board.setTypesettingId("LAYOUT-RESULT-workflow");
        board.setManufacturerMetaId("factory");
        board.setLayoutMode(TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode());
        board.setBoardType("满版");
        board.setTemplateCode("2/3");
        board.setElement(new TypesettingElement());
        board.getElement().setNestedSvg("https://oss.test/nested.svg");
        board.getElement().setWidth(BigDecimal.valueOf(1200));
        board.getElement().setHeight(BigDecimal.valueOf(1600));
        when(results.findResultInfoById("board")).thenReturn(board);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void submitsSeparateFormeWithDocumentedMachiningAndPrintFields(boolean useConfiguredOptions) {
        if (useConfiguredOptions) {
            configureFormeOptions();
            ReflectionTestUtils.setField(app, "generateNormalizedFormeCallbackUrl",
                    "https://callback.test/api/manufacturerSide/test/callback/normalized_forme");
        }
        board.setStatus(TypesettingResultStatus.PENDING_FORME.getCode());
        board.setMarks(Map.of("original", "original.png"));
        MTOProductSpecDTO.ProcessParamDTO grid = setPartMachining();
        when(typesettings.reserveConfirmation(eq(board), eq(board.getStatus()), eq("confirm_in_progress"), eq("task")))
                .thenReturn(true);
        when(sequences.nextSequence("factory", TypesettingSequenceUsageType.PLT_FILE_NAME)).thenReturn(41, 42);
        when(graphics.render(eq("task"), eq("CIRCLE_TAG"), anyMap()))
                .thenReturn(new RemoteImage("horizontal", "https://oss.test/horizontal.png", 18897, 236));
        when(graphics.render("task", "TRANSFORM", Map.of("sourceTaskId", "horizontal", "angle", -90D, "cropWidth", 0)))
                .thenReturn(new RemoteImage("vertical", "https://oss.test/vertical.png", 236, 18897));

        RemoteGraphics.enter(graphics, "task");
        try {
            app.generateNormalizedForme("board");
        } finally {
            RemoteGraphics.exit();
        }

        verify(graphics).render(eq("task"), eq("CIRCLE_TAG"), argThat(parameters ->
                parameters.get("elementA").equals("42  17号箱  ORDER-123  2/3")
                        && parameters.get("qrDataUri").equals("qr-content:NDEucGx0")
                        && parameters.get("stripHeight").equals(BigDecimal.valueOf(20))
                        && parameters.get("stripWidth").equals(BigDecimal.valueOf(1600))));
        ArgumentCaptor<NormalizedFormeGenerationRequest> submitted =
                ArgumentCaptor.forClass(NormalizedFormeGenerationRequest.class);
        var operations = inOrder(typesettings, algorithm);
        operations.verify(typesettings).updateTypesetting(board);
        operations.verify(algorithm).generateNormalizedFormeAsync(submitted.capture());
        verifyNoMoreInteractions(algorithm);
        NormalizedFormeGenerationRequest request = submitted.getValue();
        assertThat(request.getForme().getSvgUrl()).isEqualTo("https://oss.test/nested.svg");
        assertThat(request.getForme().getMargin().getLeft()).isEqualTo(20);
        assertThat(request.getForme().getMargin().getRight()).isZero();
        assertThat(request.getForme().getMargin().getTop()).isZero();
        assertThat(request.getForme().getMargin().getBottom()).isZero();
        assertThat(request.getForme().getMarks()).singleElement().satisfies(mark -> {
            assertThat(mark.getImg()).isEqualTo("https://oss.test/vertical.png");
            assertThat(mark.getSize().getWidth()).isEqualByComparingTo("20");
            assertThat(mark.getSize().getHeight()).isEqualByComparingTo("1600");
            assertThat(mark.getPosition().getX()).isZero();
            assertThat(mark.getPosition().getY()).isZero();
        });
        assertThat(request.getOutputs().getPlt().getObjectName()).isEqualTo(new FormeGenerationRequest.PltObjectName("41.plt", "42.plt"));
        assertThat(request.getCallbackConfig().getCallbackCustomValue().getId()).isEqualTo("board#task");
        String callbackBase = useConfiguredOptions ? "https://callback.test" : "https://mes.test/mes";
        assertThat(request.getCallbackConfig().getCallbackUrl()).isEqualTo(
                callbackBase + "/api/manufacturerSide/test/callback/normalized_forme");
        assertFormeOptions(request, useConfiguredOptions);
        assertThat(grid.get("xs")).isEqualTo(List.of(10));
        assertThat(board.getStatus()).isEqualTo(TypesettingResultStatus.CONFIRM_IN_PROGRESS.getCode());
        assertThat(board.getElement().getWidth()).isEqualByComparingTo("1200");
        assertThat(board.getMarks()).containsEntry("elementF", "https://oss.test/vertical.png")
                .containsEntry("original", "original.png");
    }

    @Test
    void createsOneFormeWithOneMarkPerSourceAndOnlyTheTopMarkHasThePlateQr() {
        TypesettingResultInfo lower = new TypesettingResultInfo();
        lower.setId("lower-result");
        lower.setOrderId("LOWER-ORDER");
        lower.setTemplateCode("2/2");
        lower.setBackFold(BackFold.TWO);
        lower.setElement(new TypesettingElement());
        lower.getElement().setWidth(BigDecimal.valueOf(1200));
        lower.getElement().setHeight(BigDecimal.valueOf(1000));
        TypesettingResultInfo upper = new TypesettingResultInfo();
        upper.setId("upper-result");
        upper.setOrderId("UPPER-ORDER");
        upper.setTemplateCode("1/1");
        upper.setBackFold(BackFold.NONE);
        upper.setElement(new TypesettingElement());
        upper.getElement().setWidth(BigDecimal.valueOf(1200));
        upper.getElement().setHeight(new BigDecimal("800.003"));
        var input = new GangedFormeInput("https://oss.test/ganged.svg", BigDecimal.valueOf(1200),
                new BigDecimal("1800.003"), List.of(
                new GangedFormeInput.Section(lower.getId(), "lower-group", new BigDecimal("800.003"), new BigDecimal("500.5")),
                new GangedFormeInput.Section(upper.getId(), "upper-group", BigDecimal.ZERO, BigDecimal.valueOf(500))));
        var decoded = JSON.parseObject(JSON.toJSONString(Map.of("ganging", input)))
                .getObject("ganging", GangedFormeInput.class);
        assertThat(decoded).isEqualTo(input);

        var stored = new AtomicReference<TypesettingResultInfo>();
        when(results.findResultInfoById("board")).thenAnswer(call -> stored.get());
        when(results.add(any())).thenAnswer(call -> {
            var result = call.<TypesettingResultInfo>getArgument(0);
            stored.set(result);
            return result;
        });
        when(results.findGangingSourceInfos("factory", List.of(lower.getId(), upper.getId())))
                .thenReturn(List.of(lower, upper));
        when(results.resolveGangingParcelNumber(eq(lower), any())).thenReturn(42);
        when(results.resolveGangingParcelNumber(eq(upper), any())).thenReturn(77);
        when(typesettings.reserveConfirmation(any(TypesettingResultInfo.class), eq("pending_forme"),
                eq("confirm_in_progress"), eq("task"))).thenReturn(true);
        when(sequences.nextSequence("factory", TypesettingSequenceUsageType.PLT_FILE_NAME)).thenReturn(41, 42);
        when(graphics.render(eq("task"), eq("CIRCLE_TAG"), anyMap()))
                .thenReturn(new RemoteImage("horizontal", "https://oss.test/horizontal.png", 6000, 236));
        when(graphics.render("task", "TRANSFORM", Map.of("sourceTaskId", "horizontal", "angle", -90D, "cropWidth", 0)))
                .thenReturn(new RemoteImage("vertical", "https://oss.test/vertical.png", 236, 6000));

        RemoteGraphics.enter(graphics, "task");
        try {
            app.generateGangedForme("board", "factory", decoded);
        } finally {
            RemoteGraphics.exit();
        }

        verify(graphics).render(eq("task"), eq("CIRCLE_TAG"), argThat(parameters ->
                "42  17号箱  LOWER-ORDER  2/2".equals(parameters.get("elementA"))
                        && !parameters.containsKey("qrDataUri")));
        verify(graphics).render(eq("task"), eq("CIRCLE_TAG"), argThat(parameters ->
                "77  17号箱  UPPER-ORDER  1/1".equals(parameters.get("elementA"))
                        && "qr-content:NDEucGx0".equals(parameters.get("qrDataUri"))));
        verify(sequences, times(2)).nextSequence("factory", TypesettingSequenceUsageType.PLT_FILE_NAME);

        var request = ArgumentCaptor.forClass(NormalizedFormeGenerationRequest.class);
        verify(algorithm).generateNormalizedFormeAsync(request.capture());
        assertThat(request.getValue().getForme().getMargin().getLeft()).isEqualTo(20);
        assertThat(request.getValue().getForme().getMarks()).hasSize(2);
        assertThat(request.getValue().getForme().getMachiningMode().getFlip().getAxis()).isEqualTo("x");
        var global = request.getValue().getForme().getMachiningManifest().globalMachining();
        assertThat(global.getItems()).singleElement().satisfies(slot -> {
            assertThat(slot.getMachiningType()).isEqualTo("SLOT");
            assertThat(slot.getKnife()).isEqualTo("SP11");
            assertThat(slot.getParams().getFirst().getLines()).singleElement().satisfies(line -> {
                assertThat(line.getStart().getX()).isZero();
                assertThat(line.getStart().getY()).isEqualByComparingTo("1300.003");
                assertThat(line.getEnd().getX()).isEqualByComparingTo("1200");
                assertThat(line.getEnd().getY()).isEqualByComparingTo("1300.003");
            });
        });
        var firstMark = request.getValue().getForme().getMarks().getFirst();
        var secondMark = request.getValue().getForme().getMarks().getLast();
        assertThat(firstMark.getPosition().getX()).isZero();
        assertThat(firstMark.getPosition().getY()).isEqualTo(800);
        assertThat(firstMark.getSize().getWidth()).isEqualByComparingTo("20");
        assertThat(firstMark.getSize().getHeight()).isEqualByComparingTo("500.5");
        assertThat(secondMark.getPosition().getY()).isZero();
        assertThat(secondMark.getSize().getHeight()).isEqualByComparingTo("500");
        assertThat(request.getValue().getOutputs().getPlt().getObjectName())
                .isEqualTo(new FormeGenerationRequest.PltObjectName("41.plt", "42.plt"));
        assertThat(stored.get().getTypesettingCells()).extracting(TypesettingSourceCell::getSourceId)
                .containsExactly(lower.getId(), upper.getId());
        assertThat(stored.get().getMarks()).containsOnlyKeys("ganging:lower-group", "ganging:upper-group");
        assertThat(stored.get().getOrderId()).isNull();
    }

    private MTOProductSpecDTO.ProcessParamDTO setPartMachining() {
        TypesettingSourceCell cell = new TypesettingSourceCell();
        cell.setSourceType(TypesettingSourceType.PART.getCode());
        cell.setSourceId("part-1");
        board.setTypesettingCells(List.of(cell));

        MTOProductSpecDTO.ProcessParamDTO grid = new MTOProductSpecDTO.ProcessParamDTO();
        grid.put("xs", List.of(10));
        grid.put("ys", List.of(6));
        MTOProductSpecDTO.ProcessParamConfigDTO config = new MTOProductSpecDTO.ProcessParamConfigDTO();
        config.setParam(grid);
        ProcedureFlowNode node = new ProcedureFlowNode();
        node.setNodeName("小块裁切");
        node.setParamConfigs(List.of(config));
        ProcedureFlow flow = new ProcedureFlow();
        flow.setNodes(List.of(node));
        ProductionPiece part = new ProductionPiece();
        part.setId("part-1");
        part.setProcedureFlow(flow);
        when(productionPieces.findByIds(Set.of("part-1"))).thenReturn(Map.of("part-1", part));
        return grid;
    }

    private void configureFormeOptions() {
        var settings = new MapConfigurationPropertySource();
        String prefix = "typesetting.normalized-forme";
        Map.ofEntries(
                Map.entry("global-machining.items[0].machining-type", "CUTTING"),
                Map.entry("global-machining.items[0].knife", "SP7"),
                Map.entry("global-machining.items[0].params[0].type", "GRID"),
                Map.entry("global-machining.items[0].params[0].xs", List.of(100, 200)),
                Map.entry("global-machining.items[0].params[0].ys", List.of(60, 120)),
                Map.entry("global-machining.items[0].params[1].type", "LINES"),
                Map.entry("global-machining.items[0].params[1].lines[0].start.x", 22),
                Map.entry("global-machining.items[0].params[1].lines[0].start.y", 12),
                Map.entry("global-machining.items[0].params[1].lines[0].end.x", 220),
                Map.entry("global-machining.items[0].params[1].lines[0].end.y", 12),
                Map.entry("machining-mode.expand.x", 200),
                Map.entry("machining-mode.translation.x", 200),
                Map.entry("machining-mode.rotation", 90),
                Map.entry("machining-mode.flip.axis", "y"),
                Map.entry("print-mode.expand.x", 200),
                Map.entry("print-mode.expand.y", 100))
                .forEach((name, value) -> settings.put(prefix + "." + name, value));
        new Binder(settings).bind(prefix, Bindable.ofInstance(formeProperties)).get();
    }

    private void assertFormeOptions(NormalizedFormeGenerationRequest request, boolean useConfiguredOptions) {
        JsonNode body = JsonMapper.builder().build().valueToTree(request);
        JsonNode forme = body.path("forme");
        JsonNode partItems = forme.at("/machiningManifest/items");
        assertThat(partItems.size()).isEqualTo(1);
        assertThat(partItems.at("/0/compId").asString()).isEqualTo("part-1");
        assertThat(partItems.at("/0/compType").asString()).isEqualTo("PART");
        assertThat(partItems.at("/0/machiningType").asString()).isEqualTo("CUTTING");
        assertThat(partItems.at("/0/knife").asString()).isEqualTo("SP7");
        assertThat(partItems.at("/0/param/type").asString()).isEqualTo("GRID");
        assertThat(partItems.at("/0/param/xs/0").asInt()).isEqualTo(100);
        assertThat(partItems.at("/0/param/ys/0").asInt()).isEqualTo(60);
        JsonNode globalItems = forme.at("/machiningManifest/globalMachining/items");
        assertThat(globalItems.isArray()).isTrue();
        assertThat(globalItems.size()).isEqualTo(useConfiguredOptions ? 2 : 1);
        JsonNode slot = globalItems.get(globalItems.size() - 1);
        assertThat(slot.path("machiningType").asString()).isEqualTo("SLOT");
        assertThat(slot.path("knife").asString()).isEqualTo("SP11");
        assertThat(slot.at("/params/0/type").asString()).isEqualTo("LINES");
        assertThat(slot.at("/params/0/xs").isMissingNode()).isTrue();
        assertThat(slot.at("/params/0/lines").size()).isEqualTo(1);
        assertThat(slot.at("/params/0/lines/0/start/x").asInt()).isZero();
        assertThat(slot.at("/params/0/lines/0/start/y").asInt()).isEqualTo(800);
        assertThat(slot.at("/params/0/lines/0/end/x").asInt()).isEqualTo(1200);
        assertThat(slot.at("/params/0/lines/0/end/y").asInt()).isEqualTo(800);
        assertThat(formeProperties.getGlobalMachining().getItems()).hasSize(useConfiguredOptions ? 1 : 0);
        assertThat(forme.at("/machiningMode/rotation").asInt()).isEqualTo(useConfiguredOptions ? 90 : 0);
        assertThat(forme.at("/machiningMode/microJoint").asBoolean()).isTrue();
        assertThat(forme.at("/printMode/expand/y").asInt()).isEqualTo(useConfiguredOptions ? 100 : 0);
        if (useConfiguredOptions) {
            assertThat(globalItems.at("/0/machiningType").asString()).isEqualTo("CUTTING");
            assertThat(globalItems.at("/0/knife").asString()).isEqualTo("SP7");
            assertThat(globalItems.at("/0/params/0/type").asString()).isEqualTo("GRID");
            assertThat(globalItems.at("/0/params/0/xs/1").asInt()).isEqualTo(200);
            assertThat(globalItems.at("/0/params/0/lines").isMissingNode()).isTrue();
            assertThat(globalItems.at("/0/params/1/type").asString()).isEqualTo("LINES");
            assertThat(globalItems.at("/0/params/1/lines/0/end/x").asInt()).isEqualTo(220);
            assertThat(globalItems.at("/0/params/1/xs").isMissingNode()).isTrue();
            assertThat(forme.at("/machiningMode/expand/x").asInt()).isEqualTo(200);
            assertThat(forme.at("/machiningMode/translation/x").asInt()).isEqualTo(200);
            assertThat(forme.at("/machiningMode/flip/axis").asString()).isEqualTo("y");
        } else {
            assertThat(forme.at("/machiningMode/flip/axis").asString()).isEqualTo("x");
        }
    }

    @Test
    void anIncompleteFormeCallbackRestoresTheReservationWithoutSavingAPlate() {
        board.setStatus(TypesettingResultStatus.CONFIRM_IN_PROGRESS.getCode());
        board.setConfirmationWorkflowId("task");
        board.setConfirmationPreviousStatus(TypesettingResultStatus.PENDING_FORME.getCode());
        board.setRemark("FORME_OP:NORMALIZED");
        FormeGenerationResponse incomplete = new FormeGenerationResponse();
        setNestedCallbackId(incomplete, "board#task");
        incomplete.setStatus("success");

        app.handleNormalizedFormeCallback(incomplete);

        verify(typesettings).restoreConfirmation(eq(board), eq("task"), contains("未返回完整"));
        verify(results, never()).saveNormalizedPlate(any(), any(), any());
        verify(results, never()).hasPendingGanging(anyString(), anyString());
    }

    @ParameterizedTest
    @CsvSource({"2/3, false, false, true, WAITING", "2/3, false, false, false, PENDING_GROUPING",
            "1/1, true, false, false, PENDING_GROUPING", "1/1, false, false, true, WAITING",
            "1/1, false, true, true, PENDING_GROUPING"})
    void callbackWritesExpandedPlateWithStatusBasedOnTheOrder(String templateCode, boolean singleBoard, boolean ganged,
                                                               boolean pendingGanging, PrintingPlateStatus expected) {
        board.setStatus(TypesettingResultStatus.CONFIRM_IN_PROGRESS.getCode());
        board.setConfirmationWorkflowId("task");
        board.setRemark("FORME_OP:NORMALIZED");
        board.setTemplateCode(templateCode);
        board.setSingleBoard(singleBoard);
        if (ganged) {
            board.setOrderId(null);
            board.setGangedSections(List.of(new GangedFormeSection("upper", "group", BigDecimal.ZERO,
                    BigDecimal.valueOf(500), "UPPER-ORDER", 77, "1/1")));
        }
        if (!singleBoard && !ganged) {
            when(results.hasPendingGanging("factory", "ORDER-123")).thenReturn(pendingGanging);
        }
        FormeGenerationResponse response = new FormeGenerationResponse();
        response.setId("board#task");
        setNestedCallbackId(response, "board#previous-attempt");
        response.setStatus("success");
        FormeGenerationResponse.Result files = new FormeGenerationResponse.Result();
        ReflectionTestUtils.setField(app, "ossBucket", "bucket");
        ReflectionTestUtils.setField(app, "ossEndpoint", "oss.test");
        files.setFormeSvg("printingplate/board.svg");
        files.setJson("printingplate/board.json");
        files.setPlt(new FormeGenerationResponse.PltObjectName("printingplate/41.plt", "printingplate/42.plt"));
        response.setResult(files);

        app.handleNormalizedFormeCallback(response);

        verify(results).saveNormalizedPlate(board, expected, "task");
        verify(printingPlates).groupAfterNormalizedForme(board);
        if (singleBoard || ganged) {
            verify(results, never()).hasPendingGanging(anyString(), anyString());
        }
        verifyNoInteractions(typesettings, algorithm, graphics);
        assertThat(board.getElement().getWidth()).isEqualByComparingTo("1220");
        assertThat(board.getElement().getHeight()).isEqualByComparingTo("1600");
        assertThat(board.getElement().getFormeSvg()).isEqualTo("https://bucket.oss.test/printingplate/board.svg");
        assertThat(board.getElement().getJson()).isEqualTo("https://bucket.oss.test/printingplate/board.json");
        assertThat(board.getElement().getPlt().getNormal()).isEqualTo("https://bucket.oss.test/printingplate/41.plt");
        assertThat(board.getElement().getPlt().getReverse()).isEqualTo("https://bucket.oss.test/printingplate/42.plt");
    }

    private void setNestedCallbackId(FormeGenerationResponse response, String id) {
        FormeGenerationResponse.CallbackCustomValue value = new FormeGenerationResponse.CallbackCustomValue();
        value.setId(id);
        FormeGenerationResponse.CallbackConfig callback = new FormeGenerationResponse.CallbackConfig();
        callback.setCallbackCustomValue(value);
        response.setCallbackConfig(callback);
    }

    @Test
    void successfulCallbackCanResumeGroupingAfterTheLayoutWasAlreadyCompleted() {
        board.setStatus(TypesettingResultStatus.COMPLETED.getCode());
        var callback = new FormeGenerationResponse();
        callback.setId("board#task");
        callback.setStatus("success");

        app.handleNormalizedFormeCallback(callback);

        verify(printingPlates).groupAfterNormalizedForme(board);
        verify(results, never()).saveNormalizedPlate(any(), any(), any());
    }
}
