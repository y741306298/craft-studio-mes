package com.mes.interfaces.api.platform.manufacturerSide.printingPlate;

import com.mes.application.command.printingPlate.AppPrintingPlateService;
import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.printingPlate.repository.PrintingPlateRepository;
import com.mes.domain.manufacturer.printingPlate.vo.PrintCompletion;
import com.mes.domain.manufacturer.printingPlate.vo.PrintSource;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import com.mes.interfaces.api.handler.ApiControllerHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PrintingPlateControllerTest {
    private static final String API = "/api/manufacturerSide/printingPlate";
    private final PrintingPlateRepository plates = mock(PrintingPlateRepository.class);
    private final ProductionPieceService pieces = mock(ProductionPieceService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var controller = new PrintingPlateController(null, null, new AppPrintingPlateService(plates, pieces, null, null, null));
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
        verifyNoMoreInteractions(plates, pieces);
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
