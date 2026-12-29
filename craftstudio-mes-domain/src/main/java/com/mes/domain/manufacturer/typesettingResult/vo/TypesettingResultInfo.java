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
    // 单图按量拼版预期的全部印版主键，按下发顺序保存。
    @Getter
    @Setter
    private List<String> quantityGroupPlateIds;
    // 按量拼版的有效原图张数，最后一张多印的位置不计工件。
    @Getter
    @Setter
    private Integer requestedCopies;

    /** 正面有反面图时会提交两面，反面记录本身只保存本面的 SVG。 */
    public boolean hasMirrorSvg() {
        return getElement() != null && getElement().getNestedMirrorSvg() != null
                && !getElement().getNestedMirrorSvg().isBlank();
    }

    /** 同图分段的来源 ID 相同，最上方的二维码标签不能被其余标签覆盖。 */
    public String gangingMarkKey(GangedFormeSection section, int index) {
        return "ganging:" + section.sourceResultId() + (quantityGroupPlateIds == null ? "" : ":" + index);
    }
}
