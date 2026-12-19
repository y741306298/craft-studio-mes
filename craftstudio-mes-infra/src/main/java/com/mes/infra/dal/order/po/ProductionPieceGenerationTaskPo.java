package com.mes.infra.dal.order.po;

import com.mes.domain.order.productionPieceGenerationTask.entity.ProductionPieceGenerationTask;
import com.mes.infra.base.BasePO;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.List;

@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "productionPieceGenerationTask")
public class ProductionPieceGenerationTaskPo extends BasePO<ProductionPieceGenerationTask> {
    private String orderId;
    private String manufacturerMetaId;
    private boolean autoLayoutPending;
    private String autoLayoutId;
    private List<String> orderItemIdList;

    @Override
    public ProductionPieceGenerationTask toDO() {
        ProductionPieceGenerationTask task = new ProductionPieceGenerationTask();
        copyBaseFieldsToDO(task);
        task.setOrderId(orderId);
        task.setManufacturerMetaId(manufacturerMetaId);
        task.setAutoLayoutPending(autoLayoutPending);
        task.setAutoLayoutId(autoLayoutId);
        task.setOrderItemIdList(orderItemIdList);
        return task;
    }

    @Override
    protected BasePO<ProductionPieceGenerationTask> fromDO(ProductionPieceGenerationTask task) {
        orderId = task.getOrderId();
        manufacturerMetaId = task.getManufacturerMetaId();
        autoLayoutPending = task.isAutoLayoutPending();
        autoLayoutId = task.getAutoLayoutId();
        orderItemIdList = task.getOrderItemIdList();
        return this;
    }
}
