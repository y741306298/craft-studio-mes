package com.mes.domain.manufacturer.printingPlate.entity;

import com.mes.domain.base.BaseEntity;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.printingPlate.vo.PrintingPlateElement;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
public class PrintingPlate extends BaseEntity {
    private String manufacturerMetaId;
    private String typesettingId;
    private String orderId;
    private String groupId;
    /** 从 1 开始的组内顺序，未分组的印版为空。 */
    private Integer groupOrder;
    private Integer parcelNumber;
    private String typesettingCode;
    private PrintingPlateElement element;
    private PrintingPlateStatus status;
    private Boolean isUrgent;
    private Integer quantity;
    private Integer leaveQuantity;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private java.util.List<String> layoutReleaseIds;
    private String deviceCode;
    private String deviceName;
    private String remark;
    private String layoutMode;
    private String layoutCategory;
    private Boolean requireJsonFile;
    private Boolean requirePltFile;
    private Boolean requireSvgFile;
    private String codeGenerateType;
    private String tempCodeFormat;
    private String anchorPointShape;
    private String templateCode;
    private Map<String, String> marks;
    private Boolean haveBlood;
}
