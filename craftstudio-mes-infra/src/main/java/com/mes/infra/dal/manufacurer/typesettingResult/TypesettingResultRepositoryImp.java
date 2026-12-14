package com.mes.infra.dal.manufacurer.typesettingResult;

import com.mongodb.ReadPreference;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.repository.TypesettingResultRepository;
import com.mes.infra.base.BasePO;
import com.mes.infra.base.BaseRepositoryImp;
import com.mes.infra.dal.manufacurer.typesettingResult.po.TypesettingResultPo;
import com.mes.infra.db.mongodb.SoftDeleteQuery;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Repository
public class TypesettingResultRepositoryImp extends BaseRepositoryImp<TypesettingResult, TypesettingResultPo>
        implements TypesettingResultRepository {

    @Override
    public Class<TypesettingResultPo> poClass() {
        return TypesettingResultPo.class;
    }

    @Override
    public Map<String, TypesettingResult> findForPlateList(String manufacturerMetaId, Collection<String> plateIds) {
        if (plateIds.isEmpty()) {
            return Map.of();
        }
        Query query = new SoftDeleteQuery(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("_id").in(plateIds));
        query.fields().include("_id", "materialConfig", "materialConfigs", "processingFlow", "procedureFlow",
                "typesettingCells", "maskSvg", "element");
        Map<String, TypesettingResult> layouts = new HashMap<>();
        for (TypesettingResultPo result : mongoTemplate.find(query, poClass())) {
            layouts.put(result.getId(), result.toDO());
        }
        return layouts;
    }

    @Override
    public List<TypesettingResult> findByProductionPieceSourceIds(Collection<String> sourceIds) {
        Criteria source = Criteria.where("sourceType").is("PRODUCTION_PIECE").and("sourceId").in(sourceIds);
        SoftDeleteQuery query = new SoftDeleteQuery(Criteria.where("typesettingCells").elemMatch(source));
        query.fields().include("typesettingId").include("typesettingCells");
        return mongoTemplate.find(query, poClass()).stream().map(TypesettingResultPo::toDO).toList();
    }

    @Override
    public Set<String> findActiveGangedSourceIds(Collection<String> sourceIds) {
        if (sourceIds.isEmpty()) {
            return Set.of();
        }
        String sourceField = "gangedSections.sourceResultId";
        Query query = new SoftDeleteQuery(Criteria.where(sourceField).in(sourceIds))
                .withReadPreference(ReadPreference.primary());
        return Set.copyOf(mongoTemplate.findDistinct(query, sourceField, poClass(), String.class));
    }

    @Override
    public List<TypesettingResult> findCompletedGangingForOrder(String manufacturerMetaId, String orderId) {
        Query query = new SoftDeleteQuery(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("gangedSections.orderId").is(orderId).and("status").is(TypesettingResultStatus.COMPLETED.getCode()))
                .withReadPreference(ReadPreference.primary());
        query.fields().include("gangedSections");
        return mongoTemplate.find(query, poClass()).stream().map(TypesettingResultPo::toDO).toList();
    }

    @Override
    public List<TypesettingResult> findNormalizedFullBoardsForOrders(String manufacturerMetaId, Collection<String> orderIds) {
        Query query = new SoftDeleteQuery(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("orderId").in(orderIds).and("boardType").is(TypesettingResult.FULL_BOARD)
                .and("layoutMode").is(TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode())
                .and("gangedSections.sourceResultId").exists(false))
                .withReadPreference(ReadPreference.primary());
        query.fields().include("orderId").include("status");
        return mongoTemplate.find(query, poClass()).stream().map(TypesettingResultPo::toDO).toList();
    }

    @Override
    public List<TypesettingResult> findParcelMembers(String manufacturerMetaId, Collection<String> orderIds,
                                                     Collection<Integer> parcelNumbers) {
        Query query = new SoftDeleteQuery(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("orderId").in(orderIds).and("parcelNumber").in(parcelNumbers)
                .and("boardType").in(TypesettingResult.FULL_BOARD, TypesettingResult.REMAINDER_BOARD)
                .and("boardParcel.boxIndex").exists(true)
                .and("gangedSections.sourceResultId").exists(false))
                .withReadPreference(ReadPreference.primary());
        query.fields().include("_id", "orderId", "typesettingId", "parcelNumber", "boardType", "boardParcel");
        return mongoTemplate.find(query, poClass()).stream().map(TypesettingResultPo::toDO).toList();
    }

    @Override
    public int assignParcelNumberIfMissing(String manufacturerMetaId, String id, int parcelNumber) {
        Query missingParcel = new SoftDeleteQuery(Criteria.where("_id").is(id)
                .and("manufacturerMetaId").is(manufacturerMetaId).and("parcelNumber").is(null));
        mongoTemplate.updateFirst(missingParcel, new Update().set("parcelNumber", parcelNumber), poClass());

        Query query = new SoftDeleteQuery(Criteria.where("_id").is(id).and("manufacturerMetaId").is(manufacturerMetaId))
                .withReadPreference(ReadPreference.primary());
        query.fields().include("parcelNumber");
        TypesettingResultPo result = mongoTemplate.findOne(query, poClass());
        if (result == null || result.getParcelNumber() == null) {
            throw new IllegalStateException("无法为来源排版记录分配包裹号：" + id);
        }
        return result.getParcelNumber();
    }

    @Override
    public void update(TypesettingResult result) {
        result.setUpdateTime(new Date());
        SoftDeleteQuery query = new SoftDeleteQuery(Criteria.where("_id").is(result.getId()));
        if (mongoTemplate.replace(query, BasePO.fromDO(result, poClass())).getMatchedCount() == 0) {
            throw new IllegalStateException("排版结果不存在：" + result.getId());
        }
    }

    @Override
    public boolean reserveConfirmation(String id, String manufacturerMetaId, String previousStatus, String workflowId) {
        Criteria criteria = Criteria.where("_id").is(id).and("manufacturerMetaId").is(manufacturerMetaId)
                .and("status").is(previousStatus).and("confirmationWorkflowId").is(null);
        Update update = new Update().set("status", TypesettingResultStatus.CONFIRM_IN_PROGRESS.getCode())
                .set("confirmationWorkflowId", workflowId).set("confirmationPreviousStatus", previousStatus)
                .unset("remark").set("updateTime", new Date());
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
        for (TypesettingResultPo record : mongoTemplate.find(query, poClass())) {
            Criteria criteria = unsubmittedConfirmationOwnedBy(workflowId).and("_id").is(record.getId());
            mongoTemplate.updateFirst(new SoftDeleteQuery(criteria),
                    restoreUpdate(record.getConfirmationPreviousStatus(), reason), poClass());
        }
    }

    private Criteria confirmationOwnedBy(String workflowId) {
        return Criteria.where("confirmationWorkflowId").is(workflowId)
                .and("status").is(TypesettingResultStatus.CONFIRM_IN_PROGRESS.getCode());
    }

    private Criteria unsubmittedConfirmationOwnedBy(String workflowId) {
        return confirmationOwnedBy(workflowId).and("remark").not().regex("^FORME_OP:");
    }

    private Update restoreUpdate(String previousStatus, String reason) {
        String status = previousStatus == null ? TypesettingResultStatus.CONFIRMING.getCode() : previousStatus;
        return new Update().set("status", status).set("remark", reason)
                .unset("confirmationWorkflowId").unset("confirmationPreviousStatus").set("updateTime", new Date());
    }

    @Override
    public boolean existsPendingGanging(String manufacturerMetaId, String orderId) {
        Query query = new SoftDeleteQuery(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("orderId").is(orderId).and("status").is(TypesettingResultStatus.PENDING_GANGING.getCode()))
                .withReadPreference(ReadPreference.primary());
        return mongoTemplate.exists(query, poClass());
    }

    @Override
    public boolean completeConfirmation(String id, String workflowId) {
        Criteria criteria = confirmationOwnedBy(workflowId).and("_id").is(id);
        Update update = new Update().set("status", TypesettingResultStatus.COMPLETED.getCode())
                .unset("confirmationWorkflowId").unset("confirmationPreviousStatus").unset("remark")
                .set("updateTime", new Date());
        return mongoTemplate.updateFirst(new SoftDeleteQuery(criteria), update, poClass()).getModifiedCount() == 1;
    }

    @Override
    public void markFailed(Collection<String> ids, String remark) {
        mongoTemplate.updateMulti(new SoftDeleteQuery(Criteria.where("_id").in(ids)),
                new Update().set("status", TypesettingResultStatus.FAILED.getCode())
                        .set("remark", remark).set("updateTime", new Date()), poClass());
    }
}
