package com.mes.domain.manufacturer.typesetting.entity;

import com.mes.domain.base.BaseEntity;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.piliofpala.craftstudio.shared.domain.product.mtoproduct.vo.MaterialConfig;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;
import java.util.Map;

@EqualsAndHashCode(callSuper = true)
@Data
public class TypesettingInfo extends BaseEntity {
    private String manufacturerMetaId;
    //排版文件
    private String typesettingId;
    /**
     * 排版算法返回结果（单条）：
     * - nestedSvg
     * - utilization
     * - width
     * - height
     */
    private TypesettingElement element;
    private MaterialConfig materialConfig;
    /**
     * Mirror plate original material name before materialConfig is replaced by accessory material.
     */
    private String oriName;
    /**
     * Mirror plate original material id before materialConfig is replaced by accessory material.
     */
    private String oriMaterialId;
    /**
     * Mirror plate original material type before materialConfig is replaced by accessory material.
     */
    private String oriMaterialType;
    private List<String> materialConfigs;
    private String processingFlow;
    private String status;
    private String confirmationWorkflowId;
    private String confirmationPreviousStatus;
    /**
     * 是否加急。来源零件或来源印版存在加急时，本次新生成排版记录会标记为加急。
     */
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
    /**
     * 打印设备编号
     */
    private String deviceCode;
    /**
     * 打印设备名称
     */
    private String deviceName;
    /**
     * 参与排版用的轮廓SVG（来源由上游工序补充）
     */
    private String maskSvg;
    /**
     * 排版方式，可编辑：
     * shaped_cutting_plt_qr_circle / shaped_cutting_plt_qr_square /
     * xy_cutting_aux_line_caifu_a20pr0 / xy_cutting_aux_line_caifu_a30_small_graph /
 * xy_cutting_aux_line_caifu_a30_large_board /
 * xy_cutting_aux_line_caifu_open_back_a30h_film / xy_cutting_aux_line_caifu_open_back_a30h_no_film /
 * xy_cutting_aux_line_nine_segment /
     * xy_cutting_aux_line_liudu_large_board / xy_cutting_aux_line_liudu_small_graph /
     * xy_cutting_aux_line_full_auto_buckle
     */
    private String layoutMode;
    /**
     * 排版方式描述，仅用于接口返回展示，不替代 layoutMode 编码。
     */
    private String description;
    /**
     * 排版大类：shaped_typesetting（异形排版）/ grid_typesetting（网格排版）
     */
    private String layoutCategory;
    private Boolean requireJsonFile;
    private Boolean requirePltFile;
    private Boolean requireSvgFile;
    /**
     * 二维码、订单号、临时码生成方式（例如：plt_qr / side_aux_line）
     */
    private String codeGenerateType;
    /**
     * 临时码格式描述（例如：xxx）
     */
    private String tempCodeFormat;
    /**
     * 定位点形状（circle / square / none）
     */
    private String anchorPointShape;
    /**
     * 模板编码（例如 1/3、2/3），用于标识同一批次结果中的序号。
     */
    private String templateCode;
    /**
     * 排版附加标记资源（例如 elementF / elementFRotated 的 OSS 地址）。
     */
    private Map<String, String> marks;
    /**
     * 是否包含满足 blood 条件（x==0 && y!=0）的零件。
     */
    private Boolean haveBlood;

    public void applyLayoutModeConfig() {
        TypesettingLayoutMode mode = TypesettingLayoutMode.fromCode(this.layoutMode);
        this.layoutCategory = mode.getLayoutCategory();
        this.requireJsonFile = mode.isRequireJsonFile();
        this.requirePltFile = mode.isRequirePltFile();
        this.requireSvgFile = mode.isRequireSvgFile();
        this.codeGenerateType = mode.getCodeGenerateType();
        this.tempCodeFormat = mode.getTempCodeFormat();
        this.anchorPointShape = mode.getAnchorPointShape();
    }

}
