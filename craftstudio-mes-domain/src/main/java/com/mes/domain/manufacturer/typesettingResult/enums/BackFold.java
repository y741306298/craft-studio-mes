package com.mes.domain.manufacturer.typesettingResult.enums;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** 自动排版的折叠方案，开背位置以来源板上边缘为原点，单位为 mm。 */
public enum BackFold {
    NONE, TWO, THREE, FOUR;

    private record Rule(int maxHeightMm, BackFold full, BackFold remainder) {
    }

    private static final List<Rule> MULTI_BOARD_RULES = List.of(
            new Rule(600, FOUR, NONE),
            new Rule(800, THREE, NONE),
            new Rule(1200, FOUR, TWO),
            new Rule(1600, THREE, TWO),
            new Rule(1800, FOUR, THREE));

    public static BackFold forFullBoard(BigDecimal remainderHeight) {
        return remainderHeight == null ? TWO : ruleFor(remainderHeight).full();
    }

    public static BackFold forRemainder(BigDecimal height, boolean singleResult) {
        if (singleResult) {
            return height.compareTo(BigDecimal.valueOf(1600)) > 0 ? TWO : NONE;
        }
        return ruleFor(height).remainder();
    }

    private static Rule ruleFor(BigDecimal height) {
        for (Rule rule : MULTI_BOARD_RULES) {
            if (height.compareTo(BigDecimal.valueOf(rule.maxHeightMm())) <= 0) {
                return rule;
            }
        }
        throw new IllegalArgumentException("多张排版的残版高度超出开背规则：" + height);
    }

    public List<BigDecimal> slotOffsetsMm(BigDecimal height, BigDecimal thickness) {
        if (this == NONE) {
            return List.of();
        }
        if (height == null || height.signum() <= 0) {
            throw new IllegalArgumentException("开背缺少有效的原板高度");
        }
        if (this == TWO) {
            return List.of(height.divide(BigDecimal.TWO));
        }
        if (thickness == null || thickness.signum() <= 0 || thickness.multiply(BigDecimal.TWO).compareTo(height) >= 0) {
            throw new IllegalArgumentException("开背缺少有效的材料厚度 materialConfig.materialSnapshot.depth");
        }
        if (this == THREE) {
            BigDecimal first = thirdOf(height.subtract(thickness));
            // 第二道线按 (h - 3 mm) / 3 + d，第一道线按 (h - d) / 3。
            BigDecimal second = thirdOf(height.subtract(BigDecimal.valueOf(3))).add(thickness);
            return List.of(first, second, height.subtract(first));
        }
        BigDecimal twiceThickness = thickness.multiply(BigDecimal.TWO);
        BigDecimal first = height.subtract(twiceThickness).divide(BigDecimal.valueOf(4));
        BigDecimal second = first.multiply(BigDecimal.TWO);
        BigDecimal third = second.add(twiceThickness);
        return List.of(first, second, third, third.add(first));
    }

    private static BigDecimal thirdOf(BigDecimal length) {
        return length.divide(BigDecimal.valueOf(3), 6, RoundingMode.HALF_UP);
    }
}
