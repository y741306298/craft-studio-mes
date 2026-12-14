package com.mes.application.command.printingPlate.vo;

import com.mes.application.command.print.vo.PendingPrintTypesettingVO;
import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.printingPlate.vo.PrintingPlateElement;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultElement;
import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.BeanUtils;

@Getter
@Setter
public class PrintingPlateListItemVO extends PendingPrintTypesettingVO {
    private String groupId;
    private Integer groupOrder;
    private String orderId;
    private Integer parcelNumber;
    private String typesettingCode;

    public static PrintingPlateListItemVO from(PrintingPlate plate, TypesettingResult layout) {
        var item = new PrintingPlateListItemVO();
        // 打印状态、数量、设备、时间和分组以印版为准，排版结果只补充印版未存储的字段。
        BeanUtils.copyProperties(plate, item, "status", "element");
        item.setStatus(plate.getStatus() == null ? null : plate.getStatus().getCode());
        if (layout != null) {
            item.setMaterialConfig(layout.getMaterialConfig());
            item.setMaterialConfigs(layout.getMaterialConfigs());
            item.setProcessingFlow(layout.getProcessingFlow());
            item.setProcedureFlow(layout.getProcedureFlow());
            item.setTypesettingCells(layout.getTypesettingCells());
            item.setMaskSvg(layout.getMaskSvg());
        }
        item.setElement(mergeElement(plate.getElement(), layout == null ? null : layout.getElement()));
        item.formatForPrint();
        return item;
    }

    private static TypesettingElement mergeElement(PrintingPlateElement plate, TypesettingResultElement layout) {
        if (plate == null && layout == null) {
            return null;
        }
        var element = new TypesettingElement();
        if (plate != null) {
            BeanUtils.copyProperties(plate, element);
        }
        if (layout != null) {
            element.setNestedSvg(layout.getNestedSvg());
            element.setNestedMirrorSvg(layout.getNestedMirrorSvg());
            element.setGridLines(layout.getGridLines());
            if (element.getWidth() == null) {
                element.setWidth(layout.getWidth());
            }
            if (element.getHeight() == null) {
                element.setHeight(layout.getHeight());
            }
            if (element.getUtilization() == null) {
                element.setUtilization(layout.getUtilization());
            }
        }
        return element;
    }
}
