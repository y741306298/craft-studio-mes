package com.mes.application.command.typesetting;

import com.mes.application.command.typesetting.layout.NormalizedFormeProperties;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NormalizedFormePropertiesTest {
    @ParameterizedTest
    @CsvSource({
            "1000.5, 244.5, 229.5",
            "1200, 45, 30",
            "1230, 15, 0",
            "1260, 15, 0"
    })
    void keepsLabelAndPaddingSeparateFromMachining(
            BigDecimal width, BigDecimal expectedExpand, BigDecimal extra) {
        var properties = new NormalizedFormeProperties();
        var configured = properties.getMachiningMode();
        configured.getExpand().setX(BigDecimal.valueOf(30));
        configured.getExpand().setY(BigDecimal.TEN);
        configured.getTranslation().setX(BigDecimal.ONE);
        configured.getTranslation().setY(BigDecimal.TWO);
        configured.setRotation(BigDecimal.valueOf(90));
        configured.getFlip().setAxis("y");

        var front = properties.marginFor(width, false);
        var back = properties.marginFor(width, true);
        assertEquals(BigDecimal.valueOf(15), front.left());
        assertEquals(extra, front.right());
        assertEquals(expectedExpand, front.left().add(front.right()));
        assertEquals(front.left(), back.right());
        assertEquals(front.right(), back.left());
        var mode = properties.buildMachiningMode();
        assertEquals(BigDecimal.ZERO, mode.getExpand().getX());
        assertEquals(BigDecimal.ZERO, mode.getExpand().getY());
        assertEquals(BigDecimal.ZERO, mode.getTranslation().getX());
        assertEquals(BigDecimal.ZERO, mode.getTranslation().getY());
        assertEquals(BigDecimal.valueOf(90), mode.getRotation());
        assertEquals("y", mode.getFlip().getAxis());
    }
}
