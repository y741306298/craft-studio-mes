package com.mes.domain.manufacturer.typesetting.repository;

import com.mes.domain.base.repository.BaseRepository;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingPrintTaskType;

import java.util.Collection;
import java.util.List;

public interface TypesettingPrintTaskRepository extends BaseRepository<TypesettingPrintTask> {
    List<TypesettingPrintTask> findPltByCode(String typesettingCode);

    List<TypesettingPrintTask> findPltByCodes(Collection<String> typesettingCodes);

    List<TypesettingPrintTask> findForPlates(String manufacturerMetaId, List<String> plateIds,
                                             TypesettingPrintTaskType type);

    /** 一次领取所选类型的全部待领取任务，只返回本次成功领取的记录。 */
    List<TypesettingPrintTask> claimForPlates(String manufacturerMetaId, List<String> plateIds,
                                              TypesettingPrintTaskType type);

    /** 设备轮询只可更新仍待领取、且剩余设备列表未变化的任务。 */
    boolean updatePendingTargets(TypesettingPrintTask task, List<String> expectedDeviceCodes);

    /** 补建缺失任务并将待分组任务发布到设备，不重置已领取状态和剩余领取设备。 */
    void insertGroupTasksIfAbsent(List<TypesettingPrintTask> tasks);
}
