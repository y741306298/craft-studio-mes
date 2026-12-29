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
    /** 仅单图按量拼版设置。普通多来源拼版仍禁止重复来源。 */
    private Integer totalQuantity;
    /** 非待拼原图仅作模板，分段引用本次任务的独立副本。 */
    private String templateResultId;
    /** 按量工作流传入的目标板高，历史工作流没有此字段。 */
    private Integer targetHeightMm;

    public GangedFormeInput(String svgUrl, BigDecimal widthMm, BigDecimal heightMm, List<Section> sections,
                            String mirrorSvgUrl, List<Section> mirrorSections, Integer totalQuantity) {
        this(svgUrl, widthMm, heightMm, sections, mirrorSvgUrl, mirrorSections, totalQuantity, null, null);
    }

    public GangedFormeInput(String svgUrl, BigDecimal widthMm, BigDecimal heightMm, List<Section> sections,
                            String mirrorSvgUrl, List<Section> mirrorSections) {
        this(svgUrl, widthMm, heightMm, sections, mirrorSvgUrl, mirrorSections, null);
    }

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
