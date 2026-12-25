package com.mes.application.command.typesetting;

import com.alibaba.fastjson2.JSON;
import com.mes.application.command.api.AlgorithmCoreApiService;
import com.mes.application.command.api.req.NestingRequest;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest;
import com.mes.application.command.api.resp.FormeGenerationResponse;
import com.mes.application.command.api.resp.NestingResponse;
import com.mes.application.command.graphics.ImgUtilClient;
import com.mes.application.command.graphics.RemoteGraphics;
import com.mes.application.command.graphics.RemoteImage;
import com.mes.application.command.printingPlate.AppPrintingPlateService;
import com.mes.application.command.typesetting.layout.NormalizedFormeLayoutBuildService;
import com.mes.application.command.typesetting.layout.NormalizedFormeProperties;
import com.mes.application.command.typesetting.layout.QrLayoutRedoResolver;
import com.mes.application.command.typesetting.strategy.policy.DoubleSideMountingManifestPolicy;
import com.mes.application.dto.req.typesetting.GangedFormeInput;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;
import com.mes.domain.manufacturer.productionPiece.entity.MirrorConfig;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesetting.service.TypesettingSequencePoolService;
import com.mes.domain.manufacturer.typesetting.service.TypesettingService;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.domain.manufacturer.typesettingResult.vo.BoardParcel;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import com.piliofpala.craftstudio.shared.infra.cloud.platforms.alicloud.AliCloudAuthService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;

class NormalizedMirrorTest {
    @Test
    void timeoutUsesOriginalResultGeometryAndPassesTheOriginalParcelToBothFaces() {
        var service = spy(new AppTypesettingService());
        var results = mock(TypesettingResultService.class);
        setField(service, "typesettingResultService", results);
        doNothing().when(service).generateNormalizedForme("expanded");
        var source = board("source");
        source.setBoardType(TypesettingResult.REMAINDER_BOARD);
        source.setCreateTime(new Date(0));
        source.setSingleBoard(true);
        source.setBackFold(BackFold.FOUR_VERTICAL);
        source.setBoardParcel(new BoardParcel(1, 1, 400, 1000, 20, 0, 1, "box"));
        source.getElement().setWidth(BigDecimal.valueOf(1200));
        source.getElement().setHeight(BigDecimal.valueOf(800));
        when(results.findGangingSourceInfos("factory", List.of("source"))).thenReturn(List.of(source));
        when(results.resolveGangingParcelNumber(same(source), any())).thenReturn(37);
        var section = new GangedFormeInput.Section("source", "g", BigDecimal.ZERO, BigDecimal.valueOf(800));
        var input = new GangedFormeInput("expanded.svg", BigDecimal.valueOf(1200), BigDecimal.valueOf(1600),
                List.of(section), "mirror.svg", List.of(section));
        service.generateGangedForme("expanded", "factory", input);
        var saved = ArgumentCaptor.forClass(TypesettingResultInfo.class);
        verify(results).add(saved.capture());
        var full = saved.getValue();
        assertEquals(TypesettingResult.REMAINDER_BOARD, full.getBoardType());
        assertEquals(TypesettingResultStatus.PENDING_FORME.getCode(), full.getStatus());
        assertEquals(1, full.getTypesettingCells().size());
        assertEquals("source", full.getTypesettingCells().getFirst().getSourceId());
        assertEquals(full.getGangedSections(), full.getMirrorSections());
        assertEquals(37, full.getGangedSections().getFirst().parcelNumber());
        assertEquals(source.getBoardParcel(), full.getGangedSections().getFirst().boardParcel());
        assertEquals(BigDecimal.valueOf(800), source.getElement().getHeight());
        assertEquals(BigDecimal.valueOf(800), full.getElement().getHeight());
        assertEquals("front.svg", full.getElement().getNestedSvg());
        assertEquals("back.svg", full.getElement().getNestedMirrorSvg());
        assertEquals(BigDecimal.ZERO, full.getGangedSections().getFirst().topMm());
        verify(service).generateNormalizedForme("expanded");
    }

    @Test
    void directFormeUsesOriginalSizeOnlyAfterWait() {
        var source = board("old");
        source.setCreateTime(new Date(0));
        source.setPendingGangingSince(new Date(10));
        source.getElement().setNestedMirrorSvg(null);
        source.getElement().setHeight(new BigDecimal("1600.001"));
        assertThrows(IllegalArgumentException.class, () ->
                AppTypesettingService.directFormeInput(source, new Date(120_009)));
        var input = AppTypesettingService.directFormeInput(source, new Date(120_010));
        assertEquals(new BigDecimal("1600.001"), input.getHeightMm());
        assertEquals(input.getHeightMm(), input.getSections().getFirst().getHeightMm());
        assertNull(input.getMirrorSections());
        source.getElement().setHeight(new BigDecimal("2400.001"));
        assertThrows(IllegalArgumentException.class, () ->
                AppTypesettingService.directFormeInput(source, new Date(120_010)));
    }

    @Test
    void mixedManifestOnlySendsMirrorForCorrespondingPieceAndChecksEachBoard() {
        var a = new ProductionPiece();
        a.setId("a");
        var b = new ProductionPiece();
        b.setId("b");
        var flow = new ProcedureFlow();
        var node = new ProcedureFlowNode();
        node.setNodeName("双面喷");
        flow.setNodes(List.of(node));
        b.setProcedureFlow(flow);
        var pieces = List.of(a, b);
        assertThrows(IllegalArgumentException.class, () -> AppTypesettingService.validateNormalizedMirrorImages(pieces));
        var config = new MirrorConfig();
        config.setImg("back.png");
        b.setMirrorConfigs(List.of(config));
        AppTypesettingService.validateNormalizedMirrorImages(pieces);

        var manifest = new NestingRequest.NestManifest();
        manifest.setNorm(true);
        var single = new NestingRequest.Element();
        single.setId("a");
        var both = new NestingRequest.Element();
        both.setId("marked-nesting-b");
        manifest.setElements(List.of(single, both));
        var policy = new DoubleSideMountingManifestPolicy();
        b.setProcedureFlow(null);
        assertTrue(policy.matches(manifest, pieces, List.of()));
        policy.apply(manifest, pieces, List.of());
        assertNull(single.getMirrorConfig());
        assertEquals("back.png", both.getMirrorConfig().get("b").getImg());

        var first = new NestingResponse.Result();
        var second = new NestingResponse.Result();
        var boards = List.of(List.of(cell("a")), List.of(cell("a"), cell("b")));
        assertThrows(IllegalArgumentException.class, () -> AppTypesettingService.validateMirrorResults(
                List.of(first, second), boards, Set.of("b")));
        second.setMirrorNestedSvg("mirror.svg");
        AppTypesettingService.validateMirrorResults(List.of(first, second), boards, Set.of("b"));
        assertFalse(boards.getLast().getFirst().getMirrorRequired());
        assertTrue(boards.getLast().getLast().getMirrorRequired());
    }

    @Test
    void mixedGangingKeepsOffsetsAndDoesNotClaimSourcesOrLabelBlankSectionsTwice() {
        var single = board("single");
        single.getElement().setNestedMirrorSvg(null);
        var both = board("both");
        var front = board("joined");
        var sections = List.of(new GangedFormeSection("single", "s", BigDecimal.ZERO, BigDecimal.TEN, "o1", 1, "1/1"),
                new GangedFormeSection("both", "b", BigDecimal.TEN, BigDecimal.TEN, "o2", 2, "1/1"));
        var input = new GangedFormeInput();
        input.setMirrorSvgUrl("back.svg");
        input.setMirrorSections(List.of(new GangedFormeInput.Section("single", "blank", BigDecimal.ZERO, BigDecimal.TEN),
                new GangedFormeInput.Section("both", "actual", BigDecimal.TEN, BigDecimal.ONE)));
        front.setGangedSections(sections);
        front.setMirrorSections(AppTypesettingService.mirrorSections(input, List.of(single, both), sections));
        front.setTypesettingCells(List.of(cell("single"), cell("both")));
        var mirror = AppTypesettingService.newNormalizedMirror(front);
        assertNull(mirror.getGangedSections());
        assertEquals(List.of(new GangedFormeSection("both", "actual", BigDecimal.TEN, BigDecimal.ONE, "o2", 2, "1/1")),
                mirror.getMirrorSections());
        assertEquals(List.of(cell("both")), mirror.getTypesettingCells());
        assertEquals(sections, front.getGangedSections());
        input.setMirrorSvgUrl(null);
        assertThrows(IllegalArgumentException.class, () -> AppTypesettingService.mirrorSections(input, List.of(single, both), sections));
    }

    @ParameterizedTest
    @CsvSource({"false,NONE,1000", "false,NONE,1030", "true,NONE,1200", "true,FOUR_VERTICAL,1200",
            "false,TWO,1200", "true,TWO,1200", "false,TWO,1000", "true,TWO,1000",
            "false,NONE,1230", "true,NONE,1260"})
    @SuppressWarnings("unchecked")
    void submitsTwoIndependentFilesAndRetriesOnlyUnfinishedSide(boolean ganged, BackFold fold, int width) {
        var service = new AppTypesettingService();
        var results = mock(TypesettingResultService.class);
        var layouts = mock(TypesettingService.class);
        var api = mock(AlgorithmCoreApiService.class);
        var builder = new NormalizedFormeLayoutBuildService(null, results, mock(QrLayoutRedoResolver.class));
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class, RETURNS_DEEP_STUBS);
        when(redis.opsForValue().setIfAbsent(anyString(), any(), anyLong(), eq(TimeUnit.MINUTES))).thenReturn(true);
        setField(service, "redisTemplate", redis);
        setField(service, "typesettingResultService", results);
        setField(service, "domainTypesettingService", layouts);
        setField(service, "algorithmCoreApiService", api);
        setField(service, "aliCloudAuthService", mock(AliCloudAuthService.class));
        setField(service, "normalizedFormeLayoutBuildService", builder);
        var sequences = mock(TypesettingSequencePoolService.class);
        when(sequences.nextSequence(eq("factory"), any())).thenReturn(123, 124, 125, 126, 127, 128);
        setField(service, "typesettingSequencePoolService", sequences);
        var properties = new NormalizedFormeProperties();
        if (fold == BackFold.FOUR_VERTICAL) {
            properties.getMachiningMode().getExpand().setX(BigDecimal.TEN);
            properties.getMachiningMode().getTranslation().setX(BigDecimal.valueOf(3));
            properties.getMachiningMode().getExpand().setY(BigDecimal.TEN);
            properties.getMachiningMode().getTranslation().setY(BigDecimal.TWO);
        }
        setField(service, "normalizedFormeProperties", properties);
        setField(service, "generateNormalizedFormeCallbackUrl", "https://callback.test");
        setField(service, "appPrintingPlateService", mock(AppPrintingPlateService.class));
        when(layouts.reserveConfirmation(any(TypesettingResultInfo.class), anyString(), anyString(), anyString())).thenReturn(true);
        var front = board("a");
        front.getElement().setWidth(BigDecimal.valueOf(width));
        var pieces = mock(ProductionPieceService.class);
        setField(service, "productionPieceService", pieces);
        var part = new ProductionPiece();
        part.setId("part");
        part.setProductionPieceId("business-number");
        part.setProcedureFlow(JSON.parseObject("""
                {"nodes":[
                  {"nodeName":"小块裁切","paramConfigs":[{"param":{"type":"GRID","xs":[2.5],"ys":[3]}}]},
                  {"nodeName":"反面开槽","paramConfigs":[{"param":{
                  "type":"LINES","processParamMetaSnapshot":{"presetType":"BACK_SLOT"},
                  "lines":[
                    {"start":{"x":{"$numberDecimal":"25.0"},"y":0},"end":{"x":25,"y":{"$numberDecimal":"49.99"}}},
                    {"start":{"x":12.5,"y":0},"end":{"x":12.5,"y":49.99}}
                  ]}}]}]}
                """, ProcedureFlow.class));
        var frontOnly = new ProductionPiece();
        frontOnly.setId("front-only");
        var slots = new ProcedureFlow();
        slots.setNodes(List.of(part.getProcedureFlow().getNodes().getLast()));
        frontOnly.setProcedureFlow(slots);
        var plain = new ProductionPiece();
        plain.setId("plain");
        var frontIds = Set.of("part", "plain", "front-only");
        var mirrorIds = Set.of("part", "plain");
        when(pieces.findByIds(frontIds)).thenReturn(Map.of("front-only", frontOnly, "plain", plain, "part", part));
        when(pieces.findByIds(mirrorIds)).thenReturn(Map.of("plain", plain, "part", part));
        var sourceCell = cell("part");
        sourceCell.setSourceType("PRODUCTION_PIECE");
        var singleCell = cell("front-only");
        singleCell.setSourceType("PRODUCTION_PIECE");
        singleCell.setMirrorRequired(false);
        var plainCell = cell("plain");
        plainCell.setSourceType("PRODUCTION_PIECE");
        if (ganged) {
            var firstSource = board("s1");
            firstSource.setBoardType(TypesettingResult.REMAINDER_BOARD);
            firstSource.setTemplateCode("2/2");
            firstSource.setTypesettingCells(List.of(singleCell, plainCell));
            var second = board("s2");
            second.setTypesettingCells(List.of(sourceCell, sourceCell));
            second.setBoardType(TypesettingResult.REMAINDER_BOARD);
            second.setBackFold(fold);
            second.setSingleBoard(false);
            second.setTemplateCode(fold == BackFold.FOUR_VERTICAL ? "1/1" : "2/2");
            second.getElement().setWidth(front.getElement().getWidth());
            second.getElement().setHeight(BigDecimal.valueOf(800));
            firstSource.getElement().setWidth(second.getElement().getWidth());
            front.getElement().setHeight(BigDecimal.valueOf(810));
            var sections = List.of(
                    new GangedFormeSection("s1", "g1", BigDecimal.ZERO, BigDecimal.TEN, "o1", 1, firstSource.getTemplateCode()),
                    new GangedFormeSection("s2", "g1", BigDecimal.TEN, second.getElement().getHeight(),
                            "o2", 2, second.getTemplateCode()));
            front.setMarks(Map.of("ganging:g1", "old.png", "marker", "keep.png"));
            front.setGangedSections(sections);
            front.setMirrorSections(sections);
            front.setTypesettingCells(List.of(cell("s1"), cell("s2")));
            when(results.findGangingSourceInfos("factory", List.of("s1", "s2")))
                    .thenReturn(List.of(firstSource, second));
        } else {
            front.setBackFold(fold);
            front.getElement().setHeight(BigDecimal.valueOf(1600));
            front.setTypesettingCells(List.of(singleCell, plainCell, sourceCell, sourceCell));
        }
        when(results.findResultInfoById("a")).thenReturn(front);
        when(results.add(any())).thenAnswer(call -> call.getArgument(0));
        if (!ganged) {
            front.setTemplateCode("1/2");
        }
        var labels = generateWithLabels(service, "initial");
        assertEquals(List.of("123.plt", "125.plt"), labels);
        var added = ArgumentCaptor.forClass(TypesettingResultInfo.class);
        verify(results).add(added.capture());
        var back = added.getValue();
        assertEquals("batch-Mirror", back.getTypesettingId());
        if (ganged) {
            for (var face : List.of(front, back)) {
                assertTrue(face.getMarks().keySet().containsAll(List.of("ganging:s1", "ganging:s2")));
                assertFalse(face.getMarks().containsKey("ganging:g1"));
            }
            assertEquals("keep.png", front.getMarks().get("marker"));
        }
        var requests = ArgumentCaptor.forClass(NormalizedFormeGenerationRequest.class);
        verify(api, times(2)).generateNormalizedFormeAsync(requests.capture());
        var first = requests.getAllValues().getFirst();
        var last = requests.getValue();
        assertEquals("front.svg", first.getForme().getSvgUrl());
        assertEquals("back.svg", last.getForme().getSvgUrl());
        var mapper = new JsonMapper();
        for (var request : requests.getAllValues()) {
            var forme = mapper.valueToTree(request).path("forme");
            assertEquals(270, forme.at("/printMode/rotation").intValue());
            assertTrue(forme.at("/printMode/expand/x").isNumber());
            assertEquals(BigDecimal.ZERO, request.getForme().getMachiningMode().getRotation());
            int expandX = Math.max(15, 1245 - width);
            int left = request == first ? 15 : expandX - 15;
            int top = 0;
            var anchors = forme.path("anchorPoints");
            assertTrue(anchors.isArray());
            assertEquals(request == first ? 1 : 0, anchors.size());
            if (request == first) {
                assertEquals("SP9", anchors.at("/0/type").asString());
                assertEquals("basetag-circle.png", anchors.at("/0/img").asString());
                assertTrue(anchors.at("/0/svg").asString().endsWith("/basetag/basetag-circle.svg"));
                assertEquals(1, anchors.at("/0/size/width").intValue());
                assertEquals(1, anchors.at("/0/size/height").intValue());
                assertEquals(0, anchors.at("/0/position/x").intValue());
                assertEquals(0, anchors.at("/0/position/y").intValue());
            }
            assertEquals(4, forme.path("margin").size());
            assertEquals(left, forme.at("/margin/left").intValue());
            assertEquals(expandX - left, forme.at("/margin/right").intValue());
            assertEquals(top, forme.at("/margin/top").intValue());
            assertEquals(0, forme.at("/margin/bottom").intValue());
            assertEquals(0, forme.at("/machiningMode/expand/x").intValue());
            assertEquals(0, forme.at("/machiningMode/translation/x").intValue());
            assertEquals("x", forme.at("/machiningMode/flip/axis").asString());
            var marks = forme.path("marks");
            assertEquals(ganged ? 2 : 1, marks.size());
            for (int i = 0; i < marks.size(); i++) {
                var label = marks.get(i);
                assertEquals(15, label.at("/size/width").intValue());
                assertEquals(request == first ? left - 15 : left + width, label.at("/position/x").intValue());
                assertEquals(top + (i == 0 ? 0 : 10), label.at("/position/y").intValue());
            }
            var items = forme.at("/machiningManifest/globalMachining/items");
            assertEquals(fold == BackFold.NONE ? 0 : 1, items.size());
            var lines = items.at("/0/params/0/lines");
            if (fold == BackFold.TWO) {
                assertEquals("SP12", items.at("/0/knife").asString());
                assertEquals(1, lines.size());
                assertEquals(left, lines.at("/0/start/x").intValue());
                assertEquals(left + width, lines.at("/0/end/x").intValue());
                assertEquals(ganged ? 410 : 800, lines.at("/0/start/y").intValue());
                assertEquals(ganged ? 410 : 800, lines.at("/0/end/y").intValue());
            }
            if (fold == BackFold.FOUR_VERTICAL) {
                assertEquals(0, forme.at("/machiningMode/expand/y").intValue());
                assertEquals(0, forme.at("/machiningMode/translation/y").intValue());
                assertEquals("SP12", items.at("/0/knife").asString());
                assertEquals("CUTTING", items.at("/0/machiningType").asString());
                assertEquals(4, lines.size());
                assertEquals(left + 297.5, lines.at("/0/start/x").doubleValue());
                assertEquals(left + 297.5, lines.at("/0/end/x").doubleValue());
                assertEquals(10, lines.at("/0/start/y").intValue());
                assertEquals(810, lines.at("/0/end/y").intValue());
            }
            var components = forme.at("/machiningManifest/items");
            assertEquals(request == first ? 3 : 2, components.size());
            assertEquals("part", components.at("/0/compId").asString());
            assertEquals("PART", components.at("/0/compType").asString());
            assertEquals("SP7", components.at("/0/knife").asString());
            assertEquals("GRID", components.at("/0/param/type").asString());
            assertEquals(25, components.at("/0/param/xs/0").intValue());
            assertFalse(components.at("/0/param").has("lines"));
            if (request == first) {
                assertEquals("front-only", components.at("/1/compId").asString());
                assertEquals("SP10", components.at("/1/knife").asString());
            }
            var procedure = components.get(components.size() - 1);
            assertEquals("part", procedure.path("compId").asString());
            assertEquals("SLOT", procedure.path("compType").asString());
            assertEquals("SLOT", procedure.path("machiningType").asString());
            assertEquals("SP10", procedure.path("knife").asString());
            assertFalse(procedure.has("params"));
            var param = procedure.path("param");
            assertEquals(2, param.size());
            assertEquals("LINES", param.path("type").asString());
            assertFalse(param.has("processParamMetaSnapshot"));
            assertEquals(2, param.path("lines").size());
            assertEquals(250, param.at("/lines/0/start/x").intValue());
            assertEquals(125, param.at("/lines/1/end/x").intValue());
            assertEquals(0, param.at("/lines/0/start/y").intValue());
            assertEquals(499.9, param.at("/lines/0/end/y").doubleValue());
        }
        assertNotEquals(first.getUploadConfig().getUploadPath(), last.getUploadConfig().getUploadPath());
        assertTrue(last.getCallbackConfig().getCallbackCustomValue().getId().startsWith("a-Mirror#"));
        when(results.findResultInfoById("a-Mirror")).thenReturn(back);
        front.setStatus(TypesettingResultStatus.COMPLETED.getCode());
        back.setStatus(TypesettingResultStatus.PENDING_FORME.getCode());
        back.setConfirmationWorkflowId(null);
        assertEquals(List.of("127.plt"), generateWithLabels(service, "retry"));
        verify(api, times(3)).generateNormalizedFormeAsync(requests.capture());
        assertEquals("back.svg", requests.getValue().getForme().getSvgUrl());
        assertEquals(last.getForme().getMargin(), requests.getValue().getForme().getMargin());
        assertEquals(last.getForme().getMachiningMode(), requests.getValue().getForme().getMachiningMode());
        assertEquals(last.getForme().getMarks(), requests.getValue().getForme().getMarks());
        assertEquals(last.getForme().getMachiningManifest(), requests.getValue().getForme().getMachiningManifest());
        verify(pieces).findByIds(frontIds);
        verify(pieces, times(2)).findByIds(mirrorIds);
        verifyNoMoreInteractions(pieces);
        var response = new FormeGenerationResponse();
        response.setId(requests.getValue().getCallbackConfig().getCallbackCustomValue().getId());
        response.setStatus("success");
        var files = new FormeGenerationResponse.Result();
        files.setJson("back.json");
        files.setFormeSvg("plate.svg");
        files.setPlt(new FormeGenerationResponse.PltObjectName("a.plt", "b.plt"));
        response.setResult(files);
        service.handleNormalizedFormeCallback(response);
        verify(results).saveNormalizedPlate(same(back), eq(PrintingPlateStatus.PENDING_GROUPING), anyString());
        assertNull(front.getElement().getJson());
        assertEquals("back.json", back.getElement().getJson());
        assertEquals(BigDecimal.valueOf(Math.max(1245, width + 15)), back.getElement().getWidth());
        int rawHeight = ganged ? 810 : 1600;
        assertEquals(BigDecimal.valueOf(rawHeight), back.getElement().getHeight());
        assertEquals(BigDecimal.valueOf(width), front.getElement().getWidth());
    }

    private List<String> generateWithLabels(AppTypesettingService service, String workflowId) {
        var images = mock(ImgUtilClient.class);
        List<String> names = new ArrayList<>();
        when(images.render(anyString(), anyString(), anyMap())).thenAnswer(call -> {
            Map<String, Object> params = call.getArgument(2);
            if ("CIRCLE_TAG".equals(call.getArgument(1))) {
                String text = (String) params.get("elementA");
                String qr = (String) params.get("qrDataUri");
                if (qr == null) {
                    assertFalse(text.contains(".plt"));
                } else {
                    String name = text.substring(text.lastIndexOf(' ') + 1);
                    assertEquals("qr-content:" + java.util.Base64.getEncoder().encodeToString(
                            name.getBytes(java.nio.charset.StandardCharsets.UTF_8)), qr);
                    names.add(name);
                }
            }
            return new RemoteImage("label", "label.png", 15, 100);
        });
        RemoteGraphics.enter(images, workflowId);
        try {
            service.generateNormalizedForme("a");
            return names;
        } finally {
            RemoteGraphics.exit();
        }
    }

    private TypesettingSourceCell cell(String id) {
        var cell = new TypesettingSourceCell();
        cell.setSourceId(id);
        return cell;
    }

    private TypesettingResultInfo board(String id) {
        var board = new TypesettingResultInfo();
        board.setId(id);
        board.setTypesettingId("batch");
        board.setManufacturerMetaId("factory");
        board.setOrderId("order");
        board.setTemplateCode("1/1");
        board.setBoardType(TypesettingResult.FULL_BOARD);
        board.setLayoutMode(TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode());
        board.setStatus(TypesettingResultStatus.PENDING_FORME.getCode());
        board.setBackFold(BackFold.NONE);
        board.setParcelNumber(1);
        var element = new TypesettingElement();
        element.setHeight(BigDecimal.TEN);
        element.setWidth(BigDecimal.TEN);
        element.setNestedSvg("front.svg");
        element.setNestedMirrorSvg("back.svg");
        board.setElement(element);
        return board;
    }
}
