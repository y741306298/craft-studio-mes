package com.mes.domain.manufacturer.typesettingResult.vo;

import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import lombok.Getter;
import lombok.Setter;

import java.util.Date;
import java.util.List;

/** 供排版和印版流程复用现有算法参数的数据视图。 */
public class TypesettingResultInfo extends TypesettingInfo {
    @Getter
    @Setter
    private String boardType;
    @Getter
    @Setter
    private Date pendingGangingSince;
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
    // 反面只记录有画面的分段。来源残版唯一索引只由正面的 gangedSections 占用。
    @Getter
    @Setter
    private List<GangedFormeSection> mirrorSections;
}
