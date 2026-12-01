package com.mes.domain.manufacturer.typesetting.repository;

import com.mes.domain.base.repository.BaseRepository;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.procedureFlow.vo.ProcessingFlowCondition;

import java.util.Collection;
import java.util.Date;
import java.util.List;

public interface TypesettingRepository extends BaseRepository<TypesettingInfo> {
    List<TypesettingInfo> findByStatusesAndCreateTime(Collection<String> statuses, Date startTime, Date endTime);

    boolean reserveConfirmation(String id, String manufacturerMetaId, String previousStatus,
                                String status, String workflowId);

    void restoreConfirmation(String id, String workflowId, String previousStatus, String reason);

    void restoreUnsubmittedConfirmations(String workflowId, String reason);

    void batchUpdateCallbackFailure(Collection<String> ids, String status, String remark);

    boolean compareAndSetPrintReport(String id, Integer expectedLeaveQuantity, int leaveQuantity,
                                     String status, String remark);

    List<TypesettingInfo> findPendingByConditions(String manufacturerMetaId, String materialName,
            List<ProcessingFlowCondition> processingNames, Date startTime, Date endTime, Boolean urgent,
            boolean includeConfirmInProgress, long offset, int size);

    long countPendingByConditions(String manufacturerMetaId, String materialName,
            List<ProcessingFlowCondition> processingNames, Date startTime, Date endTime, Boolean urgent,
            boolean includeConfirmInProgress);

    List<TypesettingInfo> findPendingByTypesettingId(String manufacturerMetaId, String typesettingId,
            String materialName, List<ProcessingFlowCondition> processingNames, Date startTime, Date endTime);

    /**
     * 查询待打印或打印中印版的材料字段。实现层仅投影材料 ID 和名称。
     */
    List<TypesettingInfo> findPrintableMaterials(String manufacturerMetaId, String deviceCode,
                                                  Date startTime, Date endTime);

    List<TypesettingInfo> findByStatusesFromPrimary(String manufacturerMetaId, Collection<String> statuses,
                                                    String materialId);

    List<TypesettingInfo> findByExactTypesettingIdFromPrimary(String typesettingId);

    /** 查询指定状态印版的材料字段。实现层仅投影材料 ID 和名称。 */
    List<TypesettingInfo> findMaterialsByStatuses(String manufacturerMetaId, Collection<String> statuses);

    /** Finds non-deleted layouts that reference any of the supplied production-piece record IDs. */
    List<TypesettingInfo> findByProductionPieceSourceIds(Collection<String> sourceIds);
}
