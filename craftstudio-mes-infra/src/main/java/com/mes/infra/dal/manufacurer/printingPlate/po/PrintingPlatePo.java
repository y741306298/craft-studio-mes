package com.mes.infra.dal.manufacurer.printingPlate.po;

import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.printingPlate.vo.PrintingPlateElement;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement.PltObjectName;
import com.mes.infra.base.BasePO;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.beans.BeanUtils;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

import java.math.BigDecimal;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "printingPlate")
public class PrintingPlatePo extends BasePO<PrintingPlate> {
    private String manufacturerMetaId;
    private String typesettingId;
    private String orderId;
    private String groupId;
    private Integer groupOrder;
    private Integer parcelNumber;
    private String typesettingCode;
    private Element element;
    private String status;
    private Boolean isUrgent;
    private Integer quantity;
    private Integer leaveQuantity;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private java.util.List<String> layoutReleaseIds;
    /** 整版完成处理中的幂等标识，仅用于仓储层并发控制。 */
    private String completionId;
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

    @Override
    public PrintingPlate toDO() {
        PrintingPlate plate = new PrintingPlate();
        BeanUtils.copyProperties(this, plate, "element", "status");
        plate.setStatus(PrintingPlateStatus.getByCode(status));
        if (element != null) {
            PrintingPlateElement value = new PrintingPlateElement();
            BeanUtils.copyProperties(element, value);
            plate.setElement(value);
        }
        return plate;
    }

    @Override
    protected PrintingPlatePo fromDO(PrintingPlate plate) {
        BeanUtils.copyProperties(plate, this, "element", "status");
        status = plate.getStatus() == null ? null : plate.getStatus().getCode();
        if (plate.getElement() != null) {
            element = new Element();
            BeanUtils.copyProperties(plate.getElement(), element);
        }
        return this;
    }

    @Data
    public static class Element {
        @Field(targetType = FieldType.DECIMAL128)
        private BigDecimal utilization;
        @Field(targetType = FieldType.DECIMAL128)
        private BigDecimal width;
        @Field(targetType = FieldType.DECIMAL128)
        private BigDecimal height;
        private String json;
        private PltObjectName plt;
        private String formeSvg;
    }
}
