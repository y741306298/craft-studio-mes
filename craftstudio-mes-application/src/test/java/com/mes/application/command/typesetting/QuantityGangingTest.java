package com.mes.application.command.typesetting;

import com.alibaba.fastjson2.JSON;
import com.mes.application.command.api.AlgorithmCoreApiService;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest;
import com.mes.application.command.api.resp.FormeGenerationResponse;
import com.mes.application.command.graphics.ImgUtilClient;
import com.mes.application.command.graphics.RemoteGraphics;
import com.mes.application.command.graphics.RemoteImage;
import com.mes.application.command.printingPlate.AppPrintingPlateService;
import com.mes.application.command.typesetting.layout.NormalizedFormeLayoutBuildService;
import com.mes.application.command.typesetting.layout.NormalizedFormeProperties;
import com.mes.application.command.typesetting.layout.QrLayoutRedoResolver;
import com.mes.application.dto.req.typesetting.GangedFormeInput;
import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.printingPlate.repository.PrintingPlateRepository;
import com.mes.domain.manufacturer.typesetting.service.TypesettingSequencePoolService;
import com.mes.domain.manufacturer.typesetting.service.TypesettingService;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.repository.TypesettingResultRepository;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultElement;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import com.mes.domain.order.orderInfo.service.OrderInfoService;
import com.piliofpala.craftstudio.shared.infra.cloud.platforms.alicloud.AliCloudAuthService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;

class QuantityGangingTest {
    @ParameterizedTest
    @CsvSource({"450.0,1800,1201,4,301", "400,1600,1201,4,301", "400,2400,1201,6,201",
            "400,2400,1200,6,200", "400,2400,5,6,1", "800,2400,2147483647,3,715827883",
            "1800,1800,7,1,7", "450,2400,1201,5,241", "450,2000,7,4,2", "450,300,7,1,7"})
    void usesOnlyRequestedCanvasAndRoundsUp(String height, int target, int total, int capacity, int sheets) {
        assertEquals(new QuantityGangingPlan(capacity, sheets, 0),
                QuantityGangingPlan.of(new BigDecimal(height), total, target));
    }

    @Test
    void alreadyQueuedWorkflowsKeepTheirOriginalSheetAndTail() {
        assertEquals(new QuantityGangingPlan(5, 240, 1),
                QuantityGangingPlan.legacy(new BigDecimal("450.0"), 1201));
    }

    @Test
    void rejectsUncuttableHeightsAndNonPositiveCounts() {
        for (int h : List.of(-1, 0, 3, 2401)) {
            assertThrows(IllegalArgumentException.class, () -> QuantityGangingPlan.of(BigDecimal.valueOf(h), 1, 2400));
        }
        assertThrows(IllegalArgumentException.class, () -> QuantityGangingPlan.of(BigDecimal.TEN, 0, 2400));
    }

    @ParameterizedTest
    @CsvSource({"1201,false,false", "1201,true,false", "1200,false,false", "5,false,false", "1205,false,false",
            "1201,true,true", "1200,false,true", "5,false,true"})
    @SuppressWarnings("unchecked")
    void rendersOncePerSideAndPersistsCopiesOnCallback(int total, boolean mirror, boolean reprint) {
        var layouts = mock(TypesettingResultRepository.class);
        var plates = mock(PrintingPlateRepository.class);
        var results = new TypesettingResultService(layouts, plates);
        var rows = new HashMap<String, TypesettingResult>();
        var source = new TypesettingResult();
        source.setId("source");
        source.setManufacturerMetaId("factory");
        source.setOrderId("order");
        source.setTypesettingId("batch");
        source.setBoardType(TypesettingResult.REMAINDER_BOARD);
        source.setStatus(reprint ? TypesettingResultStatus.COMPLETED : TypesettingResultStatus.PENDING_GANGING);
        source.setLayoutMode(TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode());
        source.setTemplateCode("2/2");
        source.setParcelNumber(42);
        var element = new TypesettingResultElement();
        element.setWidth(BigDecimal.valueOf(1200));
        element.setHeight(BigDecimal.valueOf(400));
        element.setNestedSvg("original.svg");
        if (mirror) element.setNestedMirrorSvg("back.svg");
        source.setElement(element);
        rows.put("source", source);
        when(layouts.findById(anyString())).thenAnswer(call -> rows.get(call.getArgument(0)));
        when(layouts.findByIds(List.of("source"))).thenReturn(rows);
        when(layouts.add(any())).thenAnswer(call -> {
            TypesettingResult row = call.getArgument(0);
            assertNull(rows.putIfAbsent(row.getId(), row));
            return row;
        });
        doAnswer(call -> {
            TypesettingResult row = call.getArgument(0);
            return rows.put(row.getId(), row);
        }).when(layouts).update(any());
        doAnswer(call -> {
            source.setQuantity(call.getArgument(4));
            source.setLeaveQuantity(call.getArgument(4));
            source.setQuantityGroupPlateIds(call.getArgument(5));
            source.setStatus(TypesettingResultStatus.PENDING_FORME);
            return null;
        }).when(layouts).prepareDirectForme(eq("factory"), eq("source"), eq(42), any(), anyInt(), anyList());
        when(layouts.completeConfirmation(anyString(), eq("job"))).thenReturn(true);
        var typesetting = mock(TypesettingService.class);
        when(typesetting.reserveConfirmation(any(TypesettingResultInfo.class), anyString(), anyString(), eq("job")))
                .thenReturn(true);
        doAnswer(call -> {
            results.update(call.getArgument(0), false);
            return null;
        }).when(typesetting).updateTypesetting(any());
        var app = new AppTypesettingService();
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class, RETURNS_DEEP_STUBS);
        when(redis.opsForValue().setIfAbsent(anyString(), anyString(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        var algorithm = mock(AlgorithmCoreApiService.class);
        setField(app, "redisTemplate", redis);
        setField(app, "typesettingResultService", results);
        setField(app, "domainTypesettingService", typesetting);
        setField(app, "orderInfoService", mock(OrderInfoService.class));
        setField(app, "appPrintingPlateService", mock(AppPrintingPlateService.class));
        setField(app, "typesettingSequencePoolService", mock(TypesettingSequencePoolService.class));
        setField(app, "algorithmCoreApiService", algorithm);
        setField(app, "aliCloudAuthService", mock(AliCloudAuthService.class));
        setField(app, "generateNormalizedFormeCallbackUrl", "https://mes.test/callback");
        setField(app, "normalizedFormeProperties", new NormalizedFormeProperties());
        setField(app, "normalizedFormeLayoutBuildService",
                new NormalizedFormeLayoutBuildService(null, results, mock(QrLayoutRedoResolver.class)));
        var images = mock(ImgUtilClient.class);
        var imageIndex = new AtomicInteger();
        when(images.render(anyString(), anyString(), anyMap())).thenAnswer(call ->
                new RemoteImage("img", "tag-" + imageIndex.incrementAndGet() + ".png", 15, 400));

        int count = 6;
        String original = reprint ? "reprint-copy" : "source";
        String sheetId = reprint ? "reprint-sheet" : "sheet";
        String id = count > 1 ? sheetId : original;
        var sections = IntStream.range(0, count).mapToObj(i -> new GangedFormeInput.Section(
                original, "same-group", BigDecimal.valueOf(i * 400), element.getHeight())).toList();
        var input = new GangedFormeInput(count > 1 ? "sheet.svg" : "original.svg", element.getWidth(),
                BigDecimal.valueOf(count * 400), sections, mirror ? "sheet-back.svg" : null, mirror ? sections : null, total);
        input.setTargetHeightMm(2400);
        if (reprint) input.setTemplateResultId("source");
        RemoteGraphics.enter(images, "job");
        try {
            var queued = JSON.parseObject(JSON.toJSONString(input), GangedFormeInput.class);
            app.generateGangedForme(id, "factory", queued);
            app.generateGangedForme(id, "factory", queued);
        } finally {
            RemoteGraphics.exit();
        }
        if (reprint) {
            assertEquals(TypesettingResultStatus.COMPLETED, source.getStatus());
            assertNull(source.getQuantityGroupPlateIds());
        }
        var ids = rows.get(id).getQuantityGroupPlateIds();
        assertEquals(mirror ? List.of(sheetId, sheetId + "-Mirror") : List.of(sheetId), ids);
        var requests = ArgumentCaptor.forClass(NormalizedFormeGenerationRequest.class);
        verify(algorithm, times(ids.size())).generateNormalizedFormeAsync(requests.capture());
        var sheet = rows.get(sheetId);
        assertEquals(TypesettingResult.FULL_BOARD, sheet.getBoardType());
        assertEquals(6, sheet.getGangedSections().size());
        assertEquals(6, sheet.getTypesettingCells().size());
        assertTrue(sheet.getTypesettingCells().stream().allMatch(cell ->
                original.equals(cell.getSourceId()) && "TYPESETTING".equals(cell.getSourceType()) && cell.getQuantity() == 1));
        String anchorSvg = requests.getAllValues().getFirst().getForme().getAnchorPoints().getFirst().getSvg();
        assertEquals(anchorSvg, sheet.getMarks().get("anchorPointSvg_0"));
        assertEquals(7, sheet.getMarks().size());
        assertEquals(6, requests.getAllValues().getFirst().getForme().getMarks().size());
        if (mirror) {
            var backMarks = rows.get(sheetId + "-Mirror").getMarks();
            assertEquals(sheet.getMarks().keySet(), backMarks.keySet());
            assertEquals(anchorSvg, backMarks.get("anchorPointSvg_0"));
            sheet.getMarks().forEach((key, image) -> {
                if (key.startsWith("ganging:")) assertNotEquals(image, backMarks.get(key));
            });
        }
        assertEquals(total, sheet.getRequestedCopies());
        for (var request : requests.getAllValues()) {
            var cuts = request.getForme().getMachiningManifest().globalMachining().getItems().stream()
                    .filter(item -> "SP3".equals(item.getKnife())).toList();
            assertEquals(1, cuts.size());
            assertEquals(10, cuts.getFirst().getParams().getFirst().getLines().size());
        }
        for (String plateId : ids.reversed()) {
            var response = new FormeGenerationResponse();
            response.setId(plateId + "#job");
            response.setStatus("success");
            var files = new FormeGenerationResponse.Result();
            files.setJson("print.json");
            files.setFormeSvg("print.svg");
            files.setPlt(new FormeGenerationResponse.PltObjectName("a.plt", "b.plt"));
            response.setResult(files);
            app.handleNormalizedFormeCallback(response);
        }
        var saved = ArgumentCaptor.forClass(PrintingPlate.class);
        verify(plates, times(ids.size())).add(saved.capture());
        for (var plate : saved.getAllValues()) {
            assertEquals(anchorSvg, plate.getMarks().get("anchorPointSvg_0"));
            assertEquals(BigDecimal.valueOf(1220), plate.getElement().getWidth());
            assertEquals(1 + (total - 1) / 6, plate.getQuantity());
            assertEquals(plate.getQuantity(), plate.getLeaveQuantity());
            assertEquals(ids, rows.get(plate.getId()).getQuantityGroupPlateIds());
        }
    }
}
