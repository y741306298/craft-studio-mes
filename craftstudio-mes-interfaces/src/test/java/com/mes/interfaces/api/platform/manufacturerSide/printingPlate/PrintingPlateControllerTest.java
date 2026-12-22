package com.mes.interfaces.api.platform.manufacturerSide.printingPlate;

import com.mes.application.command.printingPlate.AppPrintingPlateService;
import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.printingPlate.repository.PrintingPlateRepository;
import com.mes.domain.manufacturer.printingPlate.vo.PrintCompletion;
import com.mes.domain.manufacturer.printingPlate.vo.PrintSource;
import com.mes.domain.manufacturer.printingPlate.vo.PrintingPlateElement;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.repository.TypesettingResultRepository;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultElement;
import com.mes.interfaces.api.handler.ApiControllerHandler;
import com.piliofpala.craftstudio.shared.domain.graphics.vo.Size3D;
import com.piliofpala.craftstudio.shared.domain.product.mtoproduct.vo.MaterialConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PrintingPlateControllerTest {
    private static final String API = "/api/manufacturerSide/printingPlate";
    private final PrintingPlateRepository plates = mock(PrintingPlateRepository.class);
    private final ProductionPieceService pieces = mock(ProductionPieceService.class);
    private final TypesettingResultRepository layouts = mock(TypesettingResultRepository.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var controller = new PrintingPlateController(null, null, new AppPrintingPlateService(plates, pieces, layouts, null, null));
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ApiControllerHandler()).build();
    }

    @Test
    void statusReturnsCodesAndDescriptionsAndListUsesTheSameCodes() throws Exception {
        mvc.perform(get(API + "/status")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(PrintingPlateStatus.values().length))
                .andExpect(jsonPath("$.data[0].code").value("pending"))
                .andExpect(jsonPath("$.data[0].description").value("已生成"));
        Map<String, Object> filters = Map.of("manufacturerMetaId", "factory", "groupId", "g", "orderId", "o",
                "status", "printing", "createTime_gte", new Date(1000), "createTime_lte", new Date(2000));
        var plate = new PrintingPlate();
        plate.setId("p");
        plate.setStatus(PrintingPlateStatus.PRINTING);
        plate.setGroupOrder(9);
        when(plates.filterTotal(filters)).thenReturn(9L);
        when(plates.findPage(filters, 2, 8)).thenReturn(List.of(plate));
        mvc.perform(post(API + "/list").requestAttr(MANUFACTURER_META_ID_ATTRIBUTE, "factory")
                        .contentType("application/json").content("""
                        {"groupId":"g","orderId":"o","status":"printing","startTime":1000,"endTime":2000,
                         "current":2,"size":8}
                        """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(9))
                .andExpect(jsonPath("$.data.size").value(8)).andExpect(jsonPath("$.data.current").value(2))
                .andExpect(jsonPath("$.data.items[0].status").value("printing"))
                .andExpect(jsonPath("$.data.items[0].groupOrder").value(9));
        verify(plates).filterTotal(filters);
        verify(plates).findPage(filters, 2, 8);
        verify(layouts).findForPlateList("factory", List.of("p"));
        verifyNoMoreInteractions(plates, pieces, layouts);
    }

    @Test
    void mergesOnlyThisPageInPlateOrderAndKeepsPlatesWithoutLayouts() throws Exception {
        var plate = new PrintingPlate();
        plate.setId("b");
        plate.setGroupId("group");
        plate.setGroupOrder(2);
        plate.setStatus(PrintingPlateStatus.PRINTING);
        plate.setDeviceCode("printer");
        plate.setLeaveQuantity(3);
        plate.setOrderId("order");
        plate.setHaveBlood(true);
        var file = new PrintingPlateElement();
        file.setWidth(new BigDecimal("1200.2"));
        file.setJson("folder/b.json");
        file.setPlt(new TypesettingElement.PltObjectName("b.plt", null));
        plate.setElement(file);
        var other = new PrintingPlate();
        other.setId("a");
        var layout = new TypesettingResult();
        layout.setDeviceCode("old");
        layout.setLeaveQuantity(99);
        var material = new MaterialConfig();
        material.setMaterialId("board");
        material.setUsageSize3D(new Size3D(1200, 2400, 3));
        layout.setMaterialConfig(material);
        layout.setMaterialConfigs(List.of("board"));
        layout.setMaskSvg("mask.svg");
        layout.setProcessingFlow("flow");
        var flow = new ProcedureFlow();
        flow.setProcedureFlowId("flow-id");
        layout.setProcedureFlow(flow);
        var cell = new TypesettingSourceCell();
        cell.setSourceId("piece");
        layout.setTypesettingCells(List.of(cell));
        var nested = new TypesettingResultElement();
        nested.setNestedSvg("b.svg");
        nested.setWidth(BigDecimal.TEN);
        nested.setHeight(new BigDecimal("1599.1"));
        layout.setElement(nested);

        when(plates.filterTotal(anyMap())).thenReturn(50L);
        when(plates.findPage(anyMap(), eq(2), eq(2))).thenReturn(List.of(plate, other));
        when(layouts.findForPlateList("factory", List.of("b", "a"))).thenReturn(Map.of("b", layout));
        long before = System.currentTimeMillis();
        mvc.perform(post(API + "/list").requestAttr(MANUFACTURER_META_ID_ATTRIBUTE, "factory")
                        .contentType("application/json").content("""
                        {"current":2,"size":2}
                        """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(50))
                .andExpect(jsonPath("$.data.items[0].id").value("b"))
                .andExpect(jsonPath("$.data.items[0].groupId").value("group"))
                .andExpect(jsonPath("$.data.items[0].groupOrder").value(2))
                .andExpect(jsonPath("$.data.items[0].orderId").value("order"))
                .andExpect(jsonPath("$.data.items[0].haveBlood").value(true))
                .andExpect(jsonPath("$.data.items[0].deviceCode").value("printer"))
                .andExpect(jsonPath("$.data.items[0].leaveQuantity").value(3))
                .andExpect(jsonPath("$.data.items[0].isUrgent").value(false))
                .andExpect(jsonPath("$.data.items[0].jsonfile").value("b.json"))
                .andExpect(jsonPath("$.data.items[0].element.json").value("folder/b.json"))
                .andExpect(jsonPath("$.data.items[0].element.plt.normal").value("b.plt"))
                .andExpect(jsonPath("$.data.items[0].element.nestedSvg").value("b.svg"))
                .andExpect(jsonPath("$.data.items[0].element.width").value(1201))
                .andExpect(jsonPath("$.data.items[0].element.height").value(1600))
                .andExpect(jsonPath("$.data.items[0].materialConfig.materialId").value("board"))
                .andExpect(jsonPath("$.data.items[0].materialConfigs[0]").value("board"))
                .andExpect(jsonPath("$.data.items[0].procedureFlow.procedureFlowId").value("flow-id"))
                .andExpect(jsonPath("$.data.items[0].processingFlow").value("flow"))
                .andExpect(jsonPath("$.data.items[0].maskSvg").value("mask.svg"))
                .andExpect(jsonPath("$.data.items[0].typesettingCells[0].sourceId").value("piece"))
                .andExpect(jsonPath("$.data.items[1].id").value("a"))
                .andExpect(jsonPath("$.data.items[1].materialConfig").doesNotExist());
        ArgumentCaptor<Map<String, Object>> captured = ArgumentCaptor.captor();
        verify(plates).filterTotal(captured.capture());
        var filters = captured.getValue();
        assertEquals("factory", filters.get("manufacturerMetaId"));
        long end = ((Date) filters.get("createTime_lte")).getTime();
        assertTrue(end >= before && end <= System.currentTimeMillis());
        assertEquals(new Date(end - Duration.ofHours(72).toMillis()), filters.get("createTime_gte"));
        verify(plates).findPage(same(filters), eq(2), eq(2));
        verify(layouts).findForPlateList("factory", List.of("b", "a"));
        verifyNoMoreInteractions(plates, pieces, layouts);
    }

    @Test
    void skipsPageAndLayoutQueriesPastLastPage() throws Exception {
        when(plates.filterTotal(anyMap())).thenReturn(20L);
        mvc.perform(post(API + "/list").requestAttr(MANUFACTURER_META_ID_ATTRIBUTE, "factory")
                        .contentType("application/json").content("""
                        {"current":2,"status":"printing","groupId":"  ","orderId":""}
                        """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(20))
                .andExpect(jsonPath("$.data.items").isEmpty());
        verify(plates).filterTotal(argThat(f -> "printing".equals(f.get("status"))
                && f.containsKey("createTime_gte") && f.containsKey("createTime_lte")));
        verifyNoMoreInteractions(plates, pieces, layouts);
    }

    @Test
    void explicitBoundOrExactLookupCanReachHistoricalPlates() throws Exception {
        for (String body : List.of("{\"startTime\":1000}", "{\"endTime\":2000}",
                "{\"groupId\":\" g \"}", "{\"orderId\":\" o \"}")) {
            mvc.perform(post(API + "/list").requestAttr(MANUFACTURER_META_ID_ATTRIBUTE, "factory")
                    .contentType("application/json").content(body)).andExpect(status().isOk());
        }
        verify(plates).filterTotal(Map.of("manufacturerMetaId", "factory", "createTime_gte", new Date(1000)));
        verify(plates).filterTotal(Map.of("manufacturerMetaId", "factory", "createTime_lte", new Date(2000)));
        verify(plates).filterTotal(Map.of("manufacturerMetaId", "factory", "groupId", "g"));
        verify(plates).filterTotal(Map.of("manufacturerMetaId", "factory", "orderId", "o"));
        verifyNoMoreInteractions(plates, pieces, layouts);
    }

    @Test
    void rejectsInvalidFiltersForeignManufacturersAndDuplicateGroupMembersBeforeQuerying() throws Exception {
        for (String body : List.of("{\"status\":\"bad\"}", "{\"size\":101}", "{\"current\":0}",
                "{\"manufacturerMetaId\":\"other\"}", "{\"startTime\":2000,\"endTime\":1000}")) {
            mvc.perform(post(API + "/list").requestAttr(MANUFACTURER_META_ID_ATTRIBUTE, "factory")
                    .contentType("application/json").content(body)).andExpect(status().isBadRequest());
        }
        mvc.perform(post(API + "/group").contentType("application/json").content("""
                {"manufacturerMetaId":"factory","plateIds":["p"," p "]}
                """)).andExpect(status().isBadRequest());
        mvc.perform(post(API + "/startById").param("id", "p")).andExpect(status().isBadRequest());
        verifyNoInteractions(plates, pieces);
    }

    @Test
    void preservesGroupOrderAndOnlyStartsPendingPlates() throws Exception {
        when(plates.assignGroup(eq("factory"), any())).thenReturn(true);
        mvc.perform(post(API + "/group").contentType("application/json").content("""
                {"manufacturerMetaId":"factory","plateIds":["p2","p1"]}
                """)).andExpect(status().isOk()).andExpect(jsonPath("$.data.groupId").isNotEmpty())
                .andExpect(jsonPath("$.data.plateIds[0]").value("p2"));
        when(plates.startPrinting("factory", "p2")).thenReturn(true, false);
        mvc.perform(post(API + "/startById").param("id", "p2").param("manufacturerMetaId", "factory"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(true));
        mvc.perform(post(API + "/startById").param("id", "p2").param("manufacturerMetaId", "factory"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void completesAMirrorWithoutMovingPiecesOrLoadingSources() throws Exception {
        var completion = new PrintCompletion("p", "factory", "layout-Mirror", 2, "job");
        when(plates.beginCompletion("factory", "p")).thenReturn(completion);
        when(plates.completePrinting(completion)).thenReturn(true);
        mvc.perform(post(API + "/completeById").param("id", "p").requestAttr(MANUFACTURER_META_ID_ATTRIBUTE, "factory"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(true));
        verify(plates).beginCompletion("factory", "p");
        verify(plates).completePrinting(completion);
        verifyNoMoreInteractions(plates, pieces);
    }

    @Test
    void cannotCompleteWhenAPieceTransferFails() throws Exception {
        var completion = new PrintCompletion("p", "factory", "layout", 2, "job");
        when(plates.beginCompletion("factory", "p")).thenReturn(completion);
        var cell = new TypesettingSourceCell();
        cell.setSourceType("PRODUCTION_PIECE");
        cell.setSourceId("piece");
        cell.setQuantity(3);
        when(plates.findPrintSources("factory", Set.of("p")))
                .thenReturn(List.of(new PrintSource("p", "layout", List.of(cell), null)));
        doThrow(new IllegalArgumentException("工件数量不足")).when(pieces)
                .completePrinting("factory", "job", Map.of("piece", 6));
        mvc.perform(post(API + "/completeById").param("id", "p").param("manufacturerMetaId", "factory"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("工件数量不足"));
        verify(plates, never()).completePrinting(any());
    }
}
