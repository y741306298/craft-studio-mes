package com.mes.domain.manufacturer.typesettingResult.vo;

import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement.GridLines;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class TypesettingResultElement {
    private String nestedSvg;
    private String nestedMirrorSvg;
    private BigDecimal utilization;
    private BigDecimal width;
    private BigDecimal height;
    private GridLines gridLines;
}
