package com.mes.application.command.typesetting;

import com.alibaba.fastjson.JSON;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachining;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachiningItem;
import com.mes.domain.delivery.packagingBox.entity.PackagingBox;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.service.BoardPacking;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.domain.order.orderInfo.vo.LogisticsCarrierInfo;
import com.mes.domain.order.orderInfo.vo.ManufacturerInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.REMAINDER_BOARD;
import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.FULL_BOARD;
import static org.junit.jupiter.api.Assertions.*;

class NormalizedBackSlotTest {
    @Test
    void onlyExemptsKnownCarrierPresetsForThisFactory() {
        var otherFactory = order("other", "CUSTOM");
        otherFactory.getManufacturerInfo().setId("other-factory");
        var missing = order("missing", null);
        missing.setLogisticsCarrierInfo(null);
        assertEquals(Set.of("a", "b"), NormalizedBackSlot.ordersWithoutFolds("factory", List.of(
                order("a", "CUSTOM"), order("b", "DOOR_2_DOOR"), order("c", "EXPRESS"),
                order("unknown", null), missing, otherFactory)));
    }

    @ParameterizedTest
    @CsvSource({"CUSTOM,满版", "DOOR_2_DOOR,残版"})
    void skipsFullAndDirectFoldsBeforeLegacyRecovery(String preset, String type) {
        var board = board("a", "1200", null);
        board.setBoardType(type);
        var configured = new GlobalMachining();
        var exempt = NormalizedBackSlot.ordersWithoutFolds("factory", List.of(order("a", preset)));
        assertSame(configured, NormalizedBackSlot.full(configured, board, BigDecimal.ZERO, exempt,
                () -> fail("无需开背时不应回查折法")));
        assertNull(board.getBackFold());
    }

    @Test
    void ordinaryFullBoardStillRecoversMissingFold() {
        var board = board("a", "1200", null);
        board.setBoardType(FULL_BOARD);
        board.getElement().setHeight(BigDecimal.valueOf(2400));
        var global = NormalizedBackSlot.full(new GlobalMachining(), board, BigDecimal.ZERO, Set.of(), () -> null);
        assertEquals(BackFold.TWO, board.getBackFold());
        assertEquals("SP12", global.getItems().getFirst().getKnife());
    }

    @Test
    void skipsOnlyExemptSectionsAndPreservesOffsetsAndConfiguredMachining() {
        var a = board("a", "1000", BackFold.FOUR_VERTICAL);
        var b = board("b", "1000", BackFold.FOUR);
        var c = board("c", "1000", BackFold.FOUR_VERTICAL);
        var sections = List.of(section(a, "0"), section(b, "800"), section(c, "1600.003"));
        var exempt = NormalizedBackSlot.ordersWithoutFolds("factory",
                List.of(order("a", "CUSTOM"), order("b", "DOOR_2_DOOR"), order("c", "EXPRESS")));
        var configured = new GlobalMachining();
        var existing = new GlobalMachiningItem();
        configured.setItems(List.of(existing));
        var left = new BigDecimal("15.25");
        var mixed = NormalizedBackSlot.ganged(configured, sections, List.of(c, a, b), left, exempt);
        assertEquals(2, mixed.getItems().size());
        assertSame(existing, mixed.getItems().getFirst());
        var folds = mixed.getItems().getLast();
        assertEquals("SP12", folds.getKnife());
        var lines = folds.getParams().getFirst().getLines();
        assertEquals(4, lines.size());
        assertEquals(new BigDecimal("267.75"), lines.getFirst().getStart().getX());
        assertEquals(new BigDecimal("1600.003"), lines.getFirst().getStart().getY());
        assertEquals(new BigDecimal("2400.003"), lines.getFirst().getEnd().getY());
        assertSame(configured, NormalizedBackSlot.ganged(configured, sections.subList(0, 2),
                List.of(a, b), left, exempt));
        assertEquals(List.of(existing), configured.getItems());
    }

    @ParameterizedTest
    @CsvSource({"960.3,252.5,253", "1000,252.5,253", "1020,252.5,253",
            "1020.01,302.5,303", "1200,302.5,303", "1220,302.5,303"})
    void verticalLinesAndBoxSelectionUseTheSameStockWidth(String width, BigDecimal first, int folded) {
        var board = board("a", width, BackFold.FOUR_VERTICAL);
        var left = new BigDecimal("20.5");
        var lines = NormalizedBackSlot.full(new GlobalMachining(), board, left, Set.of(), () -> fail())
                .getItems().getFirst().getParams().getFirst().getLines();
        var middle = first.multiply(BigDecimal.TWO);
        var afterGap = middle.add(BigDecimal.TEN);
        assertEquals(List.of(first, middle, afterGap, afterGap.add(first)),
                lines.stream().map(line -> line.getStart().getX().subtract(left)).toList());
        assertEquals(new BigDecimal(width), board.getElement().getWidth());

        var chosen = BoardPacking.planSingleRemainder(board, List.of(box(folded - 1), box(folded)));
        assertEquals(folded, chosen.parcel().widthMm());
        assertEquals(BackFold.FOUR_VERTICAL, chosen.items().getFirst().fold());
        board.setBoardParcel(chosen.parcel());
        board.setBackFold(null);
        assertEquals(BackFold.FOUR_VERTICAL, BoardPacking.remainderFold(board));
    }

    @ParameterizedTest
    @CsvSource({"反面开槽,SP10,SLOT", "开背,SP12,CUTTING"})
    void keepsPieceSlotsWhenAllFoldLinesAreSkipped(String procedure, String knife, String machiningType) {
        var board = board("a", "1000", BackFold.FOUR);
        var exempt = NormalizedBackSlot.ordersWithoutFolds("factory", List.of(order("a", "CUSTOM")));
        var global = NormalizedBackSlot.ganged(new GlobalMachining(), List.of(section(board, "0")),
                List.of(board), BigDecimal.ZERO, exempt);
        assertTrue(global.getItems().isEmpty());

        var piece = new ProductionPiece();
        piece.setId("part");
        piece.setProcedureFlow(JSON.parseObject("""
                {"nodes":[{"nodeName":"%s","paramConfigs":[{"param":{"type":"LINES",
                  "lines":[{"start":{"x":1,"y":0},"end":{"x":1,"y":5}}]}}]}]}
                """.formatted(procedure), ProcedureFlow.class));
        var slots = NormalizedBackSlot.procedureSlots(List.of(piece));
        assertEquals(1, slots.size());
        assertEquals(knife, slots.getFirst().getKnife());
        assertEquals(machiningType, slots.getFirst().getMachiningType());
        assertEquals("part", slots.getFirst().getCompId());
    }

    @Test
    void keepsOpenBackAndSlotLinesSeparateOnTheSamePiece() {
        var piece = new ProductionPiece();
        piece.setId("part");
        piece.setProcedureFlow(JSON.parseObject("""
                {"nodes":[
                  {"nodeName":"反面开槽","paramConfigs":[{"param":{"type":"LINES",
                    "lines":[{"start":{"x":1,"y":0},"end":{"x":1,"y":5}}]}}]},
                  {"nodeName":"开背","paramConfigs":[
                    {"param":{"type":"LINES","lines":[{"start":{"x":1,"y":0},"end":{"x":1,"y":5}}]}},
                    {"param":{"type":"LINES","lines":[{"start":{"x":1,"y":0},"end":{"x":1,"y":5}},
                      {"start":{"x":2.25,"y":0},"end":{"x":2.25,"y":5}}]}}]}
                ]}
                """, ProcedureFlow.class));
        var items = NormalizedBackSlot.procedureSlots(List.of(piece));
        assertEquals(2, items.size());
        var slot = items.getFirst();
        assertEquals("SP10", slot.getKnife());
        assertEquals("SLOT", slot.getMachiningType());
        assertEquals(1, slot.getParam().getLines().size());

        var openBack = items.getLast();
        assertEquals("part", openBack.getCompId());
        assertEquals("SLOT", openBack.getCompType());
        assertEquals("SP12", openBack.getKnife());
        assertEquals("CUTTING", openBack.getMachiningType());
        assertEquals("LINES", openBack.getParam().getType());
        var lines = openBack.getParam().getLines();
        assertEquals(2, lines.size());
        assertEquals(slot.getParam().getLines().getFirst(), lines.getFirst());
        assertEquals(new BigDecimal("22.5"), lines.getLast().getStart().getX());
        assertEquals(BigDecimal.valueOf(50), lines.getLast().getEnd().getY());
    }

    @Test
    void reportsOpenBackProcedureAndPieceForInvalidLines() {
        var piece = new ProductionPiece();
        piece.setId("part");
        piece.setProcedureFlow(JSON.parseObject("""
                {"nodes":[{"nodeName":"开背","paramConfigs":[{"param":{"type":"LINES","lines":[]}}]}]}
                """, ProcedureFlow.class));
        var error = assertThrows(IllegalArgumentException.class,
                () -> NormalizedBackSlot.procedureSlots(List.of(piece)));
        assertEquals("开背缺少线段：part", error.getMessage());
    }

    @Test
    void fallsBackToHorizontalWhenStockWidthNoLongerFitsVertically() {
        var board = board("a", "1000", BackFold.FOUR_VERTICAL);
        board.getElement().setHeight(BigDecimal.valueOf(1000));
        var box = box(250);
        box.setBoxLength(BigDecimal.valueOf(1000));
        var chosen = BoardPacking.planSingleRemainder(board, List.of(box));
        assertEquals(BackFold.FOUR, chosen.items().getFirst().fold());
        board.setBoardParcel(chosen.parcel());
        board.setBackFold(BackFold.NONE);
        assertEquals(BackFold.FOUR, BoardPacking.remainderFold(board));
    }

    @Test
    void horizontalLinesStillUseActualWidthAndHeight() {
        var board = board("a", "960.3", BackFold.TWO);
        board.setTemplateCode("2/2");
        var line = NormalizedBackSlot.full(new GlobalMachining(), board, BigDecimal.TEN, Set.of(), () -> fail())
                .getItems().getFirst().getParams().getFirst().getLines().getFirst();
        assertEquals(new BigDecimal("970.3"), line.getEnd().getX());
        assertEquals(BigDecimal.valueOf(400), line.getStart().getY());
    }

    private OrderInfo order(String id, String preset) {
        var order = new OrderInfo();
        order.setOrderId(id);
        var manufacturer = new ManufacturerInfo();
        manufacturer.setId("factory");
        order.setManufacturerInfo(manufacturer);
        var carrier = new LogisticsCarrierInfo();
        carrier.setPresetType(preset);
        order.setLogisticsCarrierInfo(carrier);
        return order;
    }

    private TypesettingResultInfo board(String orderId, String width, BackFold fold) {
        var board = new TypesettingResultInfo();
        board.setId("board-" + orderId);
        board.setOrderId(orderId);
        board.setBoardType(REMAINDER_BOARD);
        board.setTemplateCode("1/1");
        board.setBackFold(fold);
        var size = new TypesettingElement();
        size.setWidth(new BigDecimal(width));
        size.setHeight(BigDecimal.valueOf(800));
        board.setElement(size);
        return board;
    }

    private GangedFormeSection section(TypesettingResultInfo board, String top) {
        return new GangedFormeSection(board.getId(), "group", new BigDecimal(top),
                board.getElement().getHeight(), board.getOrderId(), 1, "1/1");
    }

    private PackagingBox box(int width) {
        var box = new PackagingBox();
        box.setBoxLength(BigDecimal.valueOf(800));
        box.setBoxWidth(BigDecimal.valueOf(width));
        box.setHeight(BigDecimal.valueOf(20));
        return box;
    }
}
