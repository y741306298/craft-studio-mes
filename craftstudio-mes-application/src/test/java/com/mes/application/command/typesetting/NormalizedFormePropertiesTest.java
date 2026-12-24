package com.mes.application.command.typesetting;

import com.mes.application.command.api.req.NormalizedFormeGenerationRequest.Margin;
import com.mes.application.command.typesetting.layout.NormalizedFormeProperties;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NormalizedFormePropertiesTest {
    @ParameterizedTest
    @CsvSource({
            "1000.5, 249.5, 199.5",
            "1200, 50, 0",
            "1260, 50, 0"
    })
    void preservesAllFourConfiguredSidesAndAddsLabelAndMissingWidth(
            BigDecimal width, BigDecimal expectedExpand, BigDecimal extra) {
        var properties = new NormalizedFormeProperties();
        var configured = properties.getMachiningMode();
        // 左 1、右 29、上 2、下 8 mm，另加左侧 20 mm 标签。
        configured.getExpand().setX(BigDecimal.valueOf(30));
        configured.getExpand().setY(BigDecimal.TEN);
        configured.getTranslation().setX(BigDecimal.ONE);
        configured.getTranslation().setY(BigDecimal.TWO);
        configured.setRotation(BigDecimal.valueOf(90));
        configured.getFlip().setAxis("y");

        var front = properties.machiningModeFor(width, false);
        var back = properties.machiningModeFor(width, true);
        assertEquals(expectedExpand, front.getExpand().getX());
        assertEquals(front.getExpand(), back.getExpand());
        assertEquals(BigDecimal.valueOf(21), front.getTranslation().getX());
        assertEquals(BigDecimal.valueOf(21).add(extra), back.getTranslation().getX());
        var frontMargin = Margin.from(front);
        var backMargin = Margin.from(back);
        assertEquals(BigDecimal.valueOf(21), frontMargin.left());
        assertEquals(BigDecimal.valueOf(29).add(extra), frontMargin.right());
        assertEquals(BigDecimal.valueOf(21).add(extra), backMargin.left());
        assertEquals(0, BigDecimal.valueOf(29).compareTo(backMargin.right()));
        assertEquals(BigDecimal.TWO, backMargin.top());
        assertEquals(BigDecimal.valueOf(8), backMargin.bottom());
        assertEquals(BigDecimal.TEN, back.getExpand().getY());
        assertEquals(BigDecimal.TWO, back.getTranslation().getY());
        assertEquals(BigDecimal.valueOf(90), back.getRotation());
        assertEquals("y", back.getFlip().getAxis());
        assertEquals(BigDecimal.valueOf(30), configured.getExpand().getX());
        assertEquals(BigDecimal.ONE, configured.getTranslation().getX());
    }
}
