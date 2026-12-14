package com.mes.infra.dal.manufacurer.typesetting;

import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;
import com.mes.domain.manufacturer.typesetting.repository.TypesettingPrintTaskRepository;
import com.mes.infra.base.BaseRepositoryImp;
import com.mes.infra.dal.manufacurer.typesetting.po.TypesettingPrintTaskPo;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.List;

@Repository
public class TypesettingPrintTaskRepositoryImp extends BaseRepositoryImp<TypesettingPrintTask, TypesettingPrintTaskPo>
        implements TypesettingPrintTaskRepository {

    @Override
    public Class<TypesettingPrintTaskPo> poClass() {
        return TypesettingPrintTaskPo.class;
    }

    @Override
    public void insertGroupTasksIfAbsent(List<TypesettingPrintTask> tasks) {
        if (tasks.isEmpty()) {
            return;
        }
        Date now = new Date();
        BulkOperations bulk = mongoTemplate.bulkOps(BulkOperations.BulkMode.ORDERED, poClass());
        for (TypesettingPrintTask task : tasks) {
            // 同一批次可能有多张印版，以印版主键和批次号（PLT 含 _plt 后缀）共同标识任务。
            String id = "normalized:" + task.getTypesettingCode() + ":" + task.getTypesettingInfoId();
            bulk.upsert(Query.query(Criteria.where("_id").is(id)), new Update()
                    .setOnInsert("typesettingInfoId", task.getTypesettingInfoId())
                    .setOnInsert("typesettingCode", task.getTypesettingCode())
                    .setOnInsert("manufacturerMetaId", task.getManufacturerMetaId())
                    .setOnInsert("deviceInfoId", task.getDeviceInfoId())
                    .setOnInsert("deviceCode", task.getDeviceCode())
                    .setOnInsert("status", task.getStatus())
                    .setOnInsert("data", task.getData())
                    .setOnInsert("createTime", now).setOnInsert("updateTime", now));
        }
        bulk.execute();
    }
}
