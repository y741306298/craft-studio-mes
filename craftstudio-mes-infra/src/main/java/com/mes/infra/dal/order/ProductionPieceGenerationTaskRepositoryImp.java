package com.mes.infra.dal.order;

import com.mes.domain.order.productionPieceGenerationTask.entity.ProductionPieceGenerationTask;
import com.mes.domain.order.productionPieceGenerationTask.repository.ProductionPieceGenerationTaskRepository;
import com.mes.infra.base.BaseRepositoryImp;
import com.mes.infra.dal.order.po.ProductionPieceGenerationTaskPo;
import com.mes.infra.db.mongodb.SoftDeleteQuery;
import com.mongodb.ReadPreference;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Date;
import java.util.List;

@Repository
public class ProductionPieceGenerationTaskRepositoryImp
        extends BaseRepositoryImp<ProductionPieceGenerationTask, ProductionPieceGenerationTaskPo>
        implements ProductionPieceGenerationTaskRepository {
    @Override
    public Class<ProductionPieceGenerationTaskPo> poClass() {
        return ProductionPieceGenerationTaskPo.class;
    }

    @Override
    public List<ProductionPieceGenerationTask> findByOrderIds(Collection<String> orderIds) {
        Query query = new SoftDeleteQuery(Criteria.where("orderId").in(orderIds))
                .withReadPreference(ReadPreference.primary());
        return mongoTemplate.find(query, poClass()).stream().map(ProductionPieceGenerationTaskPo::toDO).toList();
    }

    @Override
    public boolean removeOrderItem(String orderId, String orderItemId, String manufacturerMetaId) {
        Criteria criteria = Criteria.where("orderId").is(orderId).and("orderItemIdList").is(orderItemId);
        if (manufacturerMetaId != null) {
            // 兼容历史任务未记录工厂的情况。
            criteria.and("manufacturerMetaId").in(manufacturerMetaId, null);
        }
        return mongoTemplate.updateMulti(new SoftDeleteQuery(criteria),
                new Update().pull("orderItemIdList", orderItemId), poClass()).getModifiedCount() > 0;
    }

    @Override
    public List<ProductionPieceGenerationTask> findReadyLayouts(String orderId) {
        Criteria ready = Criteria.where("autoLayoutPending").is(true).and("orderItemIdList").size(0);
        if (orderId != null) {
            ready.and("orderId").is(orderId);
        }
        Query query = new SoftDeleteQuery(ready).withReadPreference(ReadPreference.primary());
        return mongoTemplate.find(query, poClass()).stream().map(ProductionPieceGenerationTaskPo::toDO).toList();
    }

    @Override
    public void finishAutoLayout(Collection<String> taskIds, String layoutId) {
        Query query = new SoftDeleteQuery(Criteria.where("_id").in(taskIds).and("autoLayoutPending").is(true));
        mongoTemplate.updateMulti(query, new Update().set("autoLayoutPending", false)
                .set("autoLayoutId", layoutId).set("updateTime", new Date()), poClass());
    }
}
