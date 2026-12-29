package com.mes.application.command.typesetting;

import java.math.BigDecimal;
import java.util.Collections;

import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.NORMALIZED_BOARD_HEIGHTS_MM;

/** 同一原图只计算一次大板的排法。余数按原尺寸直接制版。 */
public record QuantityGangingPlan(int capacity, int sheetQuantity, int directQuantity) {
    public static final int MAX_HEIGHT_MM = Collections.max(NORMALIZED_BOARD_HEIGHTS_MM);

    public static QuantityGangingPlan of(BigDecimal heightMm, int totalQuantity) {
        if (totalQuantity <= 0) {
            throw new IllegalArgumentException("总数量必须为正整数");
        }
        BigDecimal limit = BigDecimal.valueOf(MAX_HEIGHT_MM);
        if (heightMm == null || heightMm.compareTo(NormalizedCutting.BORDER_GAP_MM) <= 0
                || heightMm.compareTo(limit) > 0) {
            throw new IllegalArgumentException("原版高度必须大于 SP3 留桥尺寸且不超过 " + MAX_HEIGHT_MM + " mm");
        }
        int capacity = limit.divideToIntegralValue(heightMm).intValueExact();
        return capacity == 1 ? new QuantityGangingPlan(1, 0, totalQuantity)
                : new QuantityGangingPlan(capacity, totalQuantity / capacity, totalQuantity % capacity);
    }
}
