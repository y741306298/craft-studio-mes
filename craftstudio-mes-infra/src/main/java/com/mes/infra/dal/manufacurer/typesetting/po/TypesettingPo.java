package com.mes.infra.dal.manufacurer.typesetting.po;

import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.piliofpala.craftstudio.shared.domain.product.mtoproduct.vo.MaterialConfig;
import com.mes.infra.base.BasePO;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.List;
import java.util.Map;

@EqualsAndHashCode(callSuper = true)
@Data
@Document(collection = "typesetting")
public class TypesettingPo extends BasePO<TypesettingInfo> {
    private String manufacturerMetaId;
    private String typesettingId;
    private TypesettingElement element;
    private MaterialConfig materialConfig;
    private String oriName;
    private String oriMaterialId;
    private String oriMaterialType;
    private List<String> materialConfigs;
    private String processingFlow;
    private String status;
    private String confirmationWorkflowId;
    private String confirmationPreviousStatus;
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
    public TypesettingInfo toDO() {
        TypesettingInfo typesettingInfo = new TypesettingInfo();
        typesettingInfo.setId(getId());
        typesettingInfo.setCreateTime(getCreateTime());
        typesettingInfo.setUpdateTime(getUpdateTime());
        typesettingInfo.setManufacturerMetaId(this.manufacturerMetaId);
        typesettingInfo.setTypesettingId(this.typesettingId);
        typesettingInfo.setElement(this.element);
        typesettingInfo.setMaterialConfig(this.materialConfig);
        typesettingInfo.setOriName(this.oriName);
        typesettingInfo.setOriMaterialId(this.oriMaterialId);
        typesettingInfo.setOriMaterialType(this.oriMaterialType);
        typesettingInfo.setMaterialConfigs(this.materialConfigs);
        typesettingInfo.setProcessingFlow(this.processingFlow);
        typesettingInfo.setStatus(this.status);
        typesettingInfo.setConfirmationWorkflowId(this.confirmationWorkflowId);
        typesettingInfo.setConfirmationPreviousStatus(this.confirmationPreviousStatus);
        typesettingInfo.setIsUrgent(this.isUrgent);
        typesettingInfo.setQuantity(this.quantity);
        typesettingInfo.setLeaveQuantity(this.leaveQuantity);
        typesettingInfo.setLayoutReleaseIds(layoutReleaseIds);
        typesettingInfo.setNestingFailed(nestingFailed);
        typesettingInfo.setTypesettingCells(this.typesettingCells);
        typesettingInfo.setProcedureFlow(this.procedureFlow);
        typesettingInfo.setRemark(this.remark);
        typesettingInfo.setDeviceCode(this.deviceCode);
        typesettingInfo.setDeviceName(this.deviceName);
        typesettingInfo.setMaskSvg(this.maskSvg);
        typesettingInfo.setLayoutMode(this.layoutMode);
        typesettingInfo.setLayoutCategory(this.layoutCategory);
        typesettingInfo.setRequireJsonFile(this.requireJsonFile);
        typesettingInfo.setRequirePltFile(this.requirePltFile);
        typesettingInfo.setRequireSvgFile(this.requireSvgFile);
        typesettingInfo.setCodeGenerateType(this.codeGenerateType);
        typesettingInfo.setTempCodeFormat(this.tempCodeFormat);
        typesettingInfo.setAnchorPointShape(this.anchorPointShape);
        typesettingInfo.setTemplateCode(this.templateCode);
        typesettingInfo.setMarks(this.marks);
        typesettingInfo.setHaveBlood(this.haveBlood);
        return typesettingInfo;
    }

    @Override
    protected BasePO<TypesettingInfo> fromDO(TypesettingInfo _do) {
        this.typesettingId = _do.getTypesettingId();
        this.element = _do.getElement();
        this.materialConfig = _do.getMaterialConfig();
        this.oriName = _do.getOriName();
        this.oriMaterialId = _do.getOriMaterialId();
        this.oriMaterialType = _do.getOriMaterialType();
        this.materialConfigs = _do.getMaterialConfigs();
        this.processingFlow = _do.getProcessingFlow();
        this.status = _do.getStatus();
        this.confirmationWorkflowId = _do.getConfirmationWorkflowId();
        this.confirmationPreviousStatus = _do.getConfirmationPreviousStatus();
        this.isUrgent = _do.getIsUrgent();
        this.quantity = _do.getQuantity();
        this.leaveQuantity = _do.getLeaveQuantity();
        this.layoutReleaseIds = _do.getLayoutReleaseIds();
        this.nestingFailed = _do.getNestingFailed();
        this.manufacturerMetaId = _do.getManufacturerMetaId();
        this.typesettingCells = _do.getTypesettingCells();
        this.procedureFlow = _do.getProcedureFlow();
        this.remark = _do.getRemark();
        this.deviceCode = _do.getDeviceCode();
        this.deviceName = _do.getDeviceName();
        this.maskSvg = _do.getMaskSvg();
        this.layoutMode = _do.getLayoutMode();
        this.layoutCategory = _do.getLayoutCategory();
        this.requireJsonFile = _do.getRequireJsonFile();
        this.requirePltFile = _do.getRequirePltFile();
        this.requireSvgFile = _do.getRequireSvgFile();
        this.codeGenerateType = _do.getCodeGenerateType();
        this.tempCodeFormat = _do.getTempCodeFormat();
        this.anchorPointShape = _do.getAnchorPointShape();
        this.templateCode = _do.getTemplateCode();
        this.marks = _do.getMarks();
        this.haveBlood = _do.getHaveBlood();
        return this;
    }
}
