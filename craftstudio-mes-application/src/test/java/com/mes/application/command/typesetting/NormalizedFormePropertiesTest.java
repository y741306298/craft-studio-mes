package com.mes.application.command.typesetting;

import com.mes.application.command.typesetting.layout.NormalizedFormeProperties;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NormalizedFormePropertiesTest {
    @ParameterizedTest
    @CsvSource({
            "1050, 0, 200, 200",
            "1020.5, 30, 229.5, 199.5",
            "1220, 30, 30, 0",
            "1260, 30, 30, 0"
    })
    void onlyAddsMissingWidthAndShiftsTheBack(BigDecimal width, BigDecimal configuredExpand,
                                               BigDecimal expectedExpand, BigDecimal extra) {
        var properties = new NormalizedFormeProperties();
        var configured = properties.getMachiningMode();
        configured.getExpand().setX(configuredExpand);
        configured.getExpand().setY(BigDecimal.TEN);
        configured.getTranslation().setX(BigDecimal.ONE);
        configured.getTranslation().setY(BigDecimal.TWO);
        configured.setRotation(BigDecimal.valueOf(90));
        configured.getFlip().setAxis("y");

        var front = properties.machiningModeFor(width, false);
        var back = properties.machiningModeFor(width, true);
        assertEquals(expectedExpand, front.getExpand().getX());
        assertEquals(front.getExpand(), back.getExpand());
        assertEquals(BigDecimal.ONE, front.getTranslation().getX());
        assertEquals(BigDecimal.ONE.add(extra), back.getTranslation().getX());
        assertEquals(BigDecimal.TEN, back.getExpand().getY());
        assertEquals(BigDecimal.TWO, back.getTranslation().getY());
        assertEquals(BigDecimal.valueOf(90), back.getRotation());
        assertEquals("y", back.getFlip().getAxis());
        assertEquals(configuredExpand, configured.getExpand().getX());
        assertEquals(BigDecimal.ONE, configured.getTranslation().getX());
    }
}
