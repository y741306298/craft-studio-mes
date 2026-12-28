package com.mes.application.command.typesetting;

import com.mes.application.command.api.req.FormeGenerationRequest.Line;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachining;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.GlobalMachiningItem;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.MachiningMode;
import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.Margin;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.BooleanNode;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class NormalizedCuttingTest {
    @Test
    void explicitlyDisablesAutomaticMicroJoints() {
        var mode = JsonMapper.builder().build().valueToTree(new MachiningMode());
        assertEquals(BooleanNode.FALSE, mode.get("microJoint"));
    }

    @ParameterizedTest
    @CsvSource({"1000,false,15,233,0,1020,508.5,511.5", "1200,false,15,33,0,1220,608.5,611.5",
                "1000,true,233,15,228,1248,736.5,739.5", "1200,true,33,15,28,1248,636.5,639.5"})
    void keepsMarkAndCentersThreeMmGapsOnBothSides(String width, boolean mirror, BigDecimal leftMargin,
                                                  BigDecimal rightMargin, BigDecimal left, BigDecimal right,
                                                  BigDecimal gapLeft, BigDecimal gapRight) {
        var board = board("a", width, "800");
        var margin = new Margin(leftMargin, BigDecimal.ZERO, rightMargin, BigDecimal.ZERO);
        var configured = new GlobalMachining();
        var skipped = NormalizedBackSlot.full(configured, board, margin.left(), Set.of("a"), () -> fail());
        var global = NormalizedCutting.withLayoutBorder(skipped, board.getElement(), margin, mirror);
        assertEquals(1, global.getItems().size());
        var item = global.getItems().getFirst();
        assertEquals("SP3", item.getKnife());
        assertEquals("CUTTING", item.getMachiningType());
        assertEquals(1, item.getParams().size());
        var param = item.getParams().getFirst();
        assertEquals("LINES", param.getType());
        var lines = param.getLines();
        assertEquals(8, lines.size());
        var top = BigDecimal.ZERO;
        var bottom = BigDecimal.valueOf(800);
        var gapTop = new BigDecimal("398.5");
        var gapBottom = new BigDecimal("401.5");
        assertLine(lines.get(0), left, top, gapLeft, top);
        assertLine(lines.get(1), gapRight, top, right, top);
        assertLine(lines.get(2), right, top, right, gapTop);
        assertLine(lines.get(3), right, gapBottom, right, bottom);
        assertLine(lines.get(4), right, bottom, gapRight, bottom);
        assertLine(lines.get(5), gapLeft, bottom, left, bottom);
        assertLine(lines.get(6), left, bottom, left, gapBottom);
        assertLine(lines.get(7), left, gapTop, left, top);
        assertTrue(configured.getItems().isEmpty());
    }

    @Test
    void addsOneBorderToCombinedLayoutAndKeepsGlobalItemsOnRetry() {
        var a = board("a", "960.375", "800");
        var b = board("b", "960.375", "600.003");
        var sections = List.of(section(a, "0"), section(b, "800"));
        var combined = board("combined", "960.375", "1400.003").getElement();
        var margin = new Margin(new BigDecimal("15.25"), new BigDecimal("2.75"),
                new BigDecimal("272.375"), BigDecimal.TEN);
        var configured = new GlobalMachining();
        var existing = new GlobalMachiningItem();
        existing.setKnife("configured");
        configured.setItems(List.of(existing));
        var folds = NormalizedBackSlot.ganged(configured, sections, List.of(a, b), margin.left(), Set.of("b"));
        var result = NormalizedCutting.withLayoutBorder(folds, combined, margin, false);
        assertEquals(List.of("configured", "SP12", "SP3"),
                result.getItems().stream().map(GlobalMachiningItem::getKnife).toList());
        var lines = result.getItems().getLast().getParams().getFirst().getLines();
        assertEquals(8, lines.size());
        var right = new BigDecimal("1020");
        assertLine(lines.get(2), right, margin.top(), right, new BigDecimal("701.2515"));
        assertLine(lines.get(3), right, new BigDecimal("704.2515"), right, new BigDecimal("1402.753"));
        assertEquals(result, NormalizedCutting.withLayoutBorder(folds, combined, margin, false));
        assertEquals(2, folds.getItems().size());
        assertEquals(List.of(existing), configured.getItems());
    }

    @ParameterizedTest
    @CsvSource({"3", "2.99"})
    void rejectsBordersTooShortForTwoCuts(String height) {
        var element = board("a", "1000", height).getElement();
        var margin = new Margin(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        assertThrows(IllegalArgumentException.class,
                () -> NormalizedCutting.withLayoutBorder(new GlobalMachining(), element, margin, false));
    }

    private static void assertLine(Line line, BigDecimal x1, BigDecimal y1, BigDecimal x2, BigDecimal y2) {
        assertEquals(x1, line.getStart().getX());
        assertEquals(y1, line.getStart().getY());
        assertEquals(x2, line.getEnd().getX());
        assertEquals(y2, line.getEnd().getY());
    }

    private static TypesettingResultInfo board(String id, String width, String height) {
        var board = new TypesettingResultInfo();
        board.setId(id);
        board.setOrderId(id);
        board.setBackFold(BackFold.FOUR_VERTICAL);
        var element = new TypesettingElement();
        element.setWidth(new BigDecimal(width));
        element.setHeight(new BigDecimal(height));
        board.setElement(element);
        return board;
    }

    private static GangedFormeSection section(TypesettingResultInfo board, String top) {
        return new GangedFormeSection(board.getId(), "g", new BigDecimal(top), board.getElement().getHeight(),
                board.getOrderId(), 1, "1/1");
    }
}
