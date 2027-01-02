package com.mes.infra.dal.manufacurer.typesettingResult.po;

import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement.GridLines;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.vo.BoardParcel;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.NormalizedLabel;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultElement;
import com.mes.infra.base.BasePO;
import com.piliofpala.craftstudio.shared.domain.product.mtoproduct.vo.MaterialConfig;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.beans.BeanUtils;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "typesettingResult")
public class TypesettingResultPo extends BasePO<TypesettingResult> {
    private String manufacturerMetaId;
    private String typesettingId;
    private String orderId;
    private Integer parcelNumber;
    private BoardParcel boardParcel;
    private List<GangedFormeSection> gangedSections;
    // 反面只记录有画面的分段。来源残版唯一索引只由正面的 gangedSections 占用。
    private List<GangedFormeSection> mirrorSections;
    private Map<String, NormalizedLabel> normalizedLabels;
    // 单图按量拼版预期的全部印版主键，按下发顺序保存。
    private List<String> quantityGroupPlateIds;
    // 按量拼版的有效原图张数，最后一张多印的位置不计工件。
    private Integer requestedCopies;
    private Element element;
    private MaterialConfig materialConfig;
    private String oriName;
    private String oriMaterialId;
    private String oriMaterialType;
    private List<String> materialConfigs;
    private String processingFlow;
    private String status;
    private String boardType;
    private Date pendingGangingSince;
    private BackFold backFold;
    private Boolean singleBoard;
    private Boolean isUrgent;
    private Integer quantity;
    private Integer leaveQuantity;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private java.util.List<String> layoutReleaseIds;
    /** 算法回调失败，保留来源，客户通过排版释放接口处理。 */
    private Boolean nestingFailed;
    private List<TypesettingSourceCell> typesettingCells;
    private ProcedureFlow procedureFlow;
    private String remark;
    private String confirmationWorkflowId;
    private String confirmationPreviousStatus;
    private String deviceCode;
    private String deviceName;
    private String maskSvg;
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
    public TypesettingResult toDO() {
        TypesettingResult result = new TypesettingResult();
        BeanUtils.copyProperties(this, result, "element", "status");
        result.setStatus(TypesettingResultStatus.getByCode(status));
        if (element != null) {
            TypesettingResultElement value = new TypesettingResultElement();
            BeanUtils.copyProperties(element, value);
            result.setElement(value);
        }
        return result;
    }

    @Override
    protected TypesettingResultPo fromDO(TypesettingResult result) {
        BeanUtils.copyProperties(result, this, "element", "status");
        status = result.getStatus() == null ? null : result.getStatus().getCode();
        if (result.getElement() != null) {
            element = new Element();
            BeanUtils.copyProperties(result.getElement(), element);
        }
        return this;
    }

    @Data
    public static class Element {
        private String nestedSvg;
        private String nestedMirrorSvg;
        @Field(targetType = FieldType.DECIMAL128)
        private BigDecimal utilization;
        @Field(targetType = FieldType.DECIMAL128)
        private BigDecimal width;
        @Field(targetType = FieldType.DECIMAL128)
        private BigDecimal height;
        private GridLines gridLines;
    }
}
