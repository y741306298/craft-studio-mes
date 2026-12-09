package com.mes.infra.dal.manufacurer.typesetting;

import com.mes.domain.manufacturer.typesetting.entity.TypesettingSequencePool;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingSequenceUsageType;
import com.mes.domain.manufacturer.typesetting.repository.TypesettingSequencePoolRepository;
import com.mes.infra.base.BaseRepositoryImp;
import com.mes.infra.dal.manufacurer.typesetting.po.TypesettingSequencePoolPo;
import org.bson.Document;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.aggregation.AggregationExpression;
import org.springframework.data.mongodb.core.aggregation.AggregationUpdate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.List;

@Repository
public class TypesettingSequencePoolRepositoryImp extends BaseRepositoryImp<TypesettingSequencePool, TypesettingSequencePoolPo>
        implements TypesettingSequencePoolRepository {

    @Override
    public int nextNormalizedParcelNumber(String manufacturerMetaId, int max) {
        String usage = TypesettingSequenceUsageType.NORMALIZED_PARCEL_NUMBER.getCode();
        Query query = Query.query(Criteria.where("_id").is(usage + ":" + manufacturerMetaId));
        AggregationExpression next = context -> new Document("$add", List.of(
                new Document("$mod", List.of(new Document("$ifNull", List.of("$parcelNumber", 0)), max)), 1));
        Date now = new Date();
        AggregationUpdate update = AggregationUpdate.update()
                .set("manufacturerMetaId").toValue(manufacturerMetaId)
                .set("usageType").toValue(usage)
                .set("parcelNumber").toValue(next)
                .set("createTime").toValue((AggregationExpression) context ->
                        new Document("$ifNull", List.of("$createTime", now)))
                .set("updateTime").toValue(now);
        TypesettingSequencePoolPo saved;
        try {
            saved = mongoTemplate.findAndModify(query, update,
                    FindAndModifyOptions.options().upsert(true).returnNew(true), poClass());
        } catch (DuplicateKeyException e) {
            // 两个实例首次同时开号时，由已插入的计数器继续递增。
            saved = mongoTemplate.findAndModify(query, update, FindAndModifyOptions.options().returnNew(true), poClass());
        }
        if (saved == null || saved.getParcelNumber() == null) {
            throw new IllegalStateException("分配规范化排版包裹号失败：" + manufacturerMetaId);
        }
        return saved.getParcelNumber();
    }

    @Override
    public Class<TypesettingSequencePoolPo> poClass() {
        return TypesettingSequencePoolPo.class;
    }
}
