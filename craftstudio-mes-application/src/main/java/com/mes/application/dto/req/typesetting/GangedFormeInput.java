package com.mes.application.dto.req.typesetting;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

/** 拼接成功后交给制版工作流的 SVG 及来源分组。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class GangedFormeInput {
    private String svgUrl;
    private BigDecimal widthMm;
    private BigDecimal heightMm;
    private List<Section> sections;
    private String mirrorSvgUrl;
    private List<Section> mirrorSections;

    public GangedFormeInput(String svgUrl, BigDecimal widthMm, BigDecimal heightMm, List<Section> sections) {
        this(svgUrl, widthMm, heightMm, sections, null, null);
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Section {
        private String sourceResultId;
        private String svgGroupId;
        private BigDecimal topMm;
        private BigDecimal heightMm;
    }
}
