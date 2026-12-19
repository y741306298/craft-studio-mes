package com.mes.application.command.orderPreprocessing;

import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.order.enums.OrderStatus;
import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.orderInfo.service.OrderInfoService;
import com.mes.domain.order.orderInfo.service.OrderItemService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 同步预处理和算法回调共用的 MongoDB 写入事务。图片处理和索引均在事务外执行。 */
@Service
public class PreprocessedPieceWriter {
    private final OrderItemService items;
    private final OrderInfoService orders;
    private final ProductionPieceService pieces;

    public PreprocessedPieceWriter(OrderItemService items, OrderInfoService orders, ProductionPieceService pieces) {
        this.items = items;
        this.orders = orders;
        this.pieces = pieces;
    }

    @Transactional(rollbackFor = Exception.class)
    public List<ProductionPiece> save(List<OrderItem> snapshots, List<ProductionPiece> candidates) {
        Map<String, Boolean> activeOrders = new HashMap<>();
        Set<String> accepted = new HashSet<>();
        for (OrderItem item : snapshots) {
            // 退单和生成零件都写同一订单项。并发退单时要么条件不匹配，要么写冲突回滚整个事务。
            if (activeOrders.computeIfAbsent(item.getOrderId(), this::isActive)
                    && items.markInProductionIfCurrent(item)) {
                accepted.add(item.getOrderItemId());
            }
        }
        List<ProductionPiece> current = candidates.stream()
                .filter(piece -> accepted.contains(piece.getOrderItemId()))
                .toList();
        return current.isEmpty() ? List.of() : pieces.batchAddProductionPieces(current);
    }

    private boolean isActive(String orderId) {
        OrderInfo order = orders.findByOrderId(orderId);
        return order != null && order.getStatus() != OrderStatus.RETURNED;
    }
}
