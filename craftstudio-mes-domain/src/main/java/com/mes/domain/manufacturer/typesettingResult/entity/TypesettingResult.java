package com.mes.domain.manufacturer.typesettingResult.entity;

import com.mes.domain.base.BaseEntity;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultElement;
import com.piliofpala.craftstudio.shared.domain.product.mtoproduct.vo.MaterialConfig;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
public class TypesettingResult extends BaseEntity {
    private String manufacturerMetaId;
    private String typesettingId;
    private String orderId;
    private Integer parcelNumber;
    private TypesettingResultElement element;
    private MaterialConfig materialConfig;
    private String oriName;
    private String oriMaterialId;
    private String oriMaterialType;
    private List<String> materialConfigs;
    private String processingFlow;
    private TypesettingResultStatus status;
    /** 规范化排版的板型（单板、满版、残版）。 */
    private String boardType;
    private Boolean isUrgent;
    private Integer quantity;
    private Integer leaveQuantity;
    private List<TypesettingSourceCell> typesettingCells;
    private ProcedureFlow procedureFlow;
    private String remark;
    private String confirmationWorkflowId;
    private String confirmationPreviousStatus;
    private String deviceCode;
    private String deviceName;
    private String maskSvg;
    private String layoutMode;
    private String description;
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
