package com.mes.domain.manufacturer.typesettingResult.vo;

import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/** 供排版和印版流程复用现有算法参数的数据视图。 */
public class TypesettingResultInfo extends TypesettingInfo {
    @Getter
    @Setter
    private String boardType;
    @Getter
    @Setter
    private BackFold backFold;
    @Getter
    @Setter
    private Boolean singleBoard;
    @Getter
    @Setter
    private String orderId;
    @Getter
    @Setter
    private Integer parcelNumber;
    @Getter
    @Setter
    private BoardParcel boardParcel;
    @Getter
    @Setter
    private List<GangedFormeSection> gangedSections;
}
