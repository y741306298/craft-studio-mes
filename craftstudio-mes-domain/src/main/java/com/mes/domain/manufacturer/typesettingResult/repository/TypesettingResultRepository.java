package com.mes.domain.manufacturer.typesettingResult.repository;

import com.mes.domain.base.repository.BaseRepository;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.vo.BoardParcel;

import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

public interface TypesettingResultRepository extends BaseRepository<TypesettingResult> {
    /** 按当前页印版主键批量读取打印列表所需的排版字段。 */
    Map<String, TypesettingResult> findForPlateList(String manufacturerMetaId, Collection<String> plateIds);

    List<TypesettingResult> findByProductionPieceSourceIds(Collection<String> sourceIds);

    List<String> findPendingRemainderManufacturers();

    List<TypesettingResult> findPendingRemainders(String manufacturerMetaId, Date start, Date end);

    Set<String> findActiveGangedSourceIds(Collection<String> sourceIds);

    boolean allCompleted(String manufacturerMetaId, Collection<String> ids);

    List<TypesettingResult> findCompletedGangingForOrder(String manufacturerMetaId, String orderId);

    List<TypesettingResult> findNormalizedFullBoardsForOrders(String manufacturerMetaId, Collection<String> orderIds);

    /** 只投影箱内印版排序需要的字段，排除合拼产生的整张印版。 */
    List<TypesettingResult> findParcelMembers(String manufacturerMetaId, Collection<String> orderIds,
                                              Collection<Integer> parcelNumbers);

    int assignParcelNumberIfMissing(String manufacturerMetaId, String id, int parcelNumber);

    void assignSingleRemainderPacking(String manufacturerMetaId, String id, BoardParcel parcel, BackFold fold);

    boolean reserveConfirmation(String id, String manufacturerMetaId, String previousStatus, String workflowId);

    void restoreConfirmation(String id, String workflowId, String previousStatus, String reason);

    void restoreUnsubmittedConfirmations(String workflowId, String reason);

    boolean existsPendingGanging(String manufacturerMetaId, String orderId);

    boolean completeConfirmation(String id, String workflowId);

    void markFailed(Collection<String> ids, String remark);
}
