package com.mes.domain.manufacturer.typesetting.repository;

import com.mes.domain.base.repository.BaseRepository;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;

import java.util.List;

public interface TypesettingPrintTaskRepository extends BaseRepository<TypesettingPrintTask> {
    /** 自动分组的重试只补建缺失任务，不重置已领取状态和剩余领取设备。 */
    void insertGroupTasksIfAbsent(List<TypesettingPrintTask> tasks);
}
