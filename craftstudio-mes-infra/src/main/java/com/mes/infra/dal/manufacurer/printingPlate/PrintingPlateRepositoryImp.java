package com.mes.infra.dal.manufacurer.printingPlate;

import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.printingPlate.repository.PrintingPlateRepository;
import com.mes.domain.manufacturer.printingPlate.vo.PrintCompletion;
import com.mes.domain.manufacturer.printingPlate.vo.PrintSource;
import com.mes.domain.manufacturer.printingPlate.vo.PrintingPlateGroup;
import com.mes.infra.base.BasePO;
import com.mes.infra.base.BaseRepositoryImp;
import com.mes.infra.dal.manufacurer.printingPlate.po.PrintingPlatePo;
import com.mes.infra.dal.manufacurer.typesetting.po.TypesettingPo;
import com.mes.infra.dal.manufacurer.typesettingResult.po.TypesettingResultPo;
import com.mes.infra.db.mongodb.SoftDeleteQuery;
import com.mongodb.ReadPreference;
import org.apache.commons.lang3.StringUtils;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationUpdate;
import org.springframework.data.mongodb.core.aggregation.ConditionalOperators;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

@Repository
public class PrintingPlateRepositoryImp extends BaseRepositoryImp<PrintingPlate, PrintingPlatePo>
        implements PrintingPlateRepository {
    private static final List<String> GANGING_READY = List.of(PrintingPlateStatus.WAITING.getCode(),
            PrintingPlateStatus.PENDING_GROUPING.getCode());

    @Override
    public Class<PrintingPlatePo> poClass() {
        return PrintingPlatePo.class;
    }

    @Override
    public List<PrintingPlate> findPage(Map<String, Object> filters, int current, int size) {
        if (filters.containsKey("groupId")) {
            return filterList(current, size, filters, Sort.by(Sort.Direction.ASC, "groupOrder", "_id"));
        }

        // 以组内最新印版的时间排列各组，未分组印版各自独立。分页前按组内序号展开，
        // 避免反面回调较晚时排到正面之前。只聚合排序字段，取到当前页后再读取印版详情。
        var key = new Document("$ifNull", List.of("$groupId", new Document("plateId", "$_id")));
        var member = new Document("plateId", "$_id").append("groupOrder", "$groupOrder");
        var page = Aggregation.newAggregation(
                Aggregation.match(buildFilterCriteria(filters).and(SoftDeleteQuery.DELETED_AT).is(null)),
                Aggregation.stage(new Document("$group", new Document("_id", key)
                        .append("latest", new Document("$max", "$createTime"))
                        .append("members", new Document("$push", member)))),
                Aggregation.unwind("members"),
                Aggregation.sort(Sort.by(Sort.Direction.DESC, "latest", "_id")
                        .and(Sort.by("members.groupOrder", "members.plateId"))),
                Aggregation.skip((long) (current - 1) * size),
                Aggregation.limit(size),
                Aggregation.lookup(mongoTemplate.getCollectionName(poClass()), "members.plateId", "_id", "plate"),
                Aggregation.unwind("plate"),
                Aggregation.replaceRoot("plate")
        ).withOptions(Aggregation.newAggregationOptions().allowDiskUse(true).build());
        return mongoTemplate.aggregate(page, poClass(), poClass()).getMappedResults().stream()
                .map(PrintingPlatePo::toDO).toList();
    }

    @Override
    public List<String> findGroupPlateIds(String manufacturerMetaId, String groupId) {
        Query query = new SoftDeleteQuery(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("groupId").is(groupId))
                .with(Sort.by(Sort.Direction.ASC, "groupOrder", "_id"))
                .withReadPreference(ReadPreference.primary());
        query.fields().include("_id");
        return mongoTemplate.find(query, poClass()).stream().map(PrintingPlatePo::getId).toList();
    }

    @Override
    public boolean assignGroup(String manufacturerMetaId, PrintingPlateGroup group) {
        List<String> ids = group.plateIds();
        SoftDeleteQuery candidates = new SoftDeleteQuery(groupable(manufacturerMetaId).and("_id").in(ids));
        if (mongoTemplate.count(candidates, poClass()) != ids.size()) {
            return false;
        }

        Date now = new Date();
        // 单机 MongoDB 无跨文档事务。只撤销本次分组写入，避免覆盖并发请求已分配的成员。
        boolean assigned = false;
        try {
            if (!writeGroup(group, id -> groupable(manufacturerMetaId).and("_id").is(id),
                    index -> new Update().set("groupId", group.groupId()).set("groupOrder", index).set("updateTime", now))) {
                return false;
            }
            // 全组就绪后才开放下发。已下发的待打印印版保留状态和设备信息。
            mongoTemplate.updateMulti(new SoftDeleteQuery(groupCriteria(manufacturerMetaId, group)
                            .and("status").is(PrintingPlateStatus.PENDING_GROUPING.getCode())),
                    new Update().set("status", PrintingPlateStatus.GENERATED.getCode()).set("updateTime", now), poClass());
            assigned = true;
            return true;
        } finally {
            if (!assigned) {
                mongoTemplate.updateMulti(new SoftDeleteQuery(groupCriteria(manufacturerMetaId, group)),
                        new Update().unset("groupId").unset("groupOrder").set("updateTime", new Date()), poClass());
            }
        }
    }

    @Override
    public List<PrintingPlate> findForGangedGroup(String manufacturerMetaId, Collection<String> plateIds) {
        Query query = new SoftDeleteQuery(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("_id").in(plateIds)).withReadPreference(ReadPreference.primary());
        query.fields().include("typesettingId").include("status").include("groupId").include("leaveQuantity")
                .include("element").include("marks").include("deviceCode");
        return mongoTemplate.find(query, poClass()).stream().map(PrintingPlatePo::toDO).toList();
    }

    @Override
    public boolean reserveGangedGroup(String manufacturerMetaId, PrintingPlateGroup group,
                                      String deviceCode, String deviceName) {
        Date now = new Date();
        return writeGroup(group, id -> Criteria.where("manufacturerMetaId").is(manufacturerMetaId).and("_id").is(id)
                        .orOperator(Criteria.where("groupId").is(group.groupId()).and("deviceCode").in(null, deviceCode),
                                Criteria.where("groupId").is(null).and("status").in(GANGING_READY)),
                index -> new Update().set("groupId", group.groupId()).set("groupOrder", index).set("updateTime", now)
                        .set("deviceCode", deviceCode).set("deviceName", deviceName));
    }

    // 正面是配对的占用凭据。并发手工分组和自动分组中，只有成功占用正面的请求才可写入对应反面。
    private boolean writeGroup(PrintingPlateGroup group, Function<String, Criteria> eligible,
                               Function<Integer, Update> assignment) {
        List<String> ids = group.plateIds();
        BulkOperations bulk = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, poClass());
        int batched = 0;
        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            SoftDeleteQuery query = new SoftDeleteQuery(eligible.apply(id));
            Update update = assignment.apply(i + 1);
            if (i + 1 < ids.size() && PrintSource.mirrorId(id).equals(ids.get(i + 1))) {
                if (mongoTemplate.updateFirst(query, update, poClass()).getMatchedCount() != 1) {
                    return false;
                }
            } else {
                bulk.updateOne(query, update);
                batched++;
            }
        }
        return batched == 0 || bulk.execute().getMatchedCount() == batched;
    }

    @Override
    public void openGangedGroupForPrinting(String manufacturerMetaId, PrintingPlateGroup group) {
        mongoTemplate.updateMulti(new SoftDeleteQuery(groupCriteria(manufacturerMetaId, group)
                        .and("_id").in(group.plateIds()).and("status").in(GANGING_READY)),
                new Update().set("status", PrintingPlateStatus.PRINTING.getCode()).set("updateTime", new Date()), poClass());
    }

    private Criteria groupable(String manufacturerMetaId) {
        return Criteria.where("manufacturerMetaId").is(manufacturerMetaId).and("groupId").is(null)
                .and("status").in(PrintingPlateStatus.PENDING_GROUPING.getCode(),
                        PrintingPlateStatus.GENERATED.getCode(), PrintingPlateStatus.PRINTING.getCode());
    }

    private Criteria groupCriteria(String manufacturerMetaId, PrintingPlateGroup group) {
        return Criteria.where("manufacturerMetaId").is(manufacturerMetaId).and("groupId").is(group.groupId());
    }

    @Override
    public boolean startPrinting(String manufacturerMetaId, String id) {
        SoftDeleteQuery query = new SoftDeleteQuery(Criteria.where("_id").is(id)
                .and("manufacturerMetaId").is(manufacturerMetaId).and("status").is(PrintingPlateStatus.PRINTING.getCode()));
        Update update = new Update().set("status", PrintingPlateStatus.PRINTING_IN_PROGRESS.getCode())
                .set("updateTime", new Date());
        return mongoTemplate.updateFirst(query, update, poClass()).getModifiedCount() == 1;
    }

    @Override
    public PrintCompletion beginCompletion(String manufacturerMetaId, String id) {
        SoftDeleteQuery query = new SoftDeleteQuery(printing(manufacturerMetaId, id).and("leaveQuantity").gte(0));
        query.fields().include("typesettingId").include("leaveQuantity").include("completionId");
        AggregationUpdate update = AggregationUpdate.update().set("completionId")
                .toValue(ConditionalOperators.ifNull("completionId").then(UUID.randomUUID().toString()));
        PrintingPlatePo plate = mongoTemplate.findAndModify(query, update,
                FindAndModifyOptions.options().returnNew(true), poClass());
        return plate == null ? null : new PrintCompletion(plate.getId(), manufacturerMetaId,
                plate.getTypesettingId(), plate.getLeaveQuantity(), plate.getCompletionId());
    }

    @Override
    public List<PrintSource> findPrintSources(String manufacturerMetaId, Collection<String> ids) {
        List<PrintSource> sources = new ArrayList<>();
        Set<String> missing = new HashSet<>(ids);
        for (TypesettingResultPo result : mongoTemplate.find(sourceQuery(manufacturerMetaId, ids), TypesettingResultPo.class)) {
            sources.add(new PrintSource(result.getId(), result.getTypesettingId(), result.getTypesettingCells(), result.getMarks()));
            missing.remove(result.getId());
        }
        // 二次排版可能引用拆分前的排版记录，按同层缺失的主键一次补齐。
        if (!missing.isEmpty()) {
            for (TypesettingPo legacy : mongoTemplate.find(sourceQuery(manufacturerMetaId, missing), TypesettingPo.class)) {
                sources.add(new PrintSource(legacy.getId(), legacy.getTypesettingId(), legacy.getTypesettingCells(), legacy.getMarks()));
            }
        }
        return sources;
    }

    private SoftDeleteQuery sourceQuery(String manufacturerMetaId, Collection<String> ids) {
        SoftDeleteQuery query = new SoftDeleteQuery(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("_id").in(ids));
        query.fields().include("typesettingId").include("marks").include("typesettingCells.sourceId")
                .include("typesettingCells.sourceType").include("typesettingCells.quantity");
        return query;
    }

    @Override
    public boolean completePrinting(PrintCompletion completion) {
        SoftDeleteQuery query = new SoftDeleteQuery(printing(completion.manufacturerMetaId(), completion.plateId())
                .and("completionId").is(completion.completionId()).and("leaveQuantity").is(completion.leaveQuantity()));
        Update update = new Update().set("status", PrintingPlateStatus.COMPLETED.getCode())
                .set("leaveQuantity", 0).unset("completionId").set("updateTime", new Date());
        return mongoTemplate.updateFirst(query, update, poClass()).getModifiedCount() == 1;
    }

    private Criteria printing(String manufacturerMetaId, String id) {
        return Criteria.where("_id").is(id).and("manufacturerMetaId").is(manufacturerMetaId)
                .and("status").is(PrintingPlateStatus.PRINTING_IN_PROGRESS.getCode());
    }

    @Override
    public void update(PrintingPlate plate) {
        plate.setUpdateTime(new Date());
        SoftDeleteQuery query = new SoftDeleteQuery(Criteria.where("_id").is(plate.getId())
                .and("groupId").is(plate.getGroupId()).and("completionId").is(null));
        if (mongoTemplate.replace(query, BasePO.fromDO(plate, poClass())).getMatchedCount() == 0) {
            throw new IllegalStateException("印版不存在或正在被其他操作处理：" + plate.getId());
        }
    }

    @Override
    public boolean compareAndSetPrintReport(String id, Integer expectedLeaveQuantity,
                                            int leaveQuantity, PrintingPlateStatus status, String remark) {
        SoftDeleteQuery query = new SoftDeleteQuery(Criteria.where("_id").is(id)
                .and("completionId").is(null)
                .and("leaveQuantity").is(expectedLeaveQuantity)
                .and("status").in(PrintingPlateStatus.PRINTING.getCode(),
                        PrintingPlateStatus.PRINTING_IN_PROGRESS.getCode()));
        Update update = new Update().set("leaveQuantity", leaveQuantity)
                .set("status", status.getCode()).set("updateTime", new Date());
        if (StringUtils.isNotBlank(remark)) {
            update.set("remark", remark);
        }
        return mongoTemplate.updateFirst(query, update, poClass()).getModifiedCount() == 1;
    }
}
