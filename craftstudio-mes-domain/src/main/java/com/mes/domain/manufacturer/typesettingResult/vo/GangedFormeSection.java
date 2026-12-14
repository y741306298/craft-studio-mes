package com.mes.domain.manufacturer.typesettingResult.vo;

import java.math.BigDecimal;

/** 拼版 SVG 中一张来源残版的分组位置与标签信息。 */
public record GangedFormeSection(String sourceResultId, String svgGroupId, BigDecimal topMm,
                                BigDecimal heightMm, String orderId, int parcelNumber, String templateCode,
                                BoardParcel boardParcel) {
    public GangedFormeSection(String sourceResultId, String svgGroupId, BigDecimal topMm, BigDecimal heightMm,
                             String orderId, int parcelNumber, String templateCode) {
        this(sourceResultId, svgGroupId, topMm, heightMm, orderId, parcelNumber, templateCode, null);
    }
}
