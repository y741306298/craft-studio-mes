package com.mes.domain.manufacturer.typesetting.service;

import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;
import com.mes.domain.manufacturer.typesetting.repository.TypesettingPrintTaskRepository;
import io.micrometer.common.util.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class TypesettingPrintTaskService {

    @Autowired
    private TypesettingPrintTaskRepository typesettingPrintTaskRepository;

    public TypesettingPrintTask findById(String id) {
        if (StringUtils.isBlank(id)) {
            return null;
        }
        return typesettingPrintTaskRepository.findById(id);
    }

    public TypesettingPrintTask findByTypesettingInfoId(String typesettingInfoId) {
        if (StringUtils.isBlank(typesettingInfoId)) {
            return null;
        }
        Map<String, Object> filters = Collections.singletonMap("typesettingInfoId", typesettingInfoId);
        List<TypesettingPrintTask> taskList = typesettingPrintTaskRepository.filterList(1, 1, filters);
        return taskList.isEmpty() ? null : taskList.get(0);
    }

    public TypesettingPrintTask findByTypesettingCode(String typesettingCode) {
        if (StringUtils.isBlank(typesettingCode)) {
            return null;
        }
        Map<String, Object> filters = Collections.singletonMap("typesettingCode", typesettingCode);
        List<TypesettingPrintTask> taskList = typesettingPrintTaskRepository.filterList(1, 1, filters);
        return taskList.isEmpty() ? null : taskList.get(0);
    }

    public TypesettingPrintTask findByTypesettingInfoIdAndCode(String typesettingInfoId, String typesettingCode) {
        if (StringUtils.isBlank(typesettingInfoId) || StringUtils.isBlank(typesettingCode)) {
            return null;
        }
        Map<String, Object> filters = new HashMap<>();
        filters.put("typesettingInfoId", typesettingInfoId);
        filters.put("typesettingCode", typesettingCode);
        List<TypesettingPrintTask> taskList = typesettingPrintTaskRepository.filterList(1, 1, filters);
        return taskList.isEmpty() ? null : taskList.get(0);
    }

    public void saveOrUpdate(TypesettingPrintTask task) {
        if (task == null || StringUtils.isBlank(task.getTypesettingInfoId())) {
            throw new IllegalArgumentException("打印任务不能为空，且必须包含 typesettingInfoId");
        }
        TypesettingPrintTask exist = StringUtils.isNotBlank(task.getTypesettingCode())
                ? findByTypesettingInfoIdAndCode(task.getTypesettingInfoId(), task.getTypesettingCode())
                : findByTypesettingInfoId(task.getTypesettingInfoId());
        if (exist == null) {
            task.setId(typesettingPrintTaskRepository.add(task).getId());
            return;
        }
        task.setId(exist.getId());
        task.setCreateTime(exist.getCreateTime());
        typesettingPrintTaskRepository.update(task);
    }
}
