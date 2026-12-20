package com.mes.application.command.typesetting;

import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.service.TypesettingService;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.util.ReflectionTestUtils.setField;

class ProductionPieceReservationTest {
    private final AppTypesettingService service = new AppTypesettingService();
    private final TypesettingService layouts = mock(TypesettingService.class);

    @BeforeEach
    void setUp() {
        setField(service, "domainTypesettingService", layouts);
    }

    @Test
    void pairedLayoutsReserveOnlyFrontQuantitiesAndReportOnlyFrontIds() {
        when(layouts.findByProductionPieceSourceIds(Set.of("part"))).thenReturn(List.of(
                layout("1", "LAYOUT-A", 5), layout("2", "LAYOUT-A-Mirror", 5),
                layout("3", "LAYOUT-B", 4), layout("4", "LAYOUT-B-Mirror", 4)));

        assertNull(validate(9));
        assertEquals("PP1已被排版文件占用，可用数量=9，占用排版=[LAYOUT-A, LAYOUT-B]", validate(10));
    }

    @Test
    void mirrorIdentifiedByRecordIdDoesNotConsumeRemainingQuantity() {
        when(layouts.findByProductionPieceSourceIds(Set.of("part"))).thenReturn(List.of(
                layout("board", "LAYOUT-A", 12), layout("board-Mirror", "LAYOUT-A", 12)));

        assertNull(validate(6));
    }

    @Test
    void fullyReservedSingleSidedLayoutStillBlocksAnotherPiece() {
        when(layouts.findByProductionPieceSourceIds(Set.of("part"))).thenReturn(List.of(
                layout("1", "LAYOUT-A", 18)));

        assertEquals("PP1已被排版文件占用，可用数量=0，占用排版=[LAYOUT-A]", validate(1));
    }

    private String validate(int requested) {
        var piece = new ProductionPiece();
        piece.setId("part");
        piece.setProductionPieceId("PP1");
        piece.setQuantity(requested);
        return service.validateExistingProductionPieceReservations(List.of(piece), Map.of("part", 18));
    }

    private TypesettingInfo layout(String id, String typesettingId, int quantity) {
        var cell = new TypesettingSourceCell();
        cell.setSourceType("PRODUCTION_PIECE");
        cell.setSourceId("part");
        cell.setQuantity(quantity);
        var layout = new TypesettingInfo();
        layout.setId(id);
        layout.setTypesettingId(typesettingId);
        layout.setTypesettingCells(List.of(cell));
        return layout;
    }
}
