package com.mes.domain.manufacturer.printingPlate.vo;

import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement.PltObjectName;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class PrintingPlateElement {
    private BigDecimal utilization;
    private BigDecimal width;
    private BigDecimal height;
    private String json;
    private PltObjectName plt;
    private String formeSvg;
}
