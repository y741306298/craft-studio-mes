package com.mes.domain.manufacturer.typesettingResult.repository;

import com.mes.domain.base.repository.BaseRepository;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;

import java.util.Collection;
import java.util.List;
import java.util.Set;

public interface TypesettingResultRepository extends BaseRepository<TypesettingResult> {
    List<TypesettingResult> findByProductionPieceSourceIds(Collection<String> sourceIds);

    Set<String> findActiveGangedSourceIds(Collection<String> sourceIds);

    List<TypesettingResult> findCompletedGangingForOrder(String manufacturerMetaId, String orderId);

    List<TypesettingResult> findNormalizedFullBoardsForOrders(String manufacturerMetaId, Collection<String> orderIds);

    int assignParcelNumberIfMissing(String manufacturerMetaId, String id, int parcelNumber);

    boolean reserveConfirmation(String id, String manufacturerMetaId, String previousStatus, String workflowId);

    void restoreConfirmation(String id, String workflowId, String previousStatus, String reason);

    void restoreUnsubmittedConfirmations(String workflowId, String reason);

    boolean existsPendingGanging(String manufacturerMetaId, String orderId);

    boolean completeConfirmation(String id, String workflowId);

    void markFailed(Collection<String> ids, String remark);
}
