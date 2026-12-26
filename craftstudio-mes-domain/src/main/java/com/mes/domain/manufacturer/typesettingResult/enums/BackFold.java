package com.mes.domain.manufacturer.typesettingResult.enums;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** 横线从原板上缘量起，FOUR_VERTICAL 的竖线从左缘量起，单位为 mm。 */
public enum BackFold {
    NONE(1), TWO(2), THREE(3), FOUR(4), FOUR_VERTICAL(4);

    public static final int THICKNESS_MM = 5;
    private static final BigDecimal DEPTH = BigDecimal.valueOf(THICKNESS_MM);
    private static final BigDecimal NARROW_BOARD_MM = BigDecimal.valueOf(1020);
    private static final BigDecimal WIDE_BOARD_MM = BigDecimal.valueOf(1220);
    private final int layers;

    BackFold(int layers) {
        this.layers = layers;
    }

    public int layers() {
        return layers;
    }

    /** 只有装箱时才向上取整，开背坐标仍按原始精度计算。 */
    public int foldedLengthMm(BigDecimal span) {
        return usableLength(span).divide(BigDecimal.valueOf(layers), 0, RoundingMode.CEILING).intValueExact();
    }

    /** 竖折和 SP3 外框使用相同的板材规格。 */
    public static BigDecimal stockWidthMm(BigDecimal layoutWidth) {
        return layoutWidth.compareTo(NARROW_BOARD_MM) <= 0 ? NARROW_BOARD_MM : WIDE_BOARD_MM;
    }

    private BigDecimal usableLength(BigDecimal span) {
        int allowance = Math.max(0, layers - 2) * THICKNESS_MM;
        if (this == FOUR_VERTICAL && span != null && span.signum() > 0) {
            // 竖折时原图宽度仅用于选板，装箱和开背线均按整张板材计算。
            span = stockWidthMm(span);
        }
        if (span == null || span.compareTo(BigDecimal.valueOf(allowance)) <= 0) {
            throw new IllegalArgumentException("原板尺寸不足以折叠：" + span + "，折法：" + this);
        }
        return span.subtract(BigDecimal.valueOf(allowance));
    }

    private record Rule(int maxHeightMm, BackFold full, BackFold remainder) {
    }

    private static final List<Rule> MULTI_BOARD_RULES = List.of(
            new Rule(600, FOUR, NONE),
            new Rule(800, THREE, NONE),
            new Rule(1200, FOUR, TWO),
            new Rule(1600, THREE, TWO),
            new Rule(1800, FOUR, THREE));

    /** 仅恢复未记录折法的历史满版。新满版随整单装箱计算。 */
    public static BackFold forFullBoard(BigDecimal remainderHeight) {
        return remainderHeight == null ? TWO : ruleFor(remainderHeight).full();
    }

    public static BackFold forMultiBoardRemainder(BigDecimal height) {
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

    public List<BigDecimal> slotOffsetsMm(BigDecimal span) {
        if (this == NONE) {
            return List.of();
        }
        BigDecimal usable = usableLength(span);
        if (this == TWO) {
            return List.of(usable.divide(BigDecimal.TWO));
        }
        if (this == THREE) {
            BigDecimal first = usable.divide(BigDecimal.valueOf(3), 6, RoundingMode.HALF_UP);
            return List.of(first, first.add(DEPTH), span.subtract(first));
        }
        BigDecimal first = usable.divide(BigDecimal.valueOf(4));
        BigDecimal second = first.multiply(BigDecimal.TWO);
        BigDecimal third = second.add(DEPTH.multiply(BigDecimal.TWO));
        return List.of(first, second, third, third.add(first));
    }
}
