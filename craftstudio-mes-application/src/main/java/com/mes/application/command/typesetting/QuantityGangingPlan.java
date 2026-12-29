package com.mes.application.command.typesetting;

import java.math.BigDecimal;
import java.util.Collections;

import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.NORMALIZED_BOARD_HEIGHTS_MM;

/** 纵向同图拼版，仅按调用方指定的画布计算容量。 */
public record QuantityGangingPlan(int capacity, int sheetQuantity, int directQuantity) {
    private static final int MAX_HEIGHT_MM = Collections.max(NORMALIZED_BOARD_HEIGHTS_MM);

    public static QuantityGangingPlan of(BigDecimal heightMm, int totalQuantity, int targetHeight) {
        validate(heightMm, totalQuantity);
        if (targetHeight <= 0 || targetHeight > MAX_HEIGHT_MM) {
            throw new IllegalArgumentException("目标高度必须为正整数且不超过 " + MAX_HEIGHT_MM + " mm");
        }
        var fit = BigDecimal.valueOf(targetHeight).divideAndRemainder(heightMm);
        if (fit[1].signum() != 0) {
            throw new IllegalArgumentException("纵向拼版目标高度必须是原图高度的正整数倍");
        }
        int capacity = fit[0].intValueExact();
        return new QuantityGangingPlan(capacity, 1 + (totalQuantity - 1) / capacity, 0);
    }

    private static void validate(BigDecimal heightMm, int totalQuantity) {
        if (totalQuantity <= 0) {
            throw new IllegalArgumentException("总数量必须为正整数");
        }
        BigDecimal limit = BigDecimal.valueOf(MAX_HEIGHT_MM);
        if (heightMm == null || heightMm.compareTo(NormalizedCutting.BORDER_GAP_MM) <= 0
                || heightMm.compareTo(limit) > 0) {
            throw new IllegalArgumentException("原版高度必须大于 SP4 留桥尺寸且不超过 " + MAX_HEIGHT_MM + " mm");
        }
    }

    /** 已入队旧任务的 SVG 和分组不能按新规则重算。 */
    static QuantityGangingPlan legacy(BigDecimal heightMm, int totalQuantity) {
        validate(heightMm, totalQuantity);
        int capacity = BigDecimal.valueOf(MAX_HEIGHT_MM).divideToIntegralValue(heightMm).intValueExact();
        return capacity == 1 ? new QuantityGangingPlan(1, 0, totalQuantity)
                : new QuantityGangingPlan(capacity, totalQuantity / capacity, totalQuantity % capacity);
    }
}
