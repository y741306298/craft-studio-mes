package com.mes.domain.manufacturer.productionPiece.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.mes.domain.base.BaseEntity;
import com.mes.domain.delivery.deliveryRoute.vo.OrgInfo;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.procedureFlow.enums.NodeStatus;
import com.mes.domain.manufacturer.productionPiece.enums.ProductionPieceStatus;
import com.mes.domain.order.orderInfo.vo.OrderChannelInfo;
import com.piliofpala.craftstudio.shared.domain.file.vo.ImageFile;
import com.piliofpala.craftstudio.shared.domain.product.mtoproduct.vo.MaterialConfig;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.w3c.dom.Node;

import java.util.List;
import java.util.Map;

@EqualsAndHashCode(callSuper = true)
@Data
public class ProductionPiece extends BaseEntity {
    @JsonIgnore
    private List<String> printCompletionIds;
    /** 客户释放已划回的印版记录 ID，与工艺数量及 packagingRevision 一起写入。 */
    @com.fasterxml.jackson.annotation.JsonIgnore
    private List<String> layoutReleaseIds;
    /** 已从排版中划转到打印中的自动分组印版 ID。 */
    private List<String> printPreparationIds;
    private List<String> packagingAppliedJobIds;
    private Long packagingRevision;
    /** 已划转、尚未提交排版算法的工作流及数量。 */
    @JsonIgnore
    private Map<String, Integer> layoutReservations;

    private String productionPieceId;
    private String orderItemId;
    private OrderChannelInfo channel;
    private String carrierId;
    private String manufacturerId;
    private String routeId;
    private String routeNodeId;
    private String procedureFlowId;
    private String status;
    private Boolean isUrgent;
    private Boolean isRedo;
    private String productionPieceType;
    private MaterialConfig materialConfig;
    private Integer quantity;
    private String templateCode;
    private String positionType;
    private String positionCode;
    private String routeImg;
    private String routeSvg;
    private ImageFile productImageFile;
    private ImageFile maskImageFile;
    /** 单件自动排版上次写回的 SVG 地址，用于识别已经扩边的资源。 */
    private String autoLayoutPaddedSvg;
    /**
     * 生产工件附加标记资源。
     *
     * <p>结构参考 TypesettingInfo.marks，key 表示 mark 类型，value 表示 mark 文件的 OSS 地址。
     * 留白工艺会将与外扩矩形同宽高的黑色边框 PNG 保存到该 Map 中；四角打扣预处理也会
     * 保存扣点图片资源，便于后续排版、刀版或下载流程直接从生产工件上读取附加标记资源。</p>
     */
    private Map<String, String> marks;
    private Double width;
    private Double height;
    private Double trueWidth;
    private Double trueHeight;
    private Blood blood;
    private String group;
    private Integer seq;
    private String processingFlow;
    private ProcedureFlow procedureFlow;
    private List<DeliveryPkgInfo> deliveryPkgInfos;
    private List<MirrorConfig> mirrorConfigs;
    private String remark;
    private OrgInfo orgInfo;

}
