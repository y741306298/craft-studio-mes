package com.mes.domain.order.orderInfo.entity;

import com.mes.domain.base.BaseEntity;
import com.mes.domain.delivery.deliveryRoute.vo.OrgInfo;
import com.mes.domain.manufacturer.procedureFlow.entity.ProcedureFlow;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.order.enums.OrderStatus;
import com.mes.domain.order.orderInfo.vo.LogisticsCarrierInfo;
import com.mes.domain.order.orderInfo.vo.ManufacturerInfo;
import com.mes.domain.order.orderInfo.vo.OrderChannelInfo;
import com.mes.domain.order.orderInfo.vo.OrderItemPriceInfo;
import com.piliofpala.craftstudio.shared.application.product.mtoproduct.dto.MTOProductSpecDTO;
import com.piliofpala.craftstudio.shared.domain.file.vo.ImageFile;
import com.piliofpala.craftstudio.shared.domain.product.mtoproduct.vo.MaterialConfig;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;
import java.util.Map;

@EqualsAndHashCode(callSuper = true)
@Data
public class OrderItem extends BaseEntity {

    public boolean hasFlatbedIndoorPhotoProcess() {
        return procedureFlow != null && procedureFlow.getNodes() != null
                && procedureFlow.getNodes().stream()
                        .filter(node -> node != null)
                        .map(node -> node.getNodeName())
                        .anyMatch(name -> name != null && ("平板户内写真".equals(name)
                                || name.contains("写真板材直喷")));
    }

    private String orderItemId;
    private String orderId;
    private String manufacturerId;
    /** Complete order-item payload received by the add-order API. */
    private Map<String, Object> sourceInput;
    private MTOProductSpecDTO mtoProduct;
    private LogisticsCarrierInfo logisticsCarrierInfo;
    private MaterialConfig material;
    private ProcedureFlow procedureFlow;
    private Integer quantity;
    private OrderStatus status;
    private Boolean isUrgent;
    private String processingFlow;
    private ImageFile productionImgFile;
    private ImageFile maskImgFile;
    private String failureReason;
    /**
     * 当前订单项正在等待的预处理请求 ID，用于区分重做前后的异步算法回调。
     */
    private String preprocessRequestId;
    /** 最近一次彩白彩转换结果，用于在队列重试时避免重复转换。 */
    private String colorWhiteColorDownloadUrl;
    /** 矩形旗出血算法生成的镜像旗帜文件地址。 */
    private String mirrorFlagUrl;
    /** 热升华反面画面的独立出血结果与原始来源（相同画面也独立出血）。 */
    private String sublimationBackDownloadUrl;
    private String sublimationBackSourceUrl;
    /** 最近一次矩形缝套算法正面图，用于避免重复出血。 */
    private String rectBloodDownloadUrl;
    private String kuaidiWay;
    private String kuaidiNum;
    private OrderChannelInfo channel;
    private String routeId;
    private String routeNodeId;
    private List<ProductionPiece> productionPieces;
    private OrderItemPriceInfo price;
    private OrderItemPriceInfo manufacturerPrice;
    private OrgInfo orgInfo;

}
