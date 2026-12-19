package com.mes.domain.order.productionPieceGenerationTask.service;

import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.productionPieceGenerationTask.entity.ProductionPieceGenerationTask;
import com.mes.domain.order.productionPieceGenerationTask.repository.ProductionPieceGenerationTaskRepository;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ProductionPieceGenerationTaskService {
    private final ProductionPieceGenerationTaskRepository repository;
    private final ApplicationEventPublisher events;

    /** 在提交预处理之前保存整批待生成项。旧任务没有自动排版标记，不会被补扫。 */
    public void createForItems(String orderId, List<OrderItem> items) {
        if (items.isEmpty()) {
            return;
        }
        ProductionPieceGenerationTask task = new ProductionPieceGenerationTask();
        task.setOrderId(orderId);
        task.setOrderItemIdList(items.stream().map(OrderItem::getOrderItemId)
                .filter(StringUtils::isNotBlank).distinct().toList());
        String factory = items.getFirst().getManufacturerId();
        if (StringUtils.isNotBlank(factory) && items.stream().allMatch(item -> factory.equals(item.getManufacturerId()))) {
            task.setManufacturerMetaId(factory);
            task.setAutoLayoutPending(task.getOrderItemIdList().size() == items.size()
                    && items.stream().allMatch(OrderItem::hasFlatbedIndoorPhotoProcess));
        }
        repository.add(task);
    }

    public void markGenerated(String orderId, String orderItemId, String manufacturerMetaId) {
        if (orderId != null && orderItemId != null && repository.removeOrderItem(orderId, orderItemId, manufacturerMetaId)) {
            events.publishEvent(new PieceGenerationProgress(orderId));
        }
    }

    public record PieceGenerationProgress(String orderId) {}

    public List<ProductionPieceGenerationTask> findByOrderIds(Collection<String> orderIds) {
        return orderIds == null || orderIds.isEmpty() ? List.of() : repository.findByOrderIds(orderIds);
    }
}
