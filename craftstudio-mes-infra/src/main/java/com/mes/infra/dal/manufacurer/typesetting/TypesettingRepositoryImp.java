package com.mes.infra.dal.manufacurer.typesetting;

import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingStatus;
import com.mes.domain.manufacturer.typesetting.repository.TypesettingRepository;
import com.mes.domain.manufacturer.procedureFlow.vo.ProcessingFlowCondition;
import com.mes.infra.base.BaseRepositoryImp;
import com.mes.infra.dal.manufacurer.typesetting.po.TypesettingPo;
import com.mes.infra.db.mongodb.SoftDeleteQuery;
import com.mongodb.ReadPreference;
import org.apache.commons.lang3.StringUtils;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Repository
public class TypesettingRepositoryImp extends BaseRepositoryImp<TypesettingInfo, TypesettingPo> implements TypesettingRepository {

    @Override
    public List<TypesettingInfo> findByProductionPieceSourceIds(Collection<String> sourceIds) {
        if (sourceIds == null || sourceIds.isEmpty()) {
            return List.of();
        }
        return mongoTemplate.find(productionPieceSourceQuery(sourceIds), poClass()).stream()
                .map(TypesettingPo::toDO).toList();
    }

    static Query productionPieceSourceQuery(Collection<String> sourceIds) {
        Criteria sourceCell = Criteria.where("sourceType").is("PRODUCTION_PIECE")
                .and("sourceId").in(sourceIds);
        Query query = new SoftDeleteQuery(Criteria.where("typesettingCells").elemMatch(sourceCell));
        // 保留所有来源行用于累加重复零件，跳过预览地址等与数量核对无关的字段。
        query.fields().include("typesettingId").include("typesettingCells.sourceId")
                .include("typesettingCells.sourceType").include("typesettingCells.quantity");
        return query;
    }

    @Override
    public List<TypesettingInfo> findByStatusesAndCreateTime(Collection<String> statuses, Date startTime, Date endTime) {
        Criteria criteria = Criteria.where("status").in(statuses)
                .and("createTime").gte(startTime).lte(endTime);
        Query query = new SoftDeleteQuery(criteria);
        query.with(Sort.by(Sort.Order.asc("createTime")));
        return mongoTemplate.find(query, poClass()).stream().map(TypesettingPo::toDO).toList();
    }

    @Override
    public List<TypesettingInfo> findPendingByConditions(String manufacturerMetaId, String materialName,
            List<ProcessingFlowCondition> processingNames,
            Date startTime, Date endTime, Boolean urgent, boolean includeConfirmInProgress, long offset, int size) {
        int pageSize = Math.max(1, size);
        Query query = new SoftDeleteQuery(pendingCriteria(manufacturerMetaId, materialName, processingNames,
                startTime, endTime, urgent, includeConfirmInProgress));
        query.with(urgent == null
                        ? Sort.by(Sort.Order.desc("isUrgent"), Sort.Order.asc("createTime"))
                        : Sort.by(Sort.Order.asc("createTime")))
                .skip(Math.max(0, offset))
                .limit(pageSize);
        query.fields()
                .exclude("procedureFlow")
                .exclude("marks")
                .exclude("deviceCode")
                .exclude("deviceName")
                .exclude("requireJsonFile")
                .exclude("requirePltFile")
                .exclude("requireSvgFile")
                .exclude("codeGenerateType")
                .exclude("tempCodeFormat")
                .exclude("anchorPointShape")
                .exclude("templateCode")
                .exclude("layoutCategory");
        return mongoTemplate.find(query, poClass()).stream().map(TypesettingPo::toDO).toList();
    }

    @Override
    public long countPendingByConditions(String manufacturerMetaId, String materialName,
            List<ProcessingFlowCondition> processingNames,
            Date startTime, Date endTime, Boolean urgent, boolean includeConfirmInProgress) {
        return mongoTemplate.count(new SoftDeleteQuery(pendingCriteria(manufacturerMetaId, materialName,
                processingNames, startTime, endTime, urgent, includeConfirmInProgress)), poClass());
    }

    @Override
    public List<TypesettingInfo> findPendingByTypesettingId(String manufacturerMetaId, String typesettingId,
            String materialName, List<ProcessingFlowCondition> processingNames, Date startTime, Date endTime) {
        List<Criteria> criteria = new ArrayList<>();
        criteria.add(pendingCriteria(manufacturerMetaId, materialName, processingNames, startTime, endTime, null, false));
        criteria.add(Criteria.where("typesettingId").is(typesettingId));
        Query query = new SoftDeleteQuery(new Criteria().andOperator(criteria.toArray(new Criteria[0])));
        query.with(Sort.by(Sort.Order.asc("createTime")));
        return mongoTemplate.find(query, poClass()).stream().map(TypesettingPo::toDO).toList();
    }

    @Override
    public List<TypesettingInfo> findPrintableMaterials(String manufacturerMetaId, String deviceCode,
                                                         Date startTime, Date endTime) {
        List<Criteria> criteria = new ArrayList<>();
        criteria.add(Criteria.where("manufacturerMetaId").is(manufacturerMetaId));
        criteria.add(Criteria.where("status").in(
                com.mes.domain.manufacturer.typesetting.enums.TypesettingStatus.PRINTING.getCode(),
                com.mes.domain.manufacturer.typesetting.enums.TypesettingStatus.PRINTING_IN_PROGRESS.getCode()));
        if (StringUtils.isNotBlank(deviceCode)) {
            criteria.add(Criteria.where("deviceCode").is(deviceCode));
        }
        if (startTime != null) {
            criteria.add(Criteria.where("createTime").gte(startTime));
        }
        if (endTime != null) {
            criteria.add(Criteria.where("createTime").lte(endTime));
        }
        Query query = new SoftDeleteQuery(new Criteria().andOperator(criteria.toArray(new Criteria[0])));
        query.fields()
                .include("materialConfig.materialId")
                .include("materialConfig.materialSnapshot.name")
                .exclude("_id");
        return mongoTemplate.find(query, poClass()).stream().map(TypesettingPo::toDO).toList();
    }

    @Override
    public List<TypesettingInfo> findByStatusesFromPrimary(String manufacturerMetaId, Collection<String> statuses,
                                                           String materialId) {
        Criteria criteria = Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("status").in(statuses);
        if (StringUtils.isNotBlank(materialId)) {
            criteria.and("materialConfig.materialId").is(materialId.trim());
        }
        Query query = new SoftDeleteQuery(criteria)
                .withReadPreference(ReadPreference.primary())
                .with(Sort.by(Sort.Direction.DESC, "updateTime"));
        return mongoTemplate.find(query, poClass()).stream().map(TypesettingPo::toDO).toList();
    }

    @Override
    public List<TypesettingInfo> findByExactTypesettingIdFromPrimary(String typesettingId) {
        Query query = new SoftDeleteQuery(Criteria.where("typesettingId").is(typesettingId))
                .withReadPreference(ReadPreference.primary())
                .with(Sort.by(Sort.Direction.DESC, "updateTime"));
        return mongoTemplate.find(query, poClass()).stream().map(TypesettingPo::toDO).toList();
    }

    @Override
    public List<TypesettingInfo> findMaterialsByStatuses(String manufacturerMetaId, Collection<String> statuses) {
        Query query = new SoftDeleteQuery(new Criteria().andOperator(
                Criteria.where("manufacturerMetaId").is(manufacturerMetaId),
                Criteria.where("status").in(statuses)));
        query.fields()
                .include("materialConfig.materialId")
                .include("materialConfig.materialSnapshot.name")
                .exclude("_id");
        return mongoTemplate.find(query, poClass()).stream().map(TypesettingPo::toDO).toList();
    }

    private Criteria pendingCriteria(String manufacturerMetaId, String materialName,
            List<ProcessingFlowCondition> processingNames,
            Date startTime, Date endTime, Boolean urgent, boolean includeConfirmInProgress) {
        List<Criteria> criteria = new ArrayList<>();
        criteria.add(Criteria.where("manufacturerMetaId").is(manufacturerMetaId));
        Criteria availablePlate = Criteria.where("status").is(TypesettingStatus.PENDING.getCode())
                .and("leaveQuantity").gt(0);
        criteria.add(includeConfirmInProgress
                ? new Criteria().orOperator(availablePlate,
                        Criteria.where("status").is(TypesettingStatus.CONFIRM_IN_PROGRESS.getCode()))
                : availablePlate);
        if (urgent != null) {
            criteria.add(urgent ? Criteria.where("isUrgent").is(true) : Criteria.where("isUrgent").ne(true));
        }
        if (StringUtils.isNotBlank(materialName)) {
            criteria.add(Criteria.where("materialConfig.materialSnapshot.name").is(materialName.trim()));
        }
        if (startTime != null) criteria.add(Criteria.where("createTime").gte(startTime));
        if (endTime != null) criteria.add(Criteria.where("createTime").lte(endTime));
        if (processingNames != null) {
            processingNames.stream().filter(Objects::nonNull)
                    .filter(c -> StringUtils.isNotBlank(c.getProcessName()))
                    .forEach(c -> {
                        Criteria node = Criteria.where("nodeName").is(c.getProcessName().trim());
                        if (StringUtils.isNotBlank(c.getAccessoryName())) {
                            node.and("paramConfigs.param.accessorySnapshot.name").is(c.getAccessoryName().trim());
                        }
                        criteria.add(Criteria.where("procedureFlow.nodes").elemMatch(node));
                    });
        }
        return new Criteria().andOperator(criteria.toArray(new Criteria[0]));
    }

    @Override
    public void batchUpdateCallbackFailure(Collection<String> ids, String status, String remark) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        List<Object> mongoIds = new ArrayList<>(ids.size() * 2);
        for (String id : ids) {
            if (StringUtils.isBlank(id)) {
                continue;
            }
            mongoIds.add(id);
            if (ObjectId.isValid(id)) {
                mongoIds.add(new ObjectId(id));
            }
        }
        if (mongoIds.isEmpty()) {
            return;
        }
        Query query = new SoftDeleteQuery(Criteria.where("_id").in(mongoIds).and("status").is(TypesettingStatus.IN_PROGRESS.getCode()));
        Update update = new Update()
                .set("nestingFailed", true)
                .set("status", status)
                .set("remark", remark)
                .set("updateTime", new Date());
        mongoTemplate.updateMulti(query, update, poClass());
    }

    @Override
    public boolean compareAndSetPrintReport(String id, Integer expectedLeaveQuantity, int leaveQuantity,
                                            String status, String remark) {
        List<Object> mongoIds = new ArrayList<>();
        mongoIds.add(id);
        if (ObjectId.isValid(id)) {
            mongoIds.add(new ObjectId(id));
        }
        Criteria criteria = Criteria.where("_id").in(mongoIds)
                .and("leaveQuantity").is(expectedLeaveQuantity);
        Update update = new Update()
                .set("leaveQuantity", leaveQuantity)
                .set("status", status)
                .set("updateTime", new Date());
        if (StringUtils.isNotBlank(remark)) {
            update.set("remark", remark);
        }
        return mongoTemplate.updateFirst(new SoftDeleteQuery(criteria), update, poClass()).getModifiedCount() == 1;
    }

    @Override
    public boolean reserveConfirmation(String id, String manufacturerMetaId, String previousStatus,
                                       String status, String workflowId) {
        Criteria criteria = Criteria.where("_id").is(id).and("manufacturerMetaId").is(manufacturerMetaId)
                .and("status").is(previousStatus).and("confirmationWorkflowId").is(null);
        Update update = new Update().set("status", status).set("confirmationWorkflowId", workflowId)
                .set("confirmationPreviousStatus", previousStatus).unset("remark").set("updateTime", new Date());
        return mongoTemplate.updateFirst(new SoftDeleteQuery(criteria), update, poClass()).getModifiedCount() == 1;
    }

    @Override
    public void restoreConfirmation(String id, String workflowId, String previousStatus, String reason) {
        Criteria criteria = confirmationOwnedBy(workflowId).and("_id").is(id);
        mongoTemplate.updateFirst(new SoftDeleteQuery(criteria), restoreUpdate(previousStatus, reason), poClass());
    }

    @Override
    public void restoreUnsubmittedConfirmations(String workflowId, String reason) {
        Query query = new SoftDeleteQuery(unsubmittedConfirmationOwnedBy(workflowId))
                .withReadPreference(ReadPreference.primary());
        query.fields().include("confirmationPreviousStatus");
        for (TypesettingPo record : mongoTemplate.find(query, poClass())) {
            String previousStatus = StringUtils.defaultIfBlank(record.getConfirmationPreviousStatus(),
                    TypesettingStatus.CONFIRMING.getCode());
            Criteria criteria = unsubmittedConfirmationOwnedBy(workflowId).and("_id").is(record.getId());
            mongoTemplate.updateFirst(new SoftDeleteQuery(criteria), restoreUpdate(previousStatus, reason), poClass());
        }
    }

    private Criteria unsubmittedConfirmationOwnedBy(String workflowId) {
        return confirmationOwnedBy(workflowId).and("remark").not().regex("^FORME_OP:");
    }

    private Criteria confirmationOwnedBy(String workflowId) {
        return Criteria.where("confirmationWorkflowId").is(workflowId).and("status").in(
                TypesettingStatus.CONFIRM_IN_PROGRESS.getCode(), TypesettingStatus.DISPATCH_IN_PROGRESS.getCode());
    }

    private Update restoreUpdate(String previousStatus, String reason) {
        return new Update().set("status", previousStatus).set("remark", reason)
                .unset("confirmationWorkflowId").unset("confirmationPreviousStatus").set("updateTime", new Date());
    }

    @Override
    public Class<TypesettingPo> poClass() {
        return TypesettingPo.class;
    }

    @Override
    public Map<String, TypesettingInfo> findByIds(Collection<String> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();
        List<Object> keys = new ArrayList<>(ids);
        ids.stream().filter(ObjectId::isValid).map(ObjectId::new).forEach(keys::add);
        Query query = new SoftDeleteQuery(Criteria.where("_id").in(keys))
                .withReadPreference(ReadPreference.primary());
        var sources = new HashMap<String, TypesettingInfo>();
        mongoTemplate.find(query, poClass()).forEach(po -> sources.put(po.getId(), po.toDO()));
        return sources;
    }

    @Override
    public TypesettingInfo findById(String id) {
        TypesettingPo po = findPoById(id);
        return po == null ? null : po.toDO();
    }

    private TypesettingPo findPoById(String id) {
        if (StringUtils.isBlank(id)) {
            return null;
        }
        TypesettingPo po = mongoTemplate.findOne(
                new SoftDeleteQuery(Criteria.where("_id").is(id)).withReadPreference(ReadPreference.primary()),
                poClass()
        );
        if (po != null || !ObjectId.isValid(id)) {
            return po;
        }
        return mongoTemplate.findOne(
                new SoftDeleteQuery(Criteria.where("_id").is(new ObjectId(id))).withReadPreference(ReadPreference.primary()),
                poClass()
        );
    }
}
