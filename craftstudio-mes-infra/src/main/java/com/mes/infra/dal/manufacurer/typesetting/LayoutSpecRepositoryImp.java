package com.mes.infra.dal.manufacurer.typesetting;

import com.mes.domain.manufacturer.typesetting.entity.LayoutSpec;
import com.mes.domain.manufacturer.typesetting.entity.ManufacturerLayoutSpecBinding;
import com.mes.domain.manufacturer.typesetting.enums.LayoutSpecUseType;
import com.mes.domain.manufacturer.typesetting.repository.LayoutSpecRepository;
import com.mes.domain.manufacturer.typesetting.vo.ManufacturerLayoutSpec;
import com.mes.infra.base.BaseRepositoryImp;
import com.mes.infra.dal.manufacurer.typesetting.po.LayoutSpecPo;
import com.mes.infra.db.mongodb.SoftDeleteQuery;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.List;

@Repository
public class LayoutSpecRepositoryImp extends BaseRepositoryImp<LayoutSpec, LayoutSpecPo>
        implements LayoutSpecRepository {
    private static final String MANUFACTURER_BINDINGS = "manufacturerBindings";
    private static final String MANUFACTURER_META_ID = "manufacturerMetaId";

    @Override
    public Class<LayoutSpecPo> poClass() {
        return LayoutSpecPo.class;
    }

    @Override
    public List<LayoutSpec> list(LayoutSpecUseType useType, int current, int size) {
        Query query = useTypeQuery(useType).with(Sort.by(Sort.Direction.DESC, "updateTime", "_id"))
                .skip((current - 1L) * size).limit(size);
        query.fields().exclude(MANUFACTURER_BINDINGS);
        return mongoTemplate.find(query, LayoutSpecPo.class).stream().map(LayoutSpecPo::toDO).toList();
    }

    @Override
    public long total(LayoutSpecUseType useType) {
        return mongoTemplate.count(useTypeQuery(useType), LayoutSpecPo.class);
    }

    @Override
    public boolean updateSpec(LayoutSpec spec) {
        Update update = new Update().set("name", spec.getName()).set("width", spec.getWidth())
                .set("height", spec.getHeight()).set("useType", spec.getUseType().getCode()).currentDate("updateTime");
        if (spec.getMaterialIds() != null) {
            update.set("materialIds", spec.getMaterialIds());
        }
        return mongoTemplate.updateFirst(activeSpecQuery(spec.getId()), update, LayoutSpecPo.class)
                .getMatchedCount() > 0;
    }

    @Override
    public void deleteSpec(String id) {
        Update update = new Update().currentDate(SoftDeleteQuery.DELETED_AT).currentDate("updateTime");
        mongoTemplate.updateFirst(activeSpecQuery(id), update, LayoutSpecPo.class);
    }

    @Override
    public List<ManufacturerLayoutSpec> listBindings(String manufacturerMetaId, LayoutSpecUseType useType, Boolean enabled) {
        Criteria binding = Criteria.where(MANUFACTURER_META_ID).is(manufacturerMetaId);
        if (enabled != null) {
            binding.and("enabled").is(enabled);
        }
        Query query = useTypeQuery(useType)
                .addCriteria(Criteria.where(MANUFACTURER_BINDINGS).elemMatch(binding));
        query.fields().include("name").include("width").include("height").include("useType").include("materialIds")
                .include("createTime").include("updateTime").elemMatch(MANUFACTURER_BINDINGS, binding);
        return mongoTemplate.find(query, LayoutSpecPo.class).stream()
                .map(po -> new ManufacturerLayoutSpec(po.toDO(), po.getManufacturerBindings().getFirst()))
                .sorted(Comparator.comparing((ManufacturerLayoutSpec item) -> item.binding().sortOrder())
                        .thenComparing(item -> item.layoutSpec().getId()))
                .toList();
    }

    @Override
    public boolean bind(String layoutSpecId, ManufacturerLayoutSpecBinding binding) {
        Query query = activeSpecQuery(layoutSpecId)
                .addCriteria(Criteria.where(MANUFACTURER_BINDINGS + "." + MANUFACTURER_META_ID)
                        .ne(binding.manufacturerMetaId()));
        Update update = new Update().push(MANUFACTURER_BINDINGS, binding).currentDate("updateTime");
        return mongoTemplate.updateFirst(query, update, LayoutSpecPo.class).getMatchedCount() > 0;
    }

    @Override
    public boolean editBinding(String layoutSpecId, ManufacturerLayoutSpecBinding binding) {
        Query query = activeSpecQuery(layoutSpecId)
                .addCriteria(Criteria.where(MANUFACTURER_BINDINGS + "." + MANUFACTURER_META_ID)
                        .is(binding.manufacturerMetaId()));
        Update update = new Update().currentDate("updateTime");
        if (binding.enabled() != null) {
            update.set(MANUFACTURER_BINDINGS + ".$.enabled", binding.enabled());
        }
        if (binding.sortOrder() != null) {
            update.set(MANUFACTURER_BINDINGS + ".$.sortOrder", binding.sortOrder());
        }
        return mongoTemplate.updateFirst(query, update, LayoutSpecPo.class).getMatchedCount() > 0;
    }

    @Override
    public void unbind(String layoutSpecId, String manufacturerMetaId) {
        Query query = activeSpecQuery(layoutSpecId)
                .addCriteria(Criteria.where(MANUFACTURER_BINDINGS + "." + MANUFACTURER_META_ID).is(manufacturerMetaId));
        Update update = new Update().pull(MANUFACTURER_BINDINGS, new Document(MANUFACTURER_META_ID, manufacturerMetaId))
                .currentDate("updateTime");
        mongoTemplate.updateFirst(query, update, LayoutSpecPo.class);
    }

    private Query useTypeQuery(LayoutSpecUseType useType) {
        return useType == null ? new SoftDeleteQuery() : new SoftDeleteQuery(Criteria.where("useType").is(useType.getCode()));
    }

    private Query activeSpecQuery(String id) {
        return new SoftDeleteQuery(Criteria.where("_id").is(id));
    }
}
