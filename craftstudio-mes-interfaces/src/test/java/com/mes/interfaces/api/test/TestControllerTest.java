package com.mes.interfaces.api.test;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.mes.application.command.api.resp.FormeGenerationResponse;
import com.mes.application.command.api.resp.NestingResponse;
import com.mes.application.command.graphics.GraphicsWorkflowService;
import com.mes.interfaces.api.platform.manufacturerSide.typesetting.LayoutSubmissionResponses;
import com.mes.application.command.typesetting.AppTypesettingService;
import com.mes.application.command.typesetting.AppTypesettingService.AutoLayoutResult;
import com.mes.application.command.typesetting.AppTypesettingService.GangedFormeTask;
import com.mes.application.command.typesetting.support.OssTagUploadService;
import com.mes.application.dto.req.typesetting.GangedFormeInput;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultElement;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlowNode;
import com.mes.domain.order.enums.OrderStatus;
import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.orderInfo.repository.OrderItemRepository;
import com.mes.domain.order.orderInfo.service.OrderInfoService;
import com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor;
import com.mes.interfaces.api.handler.ApiControllerHandler;
import com.mes.interfaces.api.platform.manufacturerSide.normalizedLayout.NormalizedLayoutController;
import com.mes.interfaces.api.platform.manufacturerSide.typesettingResult.TypesettingResultController;
import com.piliofpala.craftstudio.shared.domain.product.mtoproduct.vo.MaterialConfig;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TestControllerTest {
    private final AppTypesettingService typesettingService = mock(AppTypesettingService.class);
    private final TypesettingResultController resultController = new TypesettingResultController(
            typesettingService, null, new LayoutSubmissionResponses(mock(GraphicsWorkflowService.class), 180_000));
    private final TypesettingResultService results = mock(TypesettingResultService.class);
    private final OssTagUploadService uploads = mock(OssTagUploadService.class);
    private final OrderInfoService orders = mock(OrderInfoService.class);
    private final OrderItemRepository items = mock(OrderItemRepository.class);
    private final StaticListableBeanFactory beans = new StaticListableBeanFactory();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final RemainderBoardGangingService ganging =
            new RemainderBoardGangingService(results, orders, jsonMapper, uploads, typesettingService, items);

    @Test
    void normalizedPreviewWaitsForTheDedicatedCallback() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller()).build();
        var pending = mvc.perform(post("/api/manufacturerSide/test/normalizedShapedLayout")
                        .param("orderId", "order-1")
                        .requestAttr(ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, "factory"))
                .andExpect(request().asyncStarted())
                .andReturn();
        ArgumentCaptor<String> id = ArgumentCaptor.forClass(String.class);
        verify(typesettingService).testNormalizedShapedLayout(eq("order-1"), id.capture(), eq("factory"));

        mvc.perform(post("/api/manufacturerSide/test/callback/normalized_layout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id":"%s","status":"success","results":[{"nestedSvg":"layout.svg","algorithmDetail":123}]}
                                """.formatted(id.getValue())))
                .andExpect(status().isOk());

        mvc.perform(asyncDispatch(pending))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.results[0].algorithmDetail").value(123));
        verifyNoMoreInteractions(typesettingService);
    }

    @Test
    void bothOrderLayoutPathsReturnThePersistedBatchReference() throws Exception {
        when(typesettingService.autoNormalizedLayout("order-1", "factory"))
                .thenReturn(new AutoLayoutResult("LAYOUT-1", "factory", "graphics-1", "SUCCEEDED", true, true));

        var mvc = MockMvcBuilders.standaloneSetup(controller(), resultController).build();
        for (String path : new String[]{"/api/manufacturerSide/typesettingResult/toLayout",
                "/api/manufacturerSide/test/autoLayout"}) {
            var pending = mvc.perform(post(path)
                            .param("orderId", "order-1")
                            .requestAttr(ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, "factory"))
                    .andExpect(request().asyncStarted()).andReturn();
            mvc.perform(asyncDispatch(pending))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.success").value(true))
                    .andExpect(jsonPath("$.data.layoutId").value("LAYOUT-1"))
                    .andExpect(jsonPath("$.data.manufacturerMetaId").value("factory"));
        }
        verify(typesettingService, times(2)).autoNormalizedLayout("order-1", "factory");
    }

    @Test
    void autoLayoutCallbackSubmitsTheResultBatchForProcessing() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller()).build();
        mvc.perform(post("/api/manufacturerSide/test/callback/normalized_layout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id":"LAYOUT-RESULT-test","status":"success","results":[{"nestedSvg":"board.svg","algorithmDetail":123}]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("回调已受理"));

        var callback = ArgumentCaptor.forClass(NestingResponse.class);
        verify(typesettingService).handleNormalizedNestingCallback(callback.capture());
        assertEquals("LAYOUT-RESULT-test", callback.getValue().getId());
        assertEquals("board.svg", callback.getValue().getResults().getFirst().getNestedSvg());
        verifyNoMoreInteractions(typesettingService);
    }

    @Test
    void normalizedFormeCallbackUsesItsDedicatedHandler() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller()).build();
        mvc.perform(post("/api/manufacturerSide/test/callback/normalized_forme")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id":"board#task","status":"success","result":{"formeSvg":"plate.svg"}}
                                """))
                .andExpect(status().isOk());

        var callback = ArgumentCaptor.forClass(FormeGenerationResponse.class);
        verify(typesettingService).handleNormalizedFormeCallback(callback.capture());
        assertEquals("board#task", callback.getValue().getId());
        assertEquals("plate.svg", callback.getValue().getResult().getFormeSvg());
        verifyNoMoreInteractions(typesettingService);
    }

    @Test
    void pythonGangingUsesTheSameServiceForBothConfigSideRoutes() throws Exception {
        CompbusGangingService compbus = mock(CompbusGangingService.class);
        beans.addBean("compbus", compbus);
        var mvc = MockMvcBuilders.standaloneSetup(controller()).build();
        String body = """
                {"firstSvgPath":"https://files.test/1.svg","secondSvgPath":"https://files.test/2.svg","spacing":5}
                """;
        mvc.perform(post("/api/configSide/test/compbus/gang-up")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        mvc.perform(post("/api/configSide/typesetting/compbus/gang-up")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        var requests = ArgumentCaptor.forClass(CompbusGangingService.GangingRequest.class);
        verify(compbus, times(2)).gangUp(requests.capture(), any());
        for (var request : requests.getAllValues()) {
            assertEquals("VERTICAL", request.direction());
            assertEquals(BigDecimal.ZERO, request.spacing());
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"1800,4,1800,301", "2400,5,2250,241"})
    void quantityRouteStacksWholeBoardsAndRoundsUpWithoutTail(int target, int capacity, int height, int sheets) throws Exception {
        var compbus = mock(CompbusGangingService.class);
        beans.addBean("compbus", compbus);
        var source = remainder("board", 1, "450.0");
        source.setManufacturerMetaId("factory");
        when(results.findQuantityGangingSource("board", "factory")).thenReturn(source);
        when(items.findLayoutItems("factory", Set.of("board-order"))).thenReturn(List.of(item("board-order", "平板户内写真")));
        when(orders.findByOrderIds(Set.of("board-order"))).thenReturn(List.of(order("board-order", 1)));
        var paths = Collections.nCopies(capacity, source.getElement().getNestedSvg());
        var svg = new StringBuilder("<svg width='1200' height='%d'>".formatted(height));
        for (int i = 0; i < capacity; i++) {
            svg.append("<g id='same' data-ganging-section='%d' data-ganging-top-mm='%d' data-ganging-height-mm='450'/>"
                    .formatted(i, i * 450));
        }
        when(compbus.gangUpVertically(paths, target)).thenReturn(svg.append("</svg>").toString().getBytes(StandardCharsets.UTF_8));
        when(uploads.uploadFile(anyString(), anyString(), any(), eq("image/svg+xml"))).thenReturn("joined.svg");
        when(typesettingService.submitGangedForme(eq("factory"), any()))
                .thenReturn(new GangedFormeTask("sheet", "batch", "job", "joined.svg"));
        var mvc = MockMvcBuilders.standaloneSetup(new NormalizedLayoutController(
                null, ganging, beans.getBeanProvider(CompbusGangingService.class))).setControllerAdvice(new ApiControllerHandler()).build();
        String route = "/api/manufacturerSide/normalizedLayout/gangUpByQuantity";
        for (String invalid : List.of("", "0", "-1", "1.2", "2147483648")) {
            mvc.perform(post(route).param("typesettingResultId", "board").param("totalQuantity", invalid)
                            .param("targetWidth", "1200").param("targetHeight", String.valueOf(target)))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post(route).param("typesettingResultId", "board").param("totalQuantity", "1201"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(results, compbus, uploads, typesettingService);
        mvc.perform(post(route).param("typesettingResultId", "board").param("totalQuantity", "1201")
                        .param("targetWidth", "1000").param("targetHeight", String.valueOf(target))
                        .requestAttr(ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, "factory"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(compbus, uploads, typesettingService);
        mvc.perform(post(route).param("typesettingResultId", "board").param("totalQuantity", "1201")
                        .param("targetWidth", "1200").param("targetHeight", String.valueOf(target))
                        .requestAttr(ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, "factory"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.capacity").value(capacity))
                .andExpect(jsonPath("$.data.sheetQuantity").value(sheets))
                .andExpect(jsonPath("$.data.directQuantity").value(0))
                .andExpect(jsonPath("$.data.sheetRecordId").value("sheet"))
                .andExpect(jsonPath("$.data.directRecordId").doesNotExist())
                .andExpect(jsonPath("$.data.graphicsTaskId").value("job"));
        verify(compbus).gangUpVertically(paths, target);
        verifyNoMoreInteractions(compbus);
        var input = ArgumentCaptor.forClass(GangedFormeInput.class);
        verify(typesettingService).submitGangedForme(eq("factory"), input.capture());
        verifyNoMoreInteractions(typesettingService);
        assertEquals(1201, input.getValue().getTotalQuantity());
        assertEquals(target, input.getValue().getTargetHeightMm());
        assertThat(input.getValue().getHeightMm()).isEqualByComparingTo(BigDecimal.valueOf(height));
        assertEquals("joined.svg", input.getValue().getSvgUrl());
        assertThat(input.getValue().getSections()).hasSize(capacity).allMatch(s -> s.getSourceResultId().equals("board"));
    }

    @Test
    void targetMatchingOneOriginalNeedsNoCompbus() throws Exception {
        var source = remainder("board", System.currentTimeMillis(), "400");
        source.setManufacturerMetaId("factory");
        when(results.findQuantityGangingSource("board", null)).thenReturn(source);
        when(items.findLayoutItems("factory", Set.of("board-order"))).thenReturn(List.of(item("board-order", "平板户内写真")));
        when(orders.findByOrderIds(Set.of("board-order"))).thenReturn(List.of(order("board-order", 1)));
        when(typesettingService.submitGangedForme(eq("factory"), any()))
                .thenReturn(new GangedFormeTask("board", "batch", "job", "original.svg"));
        var submitted = ganging.gangUpByQuantity("board", 5, BigDecimal.valueOf(1200), 400, null, null);
        assertEquals(5, submitted.sheetQuantity());
        assertEquals(0, submitted.directQuantity());
        assertEquals("board", submitted.sheetRecordId());

        source.setStatus(TypesettingResultStatus.COMPLETED);
        var reprint = ganging.gangUpByQuantity("board", 5, BigDecimal.valueOf(1200), 750, null, null);
        assertThat(reprint.directRecordId()).isNull();
        var inputs = ArgumentCaptor.forClass(GangedFormeInput.class);
        verify(typesettingService, org.mockito.Mockito.times(2)).submitGangedForme(eq("factory"), inputs.capture());
        assertThat(inputs.getValue().getHeightMm()).isEqualByComparingTo("400");
        assertEquals("board", inputs.getValue().getTemplateResultId());
        assertThat(inputs.getValue().getSections().getFirst().getSourceResultId()).startsWith("reprint-");
        assertThat(submitted.directRecordId()).isNull();
        verifyNoInteractions(uploads);
    }

    @Test
    void quantityGangingFailureDoesNotQueueAnyPlate() throws Exception {
        var source = remainder("board", 1, "400");
        source.setManufacturerMetaId("factory");
        when(results.findQuantityGangingSource("board", "factory")).thenReturn(source);
        when(items.findLayoutItems("factory", Set.of("board-order"))).thenReturn(List.of(item("board-order", "平板户内写真")));
        when(orders.findByOrderIds(Set.of("board-order"))).thenReturn(List.of(order("board-order", 1)));
        var compbus = mock(CompbusGangingService.class);
        when(compbus.gangUpVertically(any(), eq(2400))).thenThrow(new java.io.IOException("invalid svg"));
        var mvc = MockMvcBuilders.standaloneSetup(new NormalizedLayoutController(
                null, ganging, beans.getBeanProvider(CompbusGangingService.class))).setControllerAdvice(new ApiControllerHandler()).build();
        var request = post("/api/manufacturerSide/normalizedLayout/gangUpByQuantity")
                .param("typesettingResultId", "board").param("totalQuantity", "1201")
                .param("targetWidth", "1200").param("targetHeight", "2400")
                .requestAttr(ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, "factory");
        mvc.perform(request).andExpect(status().isServiceUnavailable());
        beans.addBean("compbus", compbus);
        mvc.perform(request).andExpect(status().isBadGateway());
        verifyNoInteractions(uploads, typesettingService);
    }

    @Test
    void remainderGangingUploadsTheSvgAndSubmitsOneFormeWithBothSourceGroups() throws Exception {
        CompbusGangingService compbus = mock(CompbusGangingService.class);
        beans.addBean("compbus", compbus);
        TypesettingResult anchor = remainder("oldest", 200, "700");
        TypesettingResult partner = remainder("next", 100, "895");
        Date start = Date.from(Instant.parse("2026-12-10T16:00:00Z"));
        Date end = Date.from(Instant.parse("2026-12-11T15:59:59Z"));
        when(results.findPendingRemainderBoards("factory", start, end)).thenReturn(List.of(partner, anchor));
        when(orders.findByOrderIds(Set.of("oldest-order", "next-order")))
                .thenReturn(List.of(order("next-order", 20), order("oldest-order", 10)));
        List<String> svgPaths = List.of(anchor.getElement().getNestedSvg(), partner.getElement().getNestedSvg());
        when(compbus.gangUpVertically(svgPaths, 1600))
                .thenReturn("""
                        <svg width="1200" height="1595">
                          <g id="upper" data-ganging-top-mm="0" data-ganging-height-mm="500"><g id="part1"/></g>
                          <g id="lower" data-ganging-top-mm="700.1" data-ganging-height-mm="501.5"><g id="part2"/></g>
                        </svg>
                        """.getBytes(StandardCharsets.UTF_8));

        when(uploads.uploadFile(anyString(), anyString(), any(), anyString()))
                .thenAnswer(call -> "https://files.test/" + call.getArgument(1));
        when(typesettingService.submitGangedForme(eq("factory"), any(GangedFormeInput.class)))
                .thenAnswer(call -> new GangedFormeTask("record-1", "layout-1", "task-1",
                        call.<GangedFormeInput>getArgument(1).getSvgUrl()));

        MockMvcBuilders.standaloneSetup(controller()).build()
                .perform(post("/api/manufacturerSide/test/gangUpRemainderBoards")
                        .param("startTime", "2026-12-11 00:00:00")
                        .param("endTime", "2026-12-11 23:59:59")
                        .param("manufacturerMetaId", "factory")
                        .requestAttr(ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, "factory"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.svgUrls[0]").isString())
                .andExpect(jsonPath("$.data.manifestUrl").isString())
                .andExpect(jsonPath("$.data.formeTasks[0].graphicsTaskId").value("task-1"))
                .andExpect(jsonPath("$.data.formeTasks[0].typesettingId").value("layout-1"));

        var key = ArgumentCaptor.forClass(String.class);
        verify(uploads).uploadFile(anyString(), key.capture(), any(), eq("image/svg+xml"));
        assertTrue(key.getValue().matches(
                "test/remainder-ganging/[0-9a-f-]+/gang-up-1[.]svg"));
        var manifest = ArgumentCaptor.forClass(byte[].class);
        String prefix = key.getValue().substring(0, key.getValue().lastIndexOf('/') + 1);
        verify(uploads).uploadFile(anyString(), eq(prefix + "manifest.json"), manifest.capture(), eq("application/json"));
        var detail = jsonMapper.readTree(manifest.getValue());
        assertEquals(0, detail.path("spacingMm").asInt());
        var group = detail.path("groups").get(0);
        assertEquals("https://files.test/" + key.getValue(), group.path("svgUrl").asString());
        assertEquals("WIDE", group.path("materialType").asString());
        assertEquals(1600, group.path("sourceHeightMm").asInt());
        assertEquals(1595, group.path("combinedHeightMm").asInt());
        assertEquals(5, group.path("remainingHeightMm").asInt());
        assertEquals("oldest", group.path("sources").get(0).path("resultId").asString());
        assertEquals("task-1", group.at("/formeTask/graphicsTaskId").asString());
        var input = ArgumentCaptor.forClass(GangedFormeInput.class);
        verify(typesettingService).submitGangedForme(eq("factory"), input.capture());
        assertEquals(List.of(
                new GangedFormeInput.Section("oldest", "upper", BigDecimal.ZERO, BigDecimal.valueOf(500)),
                new GangedFormeInput.Section("next", "lower", new BigDecimal("700.1"), new BigDecimal("501.5"))),
                input.getValue().getSections());
        verify(compbus).gangUpVertically(svgPaths, 1600);
        verify(results).findPendingRemainderBoards("factory", start, end);
        verifyNoMoreInteractions(results);
    }

    @Test
    void remainderGangingRejectsAnotherFactoryBeforeQueryingItsBoards() throws Exception {
        MockMvcBuilders.standaloneSetup(controller()).build()
                .perform(post("/api/manufacturerSide/test/gangUpRemainderBoards")
                        .param("startTime", "2026-12-11 00:00:00")
                        .param("endTime", "2026-12-11 23:59:59")
                        .param("manufacturerMetaId", "another")
                        .requestAttr(ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, "factory"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(results, orders);
    }

    @Test
    void automaticGangingKeepsUnmatchedBoardsForTheNextRoundAndSkipsMixedOrders() throws Exception {
        CompbusGangingService compbus = mock(CompbusGangingService.class);
        var anchor = remainder("old", 5, "700");
        var partner = remainder("new", 15, "900");
        var mixed = remainder("mixed", 1, "900");
        when(results.findPendingRemainderBoards("factory", new Date(0), new Date(10)))
                .thenReturn(List.of(anchor, mixed));
        when(results.findPendingRemainderBoards("factory", new Date(0), new Date(20)))
                .thenReturn(List.of(anchor, mixed, partner));
        when(items.findLayoutItems(eq("factory"), any())).thenReturn(List.of(
                item("mixed-order", "平板户内写真"), item("mixed-order", "其他工艺"),
                item("old-order", "平板户内写真"), item("new-order", "平板户内写真")));
        when(orders.findByOrderIds(any())).thenReturn(List.of(order("mixed-order", 1),
                order("old-order", 5), order("new-order", 15)));

        assertTrue(ganging.gangUpEligible("factory", new Date(0), new Date(10), compbus).formeTasks().isEmpty());
        verifyNoInteractions(compbus, uploads, typesettingService);

        when(compbus.gangUpVertically(List.of("https://files.test/old.svg", "https://files.test/new.svg"), 1600))
                .thenReturn("""
                        <svg width="1200" height="1600">
                          <g id="a" data-ganging-top-mm="0" data-ganging-height-mm="700"/>
                          <g id="b" data-ganging-top-mm="700" data-ganging-height-mm="900"/>
                        </svg>
                        """.getBytes(StandardCharsets.UTF_8));
        when(uploads.uploadFile(anyString(), anyString(), any(), anyString()))
                .thenAnswer(call -> "https://files.test/" + call.getArgument(1));
        when(typesettingService.submitGangedForme(eq("factory"), any()))
                .thenReturn(new GangedFormeTask("result", "layout", "job", "svg"));
        var uploaded = ganging.gangUpEligible("factory", new Date(0), new Date(20), compbus);
        assertEquals(1, uploaded.formeTasks().size());
        assertTrue(uploaded.manifestUrl().contains("/normalized-layout/remainder-ganging/"));
        var input = ArgumentCaptor.forClass(GangedFormeInput.class);
        verify(typesettingService).submitGangedForme(eq("factory"), input.capture());
        assertEquals(List.of("old", "new"), input.getValue().getSections().stream()
                .map(GangedFormeInput.Section::getSourceResultId).toList());
    }

    @Test
    void scheduledBatchGangsMatchesAndDirectlySubmitsOnlyExpiredUnmatchedBoards() throws Exception {
        var compbus = mock(CompbusGangingService.class);
        var old = remainder("old", 1, "700");
        var fresh = remainder("fresh", 120_000, "900");
        var single = remainder("single", 2, "1600.01");
        single.setSingleBoard(true);
        single.getElement().setNestedMirrorSvg("mirror.svg");
        var boundary = remainder("boundary", 1, "2100");
        boundary.setPendingGangingSince(new Date(11));
        var end = new Date(120_010);
        var boards = List.of(old, fresh, single, boundary);
        when(results.findPendingRemainderBoards("factory", new Date(0), end)).thenReturn(boards);
        when(items.findLayoutItems(eq("factory"), any())).thenReturn(boards.stream()
                .map(b -> item(b.getOrderId(), "平板户内写真")).toList());
        when(orders.findByOrderIds(any())).thenReturn(boards.stream().map(b -> order(b.getOrderId(), 0)).toList());
        when(compbus.gangUpVertically(List.of("https://files.test/old.svg", "https://files.test/fresh.svg"), 1600))
                .thenReturn("""
                        <svg width="1200" height="1600">
                          <g id="a" data-ganging-top-mm="0" data-ganging-height-mm="700"/>
                          <g id="b" data-ganging-top-mm="700" data-ganging-height-mm="900"/>
                        </svg>
                        """.getBytes(StandardCharsets.UTF_8));
        when(typesettingService.submitDirectForme("factory", "single", "https://files.test/single.svg"))
                .thenReturn(new GangedFormeTask("direct", "layout", "job", "single.svg"));
        when(uploads.uploadFile(anyString(), anyString(), any(), anyString())).thenAnswer(c -> "oss/" + c.getArgument(1));
        when(typesettingService.submitGangedForme(eq("factory"), any()))
                .thenReturn(new GangedFormeTask("id", "layout", "job", "svg"));
        var result = ganging.gangUpBatch("factory", end, compbus);
        assertEquals(2, result.formeTasks().size());
        var inputs = ArgumentCaptor.forClass(GangedFormeInput.class);
        verify(typesettingService).submitGangedForme(eq("factory"), inputs.capture());
        assertEquals(List.of("old", "fresh"), inputs.getValue().getSections().stream()
                .map(GangedFormeInput.Section::getSourceResultId).toList());
        verify(typesettingService).submitDirectForme("factory", "single", "https://files.test/single.svg");
        verify(compbus).gangUpVertically(List.of("https://files.test/old.svg", "https://files.test/fresh.svg"), 1600);
        verifyNoMoreInteractions(compbus, typesettingService);
    }

    @Test
    void batchLogsEachDecisionAndActualWaitEvenWhenNoSvgCanBeUploaded() throws Exception {
        var compbus = mock(CompbusGangingService.class);
        var cutoff = Date.from(Instant.parse("2026-12-22T04:40:00Z"));
        var old = remainder("expired", cutoff.getTime() - 55 * 60_000L, "800.0");
        old.setPendingGangingSince(Date.from(Instant.parse("2026-12-22T03:55:48.964Z")));
        var fresh = remainder("fresh", cutoff.getTime() - 60_000, "1700");
        var mixed = remainder("mixed", 1, "800");
        var missing = remainder("missing", 2, "800");
        var invalid = remainder("invalid", 3, "800");
        invalid.getElement().setNestedSvg(null);
        when(results.findPendingRemainderBoards("factory", new Date(0), cutoff))
                .thenReturn(List.of(old, fresh, mixed, missing, invalid));
        when(items.findLayoutItems(eq("factory"), any())).thenReturn(List.of(
                item("expired-order", "写真板材直喷(水性)"), item("fresh-order", "平板户内写真"),
                item("mixed-order", "其他工艺"), item("missing-order", "平板户内写真"),
                item("invalid-order", "平板户内写真")));
        when(orders.findByOrderIds(any())).thenReturn(List.of(
                order("expired-order", 1), order("fresh-order", 2), order("invalid-order", 3)));
        when(typesettingService.submitDirectForme(eq("factory"), eq("expired"), anyString()))
                .thenThrow(new IllegalStateException("queue unavailable"));

        var logger = (Logger) LoggerFactory.getLogger(RemainderBoardGangingService.class);
        var logs = new ListAppender<ILoggingEvent>();
        logs.start();
        logger.addAppender(logs);
        try {
            assertTrue(ganging.gangUpBatch("factory", cutoff, compbus).formeTasks().isEmpty());
        } finally {
            logger.detachAppender(logs);
            logs.stop();
        }
        var lines = logs.list.stream().map(ILoggingEvent::getFormattedMessage)
                .filter(line -> line.startsWith("残版选板")).toList();
        assertThat(lines).hasSize(5)
                .anySatisfy(s -> assertThat(s).contains("resultId=expired", "waitMinutes=44", "decision=直接制版",
                        "widthMm=1200", "heightMm=800", "cutoff=2026-12-22T04:40:00Z"))
                .anySatisfy(s -> assertThat(s).contains("resultId=fresh", "waitMinutes=1", "decision=未匹配"))
                .anySatisfy(s -> assertThat(s).contains("resultId=mixed", "decision=跳过", "订单项工艺"))
                .anySatisfy(s -> assertThat(s).contains("resultId=missing", "未查到本厂有效订单"))
                .anySatisfy(s -> assertThat(s).contains("resultId=invalid", "缺少正面 SVG"))
                .allSatisfy(s -> assertThat(s).doesNotContain("https://"));
        verifyNoInteractions(compbus, uploads);
    }

    @Test
    void loneBoardWaitsUntilTwoMinutesAndManualEndTimeNeverTriggersExpansion() throws Exception {
        var compbus = mock(CompbusGangingService.class);
        var board = remainder("a", 1, "700");
        var boundary = new Date(120_000);
        var expired = new Date(120_001);
        when(results.findPendingRemainderBoards(eq("factory"), any(), any())).thenReturn(List.of(board));
        when(items.findLayoutItems(eq("factory"), any())).thenReturn(List.of(item("a-order", "平板户内写真")));
        when(orders.findByOrderIds(any())).thenReturn(List.of(order("a-order", 0)));
        ganging.gangUpBatch("factory", boundary, compbus);
        ganging.gangUpEligible("factory", new Date(0), expired, compbus);
        verifyNoInteractions(compbus, uploads, typesettingService);
        when(typesettingService.submitDirectForme("factory", "a", "https://files.test/a.svg"))
                .thenReturn(new GangedFormeTask("id", "layout", "job", "svg"));
        var result = ganging.gangUpBatch("factory", expired, null);
        assertEquals(1, result.formeTasks().size());
        assertTrue(result.svgUrls().isEmpty());
        assertThat(result.manifestUrl()).isNull();
        verifyNoInteractions(compbus, uploads);
    }

    @Test
    void mixedGangingUsesTheSamePlanAndNeverQueuesAnUnalignedPair() throws Exception {
        var compbus = mock(CompbusGangingService.class);
        var first = remainder("a", 1, "700.1");
        var second = remainder("b", 2, "899.9");
        second.getElement().setNestedMirrorSvg("back.svg");
        when(results.findPendingRemainderBoards("factory", new Date(0), new Date(10))).thenReturn(List.of(second, first));
        var preview = ganging.prepare("factory", new Date(0), new Date(10));
        var boards = preview.combinations().getFirst().boards();
        assertEquals("a", boards.getFirst().id());
        assertFalse(boards.getFirst().hasMirror());
        assertEquals("back.svg", boards.getLast().mirrorSvgPath());
        String blank = CompbusGangingService.blankRectangle(boards.getFirst().widthMm(), boards.getFirst().heightMm());
        assertTrue(blank.contains("<rect width=\"1200\" height=\"700.1\" fill=\"none\""));
        String front = """
                <svg width="1200" height="1600">
                  <g id="a" data-ganging-top-mm="0" data-ganging-height-mm="680"/>
                  <g id="b" data-ganging-top-mm="700.1" data-ganging-height-mm="890"/>
                </svg>
                """;
        String back = front.replace("680", "700.1").replace("id=\"b\"", "id=\"mirror-b\"");
        when(compbus.gangUpVertically(any(), eq(1600))).thenReturn(front.getBytes(StandardCharsets.UTF_8));
        when(compbus.gangUpMirrorVertically(boards, 1600)).thenReturn(
                back.replace("700.1", "699").getBytes(StandardCharsets.UTF_8), back.getBytes(StandardCharsets.UTF_8));
        when(uploads.uploadFile(anyString(), anyString(), any(), anyString())).thenAnswer(call -> call.getArgument(1));
        assertTrue(ganging.uploadPreview(preview, compbus).formeTasks().isEmpty());
        verifyNoInteractions(typesettingService);
        var urls = ganging.uploadPreview(preview, compbus).svgUrls();
        assertEquals(2, urls.size());
        assertTrue(urls.getLast().endsWith("-Mirror.svg"));
        var input = ArgumentCaptor.forClass(GangedFormeInput.class);
        verify(typesettingService).submitGangedForme(eq("factory"), input.capture());
        assertEquals(urls.getLast(), input.getValue().getMirrorSvgUrl());
        assertEquals("mirror-b", input.getValue().getMirrorSections().getLast().getSvgGroupId());
    }

    private static OrderItem item(String orderId, String name) {
        var node = new ProcedureFlowNode();
        node.setNodeName(name);
        var flow = new ProcedureFlow();
        flow.setNodes(List.of(node));
        var item = new OrderItem();
        item.setOrderId(orderId);
        item.setProcedureFlow(flow);
        item.setStatus(OrderStatus.IN_PRODUCTION);
        return item;
    }

    private static TypesettingResult remainder(String id, long resultTime, String height) {
        TypesettingResult result = new TypesettingResult();
        result.setStatus(TypesettingResultStatus.PENDING_GANGING);
        result.setId(id);
        result.setOrderId(id + "-order");
        result.setCreateTime(new Date(resultTime));
        MaterialConfig material = new MaterialConfig();
        material.setMaterialId("material");
        material.setMaterialType(MaterialConfig.MaterialType.WIDE);
        result.setMaterialConfig(material);
        TypesettingResultElement element = new TypesettingResultElement();
        element.setWidth(BigDecimal.valueOf(1200));
        element.setHeight(new BigDecimal(height));
        element.setNestedSvg("https://files.test/" + id + ".svg");
        result.setElement(element);
        return result;
    }

    private static OrderInfo order(String id, long orderTime) {
        OrderInfo order = new OrderInfo();
        order.setOrderId(id);
        order.setManufacturerId("factory");
        order.setCreateTime(new Date(orderTime));
        return order;
    }

    private TestController controller() {
        return new TestController(typesettingService, resultController, beans.getBeanProvider(CompbusGangingService.class),
                ganging, jsonMapper);
    }
}
