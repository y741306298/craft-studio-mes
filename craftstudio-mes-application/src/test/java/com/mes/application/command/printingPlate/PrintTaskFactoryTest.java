package com.mes.application.command.printingPlate;

import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

class PrintTaskFactoryTest {
    @Test
    void includesAnchorSvgAndPngOnceInPrintMarksOnly() {
        var factory = new PrintTaskFactory(null, mock(ProductionPieceService.class));
        String base = "https://example.com/basetag/basetag-circle";
        var files = new PrintTaskFactory.PlateFiles("plate", "layout", "plate.json", null,
                List.of("label.png", base + ".svg", base + ".svg"), List.of("plate.plt"));
        var tasks = factory.buildWaiting("factory", files, Set.of());
        assertEquals(List.of("label.png", base + ".svg", base + ".png"), tasks.getFirst().getData().getMarks());
        assertEquals(List.of(), tasks.getLast().getData().getMarks());
    }
}
