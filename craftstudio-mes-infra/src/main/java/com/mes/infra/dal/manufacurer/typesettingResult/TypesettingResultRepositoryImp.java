package com.mes.infra.dal.manufacurer.typesettingResult;

import com.mongodb.ReadPreference;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.repository.TypesettingResultRepository;
import com.mes.domain.manufacturer.typesettingResult.vo.BoardParcel;
import com.mes.infra.base.BasePO;
import com.mes.infra.base.BaseRepositoryImp;
import com.mes.infra.dal.graphics.GraphicsWorkflowRepository;
import com.mes.infra.dal.manufacurer.typesettingResult.po.TypesettingResultPo;
import com.mes.infra.db.mongodb.SoftDeleteQuery;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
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
    public List<TypesettingResult> findExactBatchFromPrimary(String typesettingId) {
        Query query = new SoftDeleteQuery(Criteria.where("typesettingId").is(typesettingId))
                .withReadPreference(ReadPreference.primary());
        return mongoTemplate.find(query, poClass()).stream().map(TypesettingResultPo::toDO).toList();
    }

    @Override
    public Map<String, TypesettingResult> findForPlateList(String manufacturerMetaId, Collection<String> plateIds) {
        if (plateIds.isEmpty()) {
            return Map.of();
        }
        Query query = new SoftDeleteQuery(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("_id").in(plateIds));
        query.fields().include("_id", "materialConfig", "materialConfigs", "processingFlow", "procedureFlow",
                "typesettingCells", "maskSvg", "element", "layoutMode");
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
    public List<String> findPendingRemainderManufacturers() {
        Query query = new SoftDeleteQuery(Criteria.where("status").is(TypesettingResultStatus.PENDING_GANGING.getCode())
                .and("boardType").is(TypesettingResult.REMAINDER_BOARD)).withReadPreference(ReadPreference.primary());
        return mongoTemplate.findDistinct(query, "manufacturerMetaId", poClass(), String.class).stream()
                .filter(id -> id != null && !id.isBlank()).toList();
    }

    @Override
    public List<TypesettingResult> findPendingRemainders(String manufacturerMetaId, Date start, Date end) {
        Query query = new SoftDeleteQuery(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("status").is(TypesettingResultStatus.PENDING_GANGING.getCode())
                .and("boardType").is(TypesettingResult.REMAINDER_BOARD)
                .and("createTime").gte(start).lte(end)).withReadPreference(ReadPreference.primary());
        // 来源残版拼好后仍保留原状态。先分批排除已占用的来源，避免每分钟加载所有历史 SVG 和工艺快照。
        query.fields().include("_id");
        List<String> ids = mongoTemplate.find(query, poClass()).stream().map(BasePO::getId).toList();
        List<TypesettingResult> boards = new ArrayList<>();
        for (int offset = 0; offset < ids.size(); offset += 1000) {
            List<String> batch = ids.subList(offset, Math.min(offset + 1000, ids.size()));
            Set<String> used = findActiveGangedSourceIds(batch);
            List<String> available = batch.stream().filter(id -> !used.contains(id)).toList();
            if (available.isEmpty()) {
                continue;
            }
            Query details = new SoftDeleteQuery(Criteria.where("_id").in(available)
                    .and("manufacturerMetaId").is(manufacturerMetaId)
                    .and("status").is(TypesettingResultStatus.PENDING_GANGING.getCode())
                    .and("boardType").is(TypesettingResult.REMAINDER_BOARD)).withReadPreference(ReadPreference.primary());
            details.fields().include("orderId", "typesettingId", "templateCode", "createTime", "pendingGangingSince", "singleBoard", "materialConfig.materialId",
                    "materialConfig.materialType", "oriMaterialType", "element.width", "element.height", "element.nestedSvg", "element.nestedMirrorSvg");
            mongoTemplate.find(details, poClass()).stream().map(TypesettingResultPo::toDO).forEach(boards::add);
        }
        return boards;
    }

    @Override
    public Set<String> findActiveGangedSourceIds(Collection<String> sourceIds) {
        if (sourceIds.isEmpty()) {
            return Set.of();
        }
        String sourceField = "gangedSections.sourceResultId";
        Query query = new SoftDeleteQuery(Criteria.where(sourceField).in(sourceIds))
                .withReadPreference(ReadPreference.primary());
        // 先查尚未写出拼版结果的工作流，再查已落库的结果，覆盖两者交接的时间窗口。
        Set<String> used = GraphicsWorkflowRepository.pendingGangingSources(mongoTemplate, sourceIds);
        used.addAll(mongoTemplate.findDistinct(query, sourceField, poClass(), String.class));
        return used;
    }

    @Override
    public boolean allCompleted(String manufacturerMetaId, Collection<String> ids) {
        Query query = new SoftDeleteQuery(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("_id").in(ids).and("status").is(TypesettingResultStatus.COMPLETED.getCode()))
                .withReadPreference(ReadPreference.primary());
        return mongoTemplate.count(query, poClass()) == ids.size();
    }

    @Override
    public List<TypesettingResult> findCompletedGangingForOrder(String manufacturerMetaId, String orderId) {
        Query query = new SoftDeleteQuery(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("typesettingId").not().regex("-Mirror$")
                .and("status").is(TypesettingResultStatus.COMPLETED.getCode())
                .and("quantityGroupPlateIds").is(null)
                .orOperator(Criteria.where("gangedSections.orderId").is(orderId),
                        Criteria.where("orderId").is(orderId).and("boardType").is(TypesettingResult.REMAINDER_BOARD)
                                .and("layoutMode").is(TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode())
                                .and("gangedSections.sourceResultId").exists(false)))
                .withReadPreference(ReadPreference.primary());
        query.fields().include("gangedSections", "element.nestedMirrorSvg");
        return mongoTemplate.find(query, poClass()).stream().map(TypesettingResultPo::toDO).toList();
    }

    @Override
    public List<TypesettingResult> findNormalizedFullBoardsForOrders(String manufacturerMetaId, Collection<String> orderIds) {
        Query query = new SoftDeleteQuery(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("typesettingId").not().regex("-Mirror$")
                .and("orderId").in(orderIds).and("boardType").is(TypesettingResult.FULL_BOARD)
                .and("layoutMode").is(TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode())
                .and("gangedSections.sourceResultId").exists(false))
                .withReadPreference(ReadPreference.primary());
        query.fields().include("orderId", "status", "element.nestedMirrorSvg");
        return mongoTemplate.find(query, poClass()).stream().map(TypesettingResultPo::toDO).toList();
    }

    @Override
    public List<TypesettingResult> findParcelMembers(String manufacturerMetaId, Collection<String> orderIds,
                                                     Collection<Integer> parcelNumbers) {
        Query query = new SoftDeleteQuery(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("typesettingId").not().regex("-Mirror$")
                .and("orderId").in(orderIds).and("parcelNumber").in(parcelNumbers)
                .and("boardType").in(TypesettingResult.FULL_BOARD, TypesettingResult.REMAINDER_BOARD)
                .and("boardParcel.boxIndex").exists(true)
                .and("gangedSections.sourceResultId").exists(false))
                .withReadPreference(ReadPreference.primary());
        query.fields().include("_id", "orderId", "typesettingId", "parcelNumber", "boardType", "boardParcel");
        return mongoTemplate.find(query, poClass()).stream().map(TypesettingResultPo::toDO).toList();
    }

    @Override
    public void assignSingleRemainderPacking(String manufacturerMetaId, String id, BoardParcel parcel, BackFold fold) {
        Query query = new SoftDeleteQuery(Criteria.where("_id").is(id).and("manufacturerMetaId").is(manufacturerMetaId)
                .and("status").is(TypesettingResultStatus.PENDING_GANGING.getCode())
                .and("boardType").is(TypesettingResult.REMAINDER_BOARD).and("boardParcel").is(null)
                .orOperator(Criteria.where("templateCode").is("1/1"),
                        Criteria.where("singleBoard").is(true).and("templateCode").in(null, "")));
        Update update = new Update().set("boardParcel", parcel).set("backFold", fold).set("updateTime", new Date());
        if (mongoTemplate.updateFirst(query, update, poClass()).getMatchedCount() != 1) {
            throw new IllegalStateException("待拼单板残版的状态或装箱方案已变化，请重试：" + id);
        }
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
    public void prepareDirectForme(String manufacturerMetaId, String id, int parcelNumber, String mirrorSvg,
                                   Integer quantity, List<String> quantityGroupPlateIds) {
        // 工作流占用来源期间，仍需防止旧任务重试使用已合版的来源。
        Query joined = new SoftDeleteQuery(Criteria.where("gangedSections.sourceResultId").is(id))
                .withReadPreference(ReadPreference.primary());
        if (quantityGroupPlateIds != null) {
            // 同一工作流中已保存的合版可以与原图余数共存，其他合版仍互斥。
            joined.addCriteria(Criteria.where("_id").nin(quantityGroupPlateIds));
        }
        if (mongoTemplate.exists(joined, poClass())) {
            throw new IllegalStateException("来源残版已被拼版占用：" + id);
        }
        Query query = new SoftDeleteQuery(Criteria.where("_id").is(id).and("manufacturerMetaId").is(manufacturerMetaId)
                .and("boardType").is(TypesettingResult.REMAINDER_BOARD)
                .and("status").is(TypesettingResultStatus.PENDING_GANGING.getCode()));
        Update update = new Update().set("status", TypesettingResultStatus.PENDING_FORME.getCode())
                .set("parcelNumber", parcelNumber).unset("pendingGangingSince").set("updateTime", new Date());
        if (quantityGroupPlateIds != null) {
            update.set("quantity", quantity).set("leaveQuantity", quantity)
                    .set("quantityGroupPlateIds", quantityGroupPlateIds);
        }
        if (mirrorSvg != null && !mirrorSvg.isBlank()) {
            update.set("element.nestedMirrorSvg", mirrorSvg);
        }
        if (mongoTemplate.updateFirst(query, update, poClass()).getModifiedCount() != 1) {
            throw new IllegalStateException("来源残版状态已变化：" + id);
        }
    }

    @Override
    public boolean hasDirectRemainderInProgress(String manufacturerMetaId, String orderId) {
        Query query = new SoftDeleteQuery(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("orderId").is(orderId).and("boardType").is(TypesettingResult.REMAINDER_BOARD)
                .and("layoutMode").is(TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode())
                .and("gangedSections.sourceResultId").exists(false)
                .and("typesettingId").not().regex("-Mirror$")
                .and("status").in(TypesettingResultStatus.PENDING_FORME.getCode(),
                        TypesettingResultStatus.CONFIRM_IN_PROGRESS.getCode())).withReadPreference(ReadPreference.primary());
        return mongoTemplate.exists(query, poClass());
    }

    @Override
    public boolean existsPendingGanging(String manufacturerMetaId, String orderId) {
        Query query = new SoftDeleteQuery(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and("orderId").is(orderId).and("status").is(TypesettingResultStatus.PENDING_GANGING.getCode())
                .and("typesettingId").not().regex("-Mirror$"))
                .withReadPreference(ReadPreference.primary());
        query.fields().include("_id");
        var ids = mongoTemplate.find(query, poClass()).stream().map(BasePO::getId).toList();
        if (ids.isEmpty()) {
            return false;
        }
        // 尚未完成的合版仍需等待，不能让满版提前进入打印分组。
        String field = "gangedSections.sourceResultId";
        Query completed = new SoftDeleteQuery(Criteria.where("manufacturerMetaId").is(manufacturerMetaId)
                .and(field).in(ids).and("status").is(TypesettingResultStatus.COMPLETED.getCode()))
                .withReadPreference(ReadPreference.primary());
        return !new java.util.HashSet<>(mongoTemplate.findDistinct(completed, field, poClass(), String.class))
                .containsAll(ids);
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
        mongoTemplate.updateMulti(new SoftDeleteQuery(Criteria.where("_id").in(ids)
                        .and("status").is(TypesettingResultStatus.IN_PROGRESS.getCode())),
                new Update().set("nestingFailed", true).set("status", TypesettingResultStatus.FAILED.getCode())
                        .set("remark", remark).set("updateTime", new Date()), poClass());
    }
}
