package com.mes.domain.manufacturer.typesettingResult.entity;

import com.mes.domain.base.BaseEntity;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.vo.BoardParcel;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.NormalizedLabel;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultElement;
import com.piliofpala.craftstudio.shared.domain.product.mtoproduct.vo.MaterialConfig;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.Map;

@Data
@EqualsAndHashCode(callSuper = true)
public class TypesettingResult extends BaseEntity {
    public static final String FULL_BOARD = "满版";
    public static final String REMAINDER_BOARD = "残版";
    public static final List<Integer> NORMALIZED_BOARD_HEIGHTS_MM = List.of(2400, 1800, 1600);

    /** 新残版从排版回调起计时，旧数据用结果创建时间。 */
    public static boolean readyForDirectForme(BigDecimal height, Date pendingSince, Date created, Date cutoff) {
        Date since = pendingSince != null ? pendingSince : created;
        return cutoff != null && since != null && height != null && height.signum() > 0
                && !since.toInstant().plus(Duration.ofMinutes(2)).isAfter(cutoff.toInstant())
                && NORMALIZED_BOARD_HEIGHTS_MM.stream().anyMatch(h -> height.compareTo(BigDecimal.valueOf(h)) <= 0);
    }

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
    private TypesettingResultElement element;
    private MaterialConfig materialConfig;
    private String oriName;
    private String oriMaterialId;
    private String oriMaterialType;
    private List<String> materialConfigs;
    private String processingFlow;
    private TypesettingResultStatus status;
    /** 规范化排版的板型（满版、残版）。 */
    private String boardType;
    private Date pendingGangingSince;
    /** 原排版的折叠方案，NONE 表示无需开背，null 表示尚未计算。 */
    private BackFold backFold;
    /** 订单只有一个订单项且只含一个生产零件时为 true。 */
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
